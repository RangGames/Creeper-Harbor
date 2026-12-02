package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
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
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.ShopSettings;
import wiki.creeper.harbor.shop.data.ShopProfile;

/**
 * The name over a player's head in their display name and name color (proposed). The vanilla tag
 * always shows the plain account name (the client never reads the display name for it), and the
 * only vanilla way to style it is scoreboard teams, which CMI already manages on these servers
 * (name plates, collision, glow). So instead a client-only text display rides each player ({@link
 * RiderDisplay}): a player carrying a passenger gets no vanilla tag on clients, so the two never
 * show together, and no team is touched. The text is the player's display name (nickname and name
 * color or donor color, set by DonorManager) wrapped in their main-scoreboard team prefix and
 * suffix (CMI name plates keep working); while they hide their cosmetics from everyone, the name
 * shows without color. Like the vanilla tag it is hidden for invisible, dead and spectating players
 * and when their team hides name tags, and while they sneak it does not show through walls and is
 * dimmer. Main thread only.
 */
public final class NameTagManager implements Listener {

    /** Text opacity while sneaking (vanilla draws a sneaking player's tag at half alpha). */
    private static final byte SNEAK_OPACITY = (byte) 0x80;

    private static final class Tag {
        final RiderDisplay rider;
        final Set<UUID> viewers = new HashSet<>();

        Tag(RiderDisplay rider) {
            this.rider = rider;
        }
    }

    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final Map<UUID, Tag> tags = new HashMap<>();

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
    }

    private void tick() {
        ShopSettings.NameTag cfg = rt.settings().nameTag();
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID uuid = player.getUniqueId();
            Tag tag = tags.get(uuid);
            Team team = team(player);
            if (!cfg.enabled() || !visible(player, team)) {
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
            TextDisplay display = (TextDisplay) tag.rider.display();
            if (!text.equals(display.text())) {
                display.text(text);
            }
            boolean sneaking = player.isSneaking();
            display.setSeeThrough(!sneaking);
            display.setTextOpacity(sneaking ? SNEAK_OPACITY : (byte) -1);
            tag.rider.transform(
                    new Transformation(
                            new Vector3f(0, (float) cfg.height(), 0),
                            new Quaternionf(),
                            new Vector3f(1, 1, 1),
                            new Quaternionf()));
            List<Player> viewers = new ArrayList<>(player.getTrackedBy());
            viewers.remove(player);
            Set<UUID> want = new HashSet<>();
            for (Player viewer : viewers) {
                want.add(viewer.getUniqueId());
                if (tag.viewers.add(viewer.getUniqueId())) {
                    tag.rider.show(viewer, player);
                }
            }
            tag.viewers.retainAll(want);
            tag.rider.flush(viewers);
        }
    }

    private static @Nullable Team team(Player player) {
        return Bukkit.getScoreboardManager().getMainScoreboard().getEntityTeam(player);
    }

    private static boolean visible(Player player, @Nullable Team team) {
        if (player.getGameMode() == GameMode.SPECTATOR || player.isInvisible() || player.isDead()) {
            return false;
        }
        return team == null
                || team.getOption(Team.Option.NAME_TAG_VISIBILITY) != Team.OptionStatus.NEVER;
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

    private static void drop(Tag tag) {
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
        }
    }

    private static Location where(Player player) {
        return Objects.requireNonNull(player.getLocation());
    }
}
