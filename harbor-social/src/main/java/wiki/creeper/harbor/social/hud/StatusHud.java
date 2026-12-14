package wiki.creeper.harbor.social.hud;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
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

    /** Alpha levels per tick while fading (15 levels: about 0.4 s). */
    private static final int FADE_STEP = 2;

    /** Pending notices kept while the rows are full. */
    private static final int PENDING_MAX = 8;

    /** Ticks between title checks and between dock mate reloads. */
    private static final int TITLE_EVERY = 20;

    private static final long MATES_EVERY = 20L * 60 * 5;

    private static final class Row {
        final Component text;
        final float width;
        int alpha;
        int dy;
        boolean leaving;
        long until;

        Row(Component text, float width) {
            this.text = text;
            this.width = width;
        }
    }

    private static final class Hud {
        final ServerBossEvent bar;
        volatile boolean added;
        final List<Row> rows = new ArrayList<>();
        final ArrayDeque<Row> pending = new ArrayDeque<>();
        @Nullable Component title;
        @Nullable Component sent;

        Hud(UUID id) {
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
    private final Map<UUID, Hud> huds = new ConcurrentHashMap<>();
    private final Map<UUID, Set<UUID>> mateSets = new ConcurrentHashMap<>();
    private long tick;

    public StatusHud(Social social, FriendService friends) {
        this.social = social;
        this.friends = friends;
        this.mates = new MateStore(social.api().database());
        this.titles =
                Bukkit.getPluginManager().isPluginEnabled("Harbor-Season")
                        ? SeasonTitles.source(social.api())
                        : _ -> Optional.empty();
    }

    public void start(Tasks tasks) {
        Bukkit.getOnlinePlayers().forEach(this::attach);
        var _ = tasks.timer(1, 1, this::step);
        var _ =
                tasks.timer(
                        MATES_EVERY,
                        MATES_EVERY,
                        () -> Bukkit.getOnlinePlayers().forEach(this::loadMates));
    }

    public void stop() {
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
            if (hud.pending.size() >= PENDING_MAX) {
                hud.pending.pollFirst();
            }
            hud.pending.add(new Row(text, GlyphText.width(text)));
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
        hud.title = title(player);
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

    private Component title(Player player) {
        return titles.apply(player.getUniqueId())
                .orElseGet(() -> social.api().messages().get("social.hud.no_title"));
    }

    /** One animation step for every player (main thread, every tick). */
    private void step() {
        tick++;
        long life = 20L * Math.max(1, social.balance().noticeSeconds());
        boolean titles = tick % TITLE_EVERY == 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Hud hud = huds.get(player.getUniqueId());
            if (hud == null) {
                continue;
            }
            if (titles) {
                hud.title = title(player);
            }
            animate(hud, life);
            send(player, hud);
        }
    }

    private void animate(Hud hud, long life) {
        List<Row> rows = hud.rows;
        boolean anyLeaving = false;
        for (Row row : rows) {
            if (!row.leaving && tick >= row.until) {
                row.leaving = true;
            }
            anyLeaving |= row.leaving;
        }
        // Full and someone waiting: the top notice makes room
        if (!hud.pending.isEmpty() && rows.size() >= StatusLine.ROWS && !anyLeaving) {
            rows.getFirst().leaving = true;
        }
        for (Row row : rows) {
            if (row.leaving) {
                row.alpha = Math.max(0, row.alpha - FADE_STEP);
            } else if (row.alpha < StatusLine.OPAQUE) {
                row.alpha = Math.min(StatusLine.OPAQUE, row.alpha + FADE_STEP);
            }
            row.dy = row.dy * 6 / 10; // eases into place: 25, 15, 9, 5, 3, 1, 0
        }
        for (int i = 0; i < rows.size(); ) {
            Row row = rows.get(i);
            if (row.leaving && row.alpha == 0) {
                rows.remove(i);
                // the rows below take its place, sliding up from where they were
                for (int j = i; j < rows.size(); j++) {
                    rows.get(j).dy = Math.min(25, rows.get(j).dy + StatusLine.ROW_PITCH);
                }
            } else {
                i++;
            }
        }
        while (!hud.pending.isEmpty() && rows.size() < StatusLine.ROWS) {
            Row row = hud.pending.pollFirst();
            row.until = tick + life;
            rows.add(row);
        }
    }

    /** Sends the title if it changed (main thread). */
    private void send(Player player, Hud hud) {
        Component title = hud.title;
        if (title == null) {
            return;
        }
        Component name = Component.text(player.getName(), NamedTextColor.WHITE);
        StatusLine line =
                new StatusLine().panel(title, GlyphText.width(title), name, GlyphText.width(name));
        for (int i = 0; i < hud.rows.size(); i++) {
            Row row = hud.rows.get(i);
            line.row(i, row.alpha, row.dy, row.text, row.width);
        }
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
