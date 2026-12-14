package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.scoreboard.Team;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.TitleService;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.ShopSettings;
import wiki.creeper.harbor.shop.data.ShopProfile;

/**
 * The name over a player's head in their display name and name color (proposed). The vanilla tag
 * always shows the plain account name (the client never reads the display name for it), and the
 * only vanilla way to style it is scoreboard teams, which CMI already manages on these servers
 * (name plates, collision, glow). So instead a client-only text display rides each player ({@link
 * RiderDisplay}). Carrying a passenger does not hide a player's vanilla tag, so the vanilla tag is
 * hidden the way name-tag plugins do it: the name tag visibility option of the player's current
 * main-scoreboard team (CMI's) is set to never, touching nothing else of that team; players without
 * a team join a Harbor team that only hides the tag. The text is the player's display name
 * (nickname and name color or donor color, set by DonorManager) wrapped in their main-scoreboard
 * team prefix and suffix (CMI name plates keep working); while they hide their cosmetics from
 * everyone, the name shows without color. Like the vanilla tag it is hidden for invisible, dead and
 * spectating players and while they sneak it is dimmer; it never shows through walls (see tick). A
 * team's own name tag option is overridden (always hidden for the vanilla tag). An equipped title
 * rides on a display of its own over the name, with its own rounded background, smaller
 * (harbor:small at 0.8 scale). Main thread only.
 */
public final class NameTagManager implements Listener {

    /** Text opacity while sneaking (vanilla draws a sneaking player's tag at half alpha). */
    private static final byte SNEAK_OPACITY = (byte) 0x80;

    /** Font of the title over the name. */
    private static final Key TITLE_FONT = Key.key("harbor", "small");

    /**
     * Scale of the title's own display: smaller text, and a background two font pixels lower than
     * the name's (10 * 0.8, less the pixel text.vsh takes off each edge, unscaled).
     */
    private static final float TITLE_SCALE = 0.8f;

    /**
     * Lift of the title's display over the name's: one 10 pixel line at 0.025 blocks per pixel and
     * a gap of 3 pixels (5 between the backgrounds, each a pixel in at the edges).
     */
    private static final float LINE = 0.325f;

    /** Team for players CMI has not put in a team: hides the vanilla tag and nothing else. */
    private static final String OWN_TEAM = "harbor_nametag";

    private static final class Tag {
        final RiderDisplay rider;
        final Set<UUID> viewers = new HashSet<>();

        /** The equipped title on a display of its own over the name (null: none equipped). */
        @Nullable RiderDisplay title;

        final Set<UUID> titleViewers = new HashSet<>();

        Tag(RiderDisplay rider) {
            this.rider = rider;
        }
    }

    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final Map<UUID, Tag> tags = new HashMap<>();

    /** Teams whose vanilla tag this manager hid (so their option is not read as "hide ours"). */
    private final Set<String> hiddenTeams = new HashSet<>();

    public NameTagManager(ShopRuntime rt, CosmeticManager cosmetics) {
        this.rt = rt;
        this.cosmetics = cosmetics;
    }

    public void start() {
        var _ = rt.tasks().timer(20, 2, this::tick);
    }

    public void stop() {
        for (var e : List.copyOf(tags.entrySet())) {
            drop(e.getValue());
        }
        tags.clear();
        restoreVanillaTags();
    }

    private void tick() {
        ShopSettings.NameTag cfg = rt.settings().nameTag();
        if (!cfg.enabled() && !hiddenTeams.isEmpty()) {
            restoreVanillaTags();
        }
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            Tag tag = tags.get(uuid);
            if (cfg.enabled()) {
                hideVanillaTag(player);
            }
            Team team = team(player);
            if (!cfg.enabled() || !visible(player)) {
                if (tag != null) {
                    drop(tag);
                    tags.remove(uuid);
                }
                continue;
            }
            Component text = text(player, team);
            if (tag == null) {
                tag = new Tag(RiderDisplay.text(where(player), text));
                tags.put(uuid, tag);
            }
            boolean sneaking = player.isSneaking();
            style(tag.rider, text, sneaking, (float) cfg.height(), 1f);
            Optional<Component> title = title(player);
            if (title.isPresent()) {
                Component t = title.get().font(TITLE_FONT);
                if (tag.title == null) {
                    tag.title = RiderDisplay.text(where(player), t);
                }
                style(tag.title, t, sneaking, (float) cfg.height() + LINE, TITLE_SCALE);
            } else if (tag.title != null) {
                hideTitle(tag);
            }
            List<Player> viewers = new ArrayList<>(player.getTrackedBy());
            viewers.remove(player);
            Set<UUID> want = new HashSet<>();
            for (Player viewer : viewers) {
                want.add(viewer.getUniqueId());
                if (tag.viewers.add(viewer.getUniqueId())) {
                    tag.rider.show(viewer, player);
                }
                if (tag.title != null && tag.titleViewers.add(viewer.getUniqueId())) {
                    tag.title.show(viewer, player);
                }
            }
            tag.viewers.retainAll(want);
            tag.titleViewers.retainAll(want);
            tag.rider.flush(viewers);
            if (tag.title != null) {
                tag.title.flush(viewers);
            }
        }
    }

    /**
     * Text, opacity and place of one line's display. Never see-through: see-through text writes no
     * depth, so the post effect's painted sky took the tag's pixels in front of the sky for sky and
     * painted over them (faded, smeared tags). Drawn normally, walls hide the tag like a sneaking
     * player's.
     */
    private static void style(
            RiderDisplay rider, Component text, boolean sneaking, float y, float scale) {
        TextDisplay display = (TextDisplay) rider.display();
        if (!text.equals(display.text())) {
            display.text(text);
        }
        display.setSeeThrough(false);
        display.setTextOpacity(sneaking ? SNEAK_OPACITY : (byte) -1);
        rider.transform(
                new Transformation(
                        new Vector3f(0, y, 0),
                        new Quaternionf(),
                        new Vector3f(scale, scale, scale),
                        new Quaternionf()));
    }

    private static void hideTitle(Tag tag) {
        RiderDisplay title = tag.title;
        if (title == null) {
            return;
        }
        for (UUID uuid : tag.titleViewers) {
            Player viewer = Bukkit.getPlayer(uuid);
            if (viewer != null) {
                title.hide(viewer);
            }
        }
        tag.titleViewers.clear();
        tag.title = null;
    }

    private static @Nullable Team team(Player player) {
        return Bukkit.getScoreboardManager().getMainScoreboard().getEntityTeam(player);
    }

    /**
     * Like the vanilla tag: hidden for spectators, invisible and dead players (not while a posed
     * emote's body stands in for the invisible player, {@link EmoteBody}). The team's name tag
     * option is not read: this manager sets it to never itself (and the main scoreboard keeps that
     * across restarts).
     */
    private static boolean visible(Player player) {
        return player.getGameMode() != GameMode.SPECTATOR
                && (!player.isInvisible() || NapBody.posing(player))
                && !player.isDead();
    }

    /**
     * Hides the vanilla tag through the player's team (CMI's, or the Harbor team when they have
     * none). Re-applied every tick in case the owning plugin resets the option.
     */
    private void hideVanillaTag(Player player) {
        Team team = team(player);
        if (team == null) {
            var board = Bukkit.getScoreboardManager().getMainScoreboard();
            Team own = board.getTeam(OWN_TEAM);
            if (own == null) {
                own = board.registerNewTeam(OWN_TEAM);
            }
            own.addEntry(player.getName());
            team = own;
        }
        hiddenTeams.add(team.getName());
        if (team.getOption(Team.Option.NAME_TAG_VISIBILITY) != Team.OptionStatus.NEVER) {
            team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.NEVER);
        }
    }

    /** Shows vanilla tags again on the teams this manager changed (disabled or shutting down). */
    private void restoreVanillaTags() {
        var board = Bukkit.getScoreboardManager().getMainScoreboard();
        for (String name : hiddenTeams) {
            Team team = board.getTeam(name);
            if (team == null) {
                continue;
            }
            if (name.equals(OWN_TEAM)) {
                team.unregister();
            } else {
                team.setOption(Team.Option.NAME_TAG_VISIBILITY, Team.OptionStatus.ALWAYS);
            }
        }
        hiddenTeams.clear();
    }

    private Component text(Player player, @Nullable Team team) {
        Component name;
        if (cosmetics.hideMode(player.getUniqueId()) == CosmeticManager.HideMode.ALL) {
            ShopProfile profile = rt.profile(player.getUniqueId());
            String nick = profile.displayName();
            name = Component.text(nick != null ? nick : player.getName());
        } else {
            name = player.displayName();
        }
        if (team == null) {
            return name;
        }
        return Component.empty().append(team.prefix()).append(name).append(team.suffix());
    }

    /** The equipped title's display text (empty without Season or a title). */
    private static Optional<Component> title(Player player) {
        return SeasonServices.find(TitleService.class)
                .flatMap(t -> t.equippedDisplay(player.getUniqueId()));
    }

    private static void drop(Tag tag) {
        hideTitle(tag);
        for (UUID uuid : tag.viewers) {
            Player viewer = Bukkit.getPlayer(uuid);
            if (viewer != null) {
                tag.rider.hide(viewer);
            }
        }
        tag.viewers.clear();
    }

    /** A viewer (re)started tracking someone: send them the tag again. */
    @EventHandler
    public void onTrack(PlayerTrackEntityEvent event) {
        Tag tag = tags.get(event.getEntity().getUniqueId());
        if (tag != null) {
            tag.viewers.remove(event.getPlayer().getUniqueId());
            tag.titleViewers.remove(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Tag tag = tags.remove(uuid);
        if (tag != null) {
            drop(tag);
        }
        for (Tag t : tags.values()) {
            t.viewers.remove(uuid);
            t.titleViewers.remove(uuid);
        }
    }

    private static Location where(Player player) {
        return Objects.requireNonNull(player.getLocation());
    }
}
