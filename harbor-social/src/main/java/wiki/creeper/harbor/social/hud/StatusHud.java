package wiki.creeper.harbor.social.hud;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.function.ToLongFunction;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.object.ObjectContents;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HudBars;
import wiki.creeper.harbor.core.api.event.NetworkJoinEvent;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.friend.FriendService;

/**
 * The status HUD (proposed, top left): a panel with the player's face, equipped title (in its own
 * colours) and name, and below it up to three join notices ("[친구]" for friends, "[동료]" for dock
 * mates). Notices fade in, stay for {@code social.hud.notice_seconds} and fade out; when a fourth
 * player joins, the top notice fades out, the others slide up one row and the new one fades in at
 * the bottom.
 *
 * <p>All of it is one invisible (pink) boss bar title that the pack's shaders take apart and move
 * ({@link StatusLine}). The bar is a {@link HudBars} bar: kept behind every other boss bar.
 * Animation runs on the server one step per tick, resending the title only when it changed.
 */
public final class StatusHud implements Listener {

    private static final String HANDLER = "harbor_status_hud";

    /** Ticks between title checks and between dock mate reloads. */
    private static final int TITLE_EVERY = 20;

    private static final long MATES_EVERY = 20L * 60 * 5;

    private static final class Hud {
        final ServerBossEvent bar;
        volatile boolean added;
        final ActivityRows feed = new ActivityRows();
        final NoticeRows notices = new NoticeRows();
        final int titlePhase;
        @Nullable Component title;
        int level;
        @Nullable Component pass;
        @Nullable Component gold;
        @Nullable Component pearl;
        List<Journal.Card> cards = List.of();
        @Nullable WorldStatus worldStatus;
        @Nullable Component sent;

        Hud(UUID id) {
            titlePhase = Math.floorMod(id.hashCode(), TITLE_EVERY);
            bar =
                    new ServerBossEvent(
                            id,
                            net.minecraft.network.chat.Component.empty(),
                            BossEvent.BossBarColor.PINK,
                            BossEvent.BossBarOverlay.PROGRESS);
        }
    }

    private final Social social;
    private final FriendService friends;
    private final MateStore mates;
    private final Function<UUID, Optional<Component>> titles;
    private final Function<UUID, Optional<Component>> passes;
    private final Map<UUID, Hud> huds = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> mateSets = new ConcurrentHashMap<>();
    private final Function<Player, List<Journal.Card>> quests;
    private final ToLongFunction<UUID> pearls;
    private final boolean worldEnabled = Bukkit.getPluginManager().isPluginEnabled("Harbor-World");
    private long tick;

    public StatusHud(Social social, FriendService friends) {
        this.social = social;
        this.friends = friends;
        this.mates = new MateStore(social.api().database());
        this.quests =
                Bukkit.getPluginManager().isPluginEnabled("Harbor-Quest")
                        ? QuestLines.source(social.api())
                        : _ -> List.of();
        this.pearls =
                Bukkit.getPluginManager().isPluginEnabled("Harbor-Shop")
                        ? PassLines.pearls(social.api())
                        : _ -> 0L;
        this.passes =
                Bukkit.getPluginManager().isPluginEnabled("Harbor-Shop")
                        ? PassLines.source(social.api())
                        : _ -> Optional.empty();
        this.titles =
                Bukkit.getPluginManager().isPluginEnabled("Harbor-Season")
                        ? SeasonTitles.source(social.api())
                        : _ -> Optional.empty();
    }

    public void start(Tasks tasks) {
        ActivityFeed.register(
                (player, entry) -> {
                    Hud hud = huds.get(player.getUniqueId());
                    return hud != null
                            && hud.added
                            && !social.api().fx().hudSuppressed(player)
                            && hud.feed.add(entry, tick);
                });
        Bukkit.getOnlinePlayers().forEach(this::attach);
        var _ = tasks.timer(1, 1, this::step);
        var _ =
                tasks.timer(
                        MATES_EVERY,
                        MATES_EVERY,
                        () -> Bukkit.getOnlinePlayers().forEach(this::loadMates));
    }

    public void stop() {
        ActivityFeed.register(null);
        for (Player player : Bukkit.getOnlinePlayers()) {
            detach(player);
        }
        huds.clear();
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        attach(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        huds.remove(event.getPlayer().getUniqueId());
        mateSets.remove(event.getPlayer().getUniqueId());
    }

    /** Someone came onto the network: a notice for everyone else on this server. */
    @EventHandler
    public void onNetworkJoin(NetworkJoinEvent event) {
        for (Player viewer : Bukkit.getOnlinePlayers()) {
            UUID id = viewer.getUniqueId();
            Hud hud = huds.get(id);
            if (hud == null || id.equals(event.player())) {
                continue;
            }
            String tag =
                    friends.areFriends(id, event.player())
                            ? "social.hud.tag_friend"
                            : mateSets.getOrDefault(id, Set.of()).contains(event.player())
                                    ? "social.hud.tag_mate"
                                    : null;
            Component text =
                    social.api().messages().get("social.hud.join", Social.name(event.name()));
            if (tag != null) {
                text = social.api().messages().get(tag).append(text);
            }
            hud.notices.add(text, GlyphText.width(text));
        }
    }

    private void attach(Player player) {
        Hud hud = huds.computeIfAbsent(player.getUniqueId(), _ -> new Hud(HudBars.newId()));
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) == null
                                    && channel.pipeline().get("packet_handler") != null) {
                                channel.pipeline()
                                        .addBefore("packet_handler", HANDLER, new Filter(hud));
                            }
                        });
        loadMates(player);
        refresh(player, hud);
        send(player, hud);
    }

    private void detach(Player player) {
        Hud hud = huds.get(player.getUniqueId());
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) != null) {
                                channel.pipeline().remove(HANDLER);
                            }
                        });
        if (hud != null && hud.added) {
            packet(player, ClientboundBossEventPacket.createRemovePacket(hud.bar.getId()));
        }
    }

    private void loadMates(Player player) {
        UUID id = player.getUniqueId();
        var _ =
                mates.matesOf(id)
                        .thenAcceptAsync(
                                set -> {
                                    if (player.isOnline()) {
                                        mateSets.put(id, set);
                                    }
                                },
                                social.main());
    }

    private void refresh(Player player, Hud hud) {
        var id = player.getUniqueId();
        hud.title = title(player);
        hud.pass = passes.apply(id).orElse(null);
        var hp = social.api().players().get(id);
        // Read Core's level with the title and wallet, including on servers without Jobs.
        hud.level = hp.isPresent() ? hp.get().level() : 0;
        if (hp.isEmpty()) return;
        var messages = social.api().messages();
        hud.gold =
                Journal.amount(
                        hp.get().balance(Currency.GOLD),
                        hp.get().goldCents(),
                        messages.get("social.hud.gold"));
        hud.pearl = Journal.amount(pearls.applyAsLong(id), messages.get("social.hud.pearl"));
        hud.cards = quests.apply(player);
    }

    private Component title(Player player) {
        return titles.apply(player.getUniqueId())
                .orElseGet(() -> social.api().messages().get("social.hud.no_title"));
    }

    /** One animation step for every player (main thread, every tick). */
    private void step() {
        tick++;
        long life = 20L * Math.max(1, social.balance().noticeSeconds());
        long phase = tick % TITLE_EVERY;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Hud hud = huds.get(player.getUniqueId());
            if (hud == null) {
                continue;
            }
            if (social.api().fx().hudSuppressed(player)) {
                if (hud.added) {
                    hud.added = false;
                    hud.sent = null;
                    packet(player, ClientboundBossEventPacket.createRemovePacket(hud.bar.getId()));
                }
                hud.feed.advance(tick);
                hud.notices.advance(tick, life);
                continue;
            }
            boolean refresh = !hud.added || phase == hud.titlePhase;
            if (refresh) {
                refresh(player, hud);
            }
            // A game minute lasts about 16.7 ticks. Poll unevenly across viewers.
            boolean worldChanged = false;
            if (refresh || (phase - hud.titlePhase) % 5 == 0) {
                WorldStatus current = WorldStatus.read(social.api(), player, worldEnabled);
                worldChanged = !current.equals(hud.worldStatus);
                hud.worldStatus = current;
            }
            // Advance even on refresh ticks. Recheck the face and name with the title.
            boolean feedChanged = hud.feed.advance(tick);
            if (hud.notices.advance(tick, life) || feedChanged || refresh || worldChanged) {
                send(player, hud);
            }
        }
    }

    /** Sends the title if it changed (main thread). */
    private void send(Player player, Hud hud) {
        if (social.api().fx().hudSuppressed(player)) return;
        Component title = hud.title;
        if (title == null) {
            return;
        }
        StatusLine line = new StatusLine().panel(title, hud.level, player.getName());
        Component pass = hud.pass;
        if (pass != null) {
            line.row(0, StatusLine.OPAQUE, 0, pass, GlyphText.width(pass));
        }
        hud.notices.draw(line, pass == null ? 0 : 1);
        Component gold = hud.gold;
        Component pearl = hud.pearl;
        if (gold != null && pearl != null) Journal.wallet(line, gold, pearl);
        Journal.draw(line, hud.cards, hud.notices.occupied() + (pass == null ? 0 : 1));
        WorldStatus right = hud.worldStatus;
        if (right != null) right.draw(line);
        hud.feed.draw(line);
        Component built =
                line.face(
                                Component.object(ObjectContents.playerHead(player))
                                        .color(NamedTextColor.WHITE))
                        .build();
        if (built.equals(hud.sent)) {
            return;
        }
        hud.sent = built;
        hud.bar.setName(PaperAdventure.asVanilla(built));
        if (!hud.added) {
            hud.added = true;
            packet(player, ClientboundBossEventPacket.createAddPacket(hud.bar));
        } else {
            packet(player, ClientboundBossEventPacket.createUpdateNamePacket(hud.bar));
        }
    }

    private static void packet(Player player, net.minecraft.network.protocol.Packet<?> packet) {
        ((CraftPlayer) player).getHandle().connection.send(packet);
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    /** Keeps the status bar behind every other boss bar (other HUD bars aside). */
    private static final class Filter extends ChannelDuplexHandler {
        private final Hud hud;

        Filter(Hud hud) {
            this.hud = hud;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            super.write(ctx, msg, promise);
            if (msg instanceof ClientboundBossEventPacket boss && hud.added) {
                UUID ours = hud.bar.getId();
                boolean[] other = {false};
                boss.dispatch(
                        new ClientboundBossEventPacket.Handler() {
                            @Override
                            public void add(
                                    UUID id,
                                    net.minecraft.network.chat.Component name,
                                    float progress,
                                    BossEvent.BossBarColor color,
                                    BossEvent.BossBarOverlay overlay,
                                    boolean darken,
                                    boolean music,
                                    boolean fog) {
                                other[0] = !id.equals(ours) && !HudBars.isHud(id);
                            }
                        });
                if (other[0]) {
                    var _ = ctx.write(ClientboundBossEventPacket.createRemovePacket(ours));
                    var _ = ctx.write(ClientboundBossEventPacket.createAddPacket(hud.bar));
                }
            }
        }
    }
}
