package wiki.creeper.harbor.jobs.service;

import io.netty.channel.Channel;
import io.netty.channel.ChannelDuplexHandler;
import io.netty.channel.ChannelHandlerContext;
import io.netty.channel.ChannelPromise;
import io.papermc.paper.adventure.PaperAdventure;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.minecraft.network.protocol.game.ClientboundBossEventPacket;
import net.minecraft.network.protocol.game.ClientboundSetExperiencePacket;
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
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.HudBars;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.jobs.api.JobState;
import wiki.creeper.harbor.jobs.api.event.JobLevelUpEvent;

/**
 * The HUD's level and experience (proposed, docs/jobs.md "HUD"): the client experience bar shows
 * progress. The zero-width boss title carries the center badge, its short flash and the "EXP 98%
 * (1234/1234)" line that the pack's text shader moves to the bottom left (the pack draws the bar
 * and the number, see harbor-pack position_tex_color.vsh).
 *
 * <p>Only the client's view changes: every experience packet on its way out is replaced with the
 * job values, so vanilla experience (orbs, the saved inventory value) never shows. The values are
 * sent again every few seconds with the progress nudged by one float step: the client only shows
 * the experience bar instead of the locator bar for 100 ticks after the progress changes, and the
 * HUD keeps the experience bar (the pack hides the locator bar).
 *
 * <p>The EXP boss bar is added last so it never pushes other boss bars down: when another bar is
 * added on the wire, this one is removed and added again right behind it (bars are drawn in the
 * order they were added). Its colour is pink, which the pack draws invisible.
 *
 * <p>The same title starts with the air timer while the player is under water or short of air
 * (where the client would draw the air bubbles, which the pack hides): one of {@link
 * JobHudLine#AIR_FRAMES} icon frames for the air left, moved onto the crosshair by text.vsh.
 */
public final class JobHud implements Listener {

    private static final String HANDLER = "harbor_job_hud";
    private static final long REFRESH_TICKS = 20;
    private static final int NUDGE_EVERY = 3; // refreshes: 60 ticks, under the client's 100
    private static final long AIR_TICKS = 2;

    private record View(int level, float progress, long exp, long need) {}

    private static final class Hud {
        final ServerBossEvent bar;
        volatile @Nullable View view;
        volatile @Nullable ClientboundSetExperiencePacket xp;
        volatile boolean added;
        boolean nudged;
        @Nullable Component line;
        int flash;
        boolean levelChanged;
        int air = -1; // shown air frame, -1 = hidden

        Hud(UUID id) {
            bar =
                    new ServerBossEvent(
                            id,
                            net.minecraft.network.chat.Component.empty(),
                            BossEvent.BossBarColor.PINK,
                            BossEvent.BossBarOverlay.PROGRESS);
        }
    }

    private final HarborApi api;
    private final JobsManager jobs;
    private final Map<UUID, Hud> huds = new ConcurrentHashMap<>();
    private int refreshes;

    public JobHud(HarborApi api, JobsManager jobs) {
        this.api = api;
        this.jobs = jobs;
    }

    public void start(Tasks tasks) {
        Bukkit.getOnlinePlayers().forEach(this::attach);
        var _ = tasks.timer(REFRESH_TICKS, REFRESH_TICKS, this::refresh);
        var _ = tasks.timer(AIR_TICKS, AIR_TICKS, this::refreshAir);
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
        update(player, hud, true);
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
            send(player, ClientboundBossEventPacket.createRemovePacket(hud.bar.getId()));
        }
    }

    private void refresh() {
        boolean nudge = ++refreshes % NUDGE_EVERY == 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            Hud hud = huds.get(player.getUniqueId());
            if (hud != null) {
                update(player, hud, nudge);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onLevelUp(JobLevelUpEvent event) {
        Hud hud = huds.get(event.player());
        if (hud != null) hud.levelChanged = true;
    }

    private void refreshAir() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            Hud hud = huds.get(player.getUniqueId());
            if (hud != null && hud.levelChanged && !api.fx().hudSuppressed(player)) {
                hud.levelChanged = false;
                hud.flash = 1;
                update(player, hud, false);
                continue;
            }
            if (hud == null || hud.line == null) {
                continue;
            }
            if (api.fx().hudSuppressed(player)) {
                if (hud.added) {
                    hud.added = false;
                    send(player, ClientboundBossEventPacket.createRemovePacket(hud.bar.getId()));
                }
                continue;
            }
            int frame = airFrame(player);
            boolean animated = hud.flash > 0;
            if (animated && ++hud.flash > JobHudLine.FLASH_FRAMES) hud.flash = 0;
            if (!hud.added || frame != hud.air || animated) {
                hud.air = frame;
                sendTitle(player, hud);
            }
        }
    }

    /** The air icon frame the client would show bubbles for, or -1 when it shows none. */
    private static int airFrame(Player player) {
        int max = player.getMaximumAir();
        int air = Math.min(player.getRemainingAir(), max);
        if (max <= 0 || (air >= max && !player.isUnderWater())) {
            return -1;
        }
        int last = JobHudLine.AIR_FRAMES - 1;
        // ceil, so the empty frame shows only once the air is gone
        return Math.clamp((Math.max(0, air) * (long) last + max - 1) / max, 0, last);
    }

    private void sendTitle(Player player, Hud hud) {
        if (api.fx().hudSuppressed(player)) return;
        Component line = hud.line;
        if (line == null) {
            return;
        }
        View view = hud.view;
        Component title = JobHudLine.title(line, hud.air);
        if (view != null)
            title =
                    Component.empty()
                            .append(JobHudLine.badge(view.level(), hud.flash))
                            .append(title);
        hud.bar.setName(PaperAdventure.asVanilla(title));
        if (!hud.added) {
            hud.added = true;
            send(player, ClientboundBossEventPacket.createAddPacket(hud.bar));
        } else {
            send(player, ClientboundBossEventPacket.createUpdateNamePacket(hud.bar));
        }
    }

    /** Sends what changed (main thread). */
    private void update(Player player, Hud hud, boolean nudge) {
        Optional<HarborPlayer> loaded = api.players().get(player.getUniqueId());
        if (loaded.isEmpty()) {
            return;
        }
        JobState state = jobs.state(player.getUniqueId());
        long need = state.nextLevelExp();
        long exp = Math.max(0, state.exp());
        boolean capped = state.level() >= state.levelCap();
        // need 0 below the cap is Lv1 (Lv1 -> 2 costs nothing): an empty bar, not a full one
        float progress =
                need <= 0 ? (capped ? 0.9999f : 0f) : Math.min(0.9999f, (float) exp / need);
        View view = new View(state.level(), progress, exp, need);
        View old = hud.view;
        boolean changed = !view.equals(old);
        if (changed || hud.flash == 1) {
            hud.line = JobHudLine.of(exp, need, capped);
            hud.view = view;
            sendTitle(player, hud);
        }
        if (changed || nudge) {
            float shown = progress;
            if (!changed) {
                hud.nudged = !hud.nudged;
                shown = hud.nudged ? Math.nextDown(progress) : progress;
            } else {
                hud.nudged = false;
            }
            ClientboundSetExperiencePacket packet =
                    new ClientboundSetExperiencePacket(
                            shown,
                            (int) Math.min(Integer.MAX_VALUE, exp),
                            JobHudLine.hasBadge(view.level()) ? 0 : view.level());
            hud.xp = packet;
            send(player, packet);
        }
    }

    private static void send(Player player, net.minecraft.network.protocol.Packet<?> packet) {
        ((CraftPlayer) player).getHandle().connection.send(packet);
    }

    private static Channel channel(Player player) {
        return ((CraftPlayer) player).getHandle().connection.connection.channel;
    }

    /** Swaps experience packets for the job values and keeps the EXP bar the last boss bar. */
    private static final class Filter extends ChannelDuplexHandler {
        private final Hud hud;

        Filter(Hud hud) {
            this.hud = hud;
        }

        // Our own packet passes through as is: identity, not equality, tells it apart
        @SuppressWarnings("ReferenceEquality")
        @Override
        public void write(ChannelHandlerContext ctx, Object msg, ChannelPromise promise)
                throws Exception {
            if (msg instanceof ClientboundSetExperiencePacket packet) {
                ClientboundSetExperiencePacket ours = hud.xp;
                if (ours != null && packet != ours) {
                    super.write(ctx, ours, promise);
                    return;
                }
            }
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
                                // other HUD bars (status HUD) keep their place behind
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
