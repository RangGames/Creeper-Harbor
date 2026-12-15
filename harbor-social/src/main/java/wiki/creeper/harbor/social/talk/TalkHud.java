package wiki.creeper.harbor.social.talk;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.server.level.ServerBossEvent;
import net.minecraft.world.BossEvent;
import org.bukkit.Bukkit;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HudBars;

/**
 * The boss bar that carries the Sora Talk HUD ({@link TalkHudLine}): an invisible (pink) {@link
 * HudBars} bar per player, added when the HUD is shown, renamed when it changes and removed when it
 * is hidden. While it is up it is kept behind every other boss bar (HUD bars aside), as the status
 * HUD does. Main thread.
 */
final class TalkHud {

    private static final String HANDLER = "harbor_talk_hud";

    private static final class Bar {
        final ServerBossEvent bar;
        volatile boolean added;
        @Nullable Component sent;

        Bar() {
            bar =
                    new ServerBossEvent(
                            HudBars.newId(),
                            net.minecraft.network.chat.Component.empty(),
                            BossEvent.BossBarColor.PINK,
                            BossEvent.BossBarOverlay.PROGRESS);
        }
    }

    private final Map<UUID, Bar> bars = new ConcurrentHashMap<>();

    /** Shows the title (adding the bar if needed); does nothing if it did not change. */
    void show(Player player, Component title) {
        Bar bar = bars.computeIfAbsent(player.getUniqueId(), _ -> new Bar());
        if (title.equals(bar.sent)) {
            return;
        }
        bar.sent = title;
        bar.bar.setName(PaperAdventure.asVanilla(title));
        if (!bar.added) {
            bar.added = true;
            Channel channel = channel(player);
            channel.eventLoop()
                    .execute(
                            () -> {
                                if (channel.pipeline().get(HANDLER) != null) {
                                    channel.pipeline().remove(HANDLER);
                                }
                                if (channel.pipeline().get("packet_handler") != null) {
                                    channel.pipeline()
                                            .addBefore("packet_handler", HANDLER, new Filter(bar));
                                }
                            });
            packet(player, ClientboundBossEventPacket.createAddPacket(bar.bar));
        } else {
            packet(player, ClientboundBossEventPacket.createUpdateNamePacket(bar.bar));
        }
    }

    /** Takes the bar away. */
    void hide(Player player) {
        Bar bar = bars.remove(player.getUniqueId());
        if (bar == null) {
            return;
        }
        Channel channel = channel(player);
        channel.eventLoop()
                .execute(
                        () -> {
                            if (channel.pipeline().get(HANDLER) instanceof Filter f
                                    && f.bar == bar) {
                                channel.pipeline().remove(HANDLER);
                            }
                        });
        if (bar.added) {
            packet(player, ClientboundBossEventPacket.createRemovePacket(bar.bar.getId()));
        }
    }

    void quit(UUID player) {
        bars.remove(player);
    }

    /** Takes every bar away (plugin disable). */
    void stop() {
        for (UUID id : Map.copyOf(bars).keySet()) {
            Player p = Bukkit.getPlayer(id);
            if (p != null) {
                hide(p);
            }
        }
        bars.clear();
    }

    private static void packet(Player player, net.minecraft.network.protocol.Packet<?> packet) {
        ((CraftPlayer) player).getHandle().connection.send(packet);
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    /** Keeps the bar behind every other boss bar (other HUD bars aside). */
    private static final class Filter extends ChannelDuplexHandler {
        private final Bar bar;

        Filter(Bar bar) {
            this.bar = bar;
        }

        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            super.write(ctx, msg, promise);
            if (msg instanceof ClientboundBossEventPacket boss && bar.added) {
                UUID ours = bar.bar.getId();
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
                    var _ = ctx.write(ClientboundBossEventPacket.createAddPacket(bar.bar));
                }
            }
        }
    }
}
