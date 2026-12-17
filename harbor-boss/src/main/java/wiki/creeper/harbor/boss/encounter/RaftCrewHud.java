package wiki.creeper.harbor.boss.encounter;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.jspecify.annotations.Nullable;

/** One private health bar and rescue beacon per viewer, independent of the combat action bar. */
final class RaftCrewHud {
    private final Encounter e;
    private final Map<UUID, View> views = new HashMap<>();

    RaftCrewHud(Encounter e) {
        this.e = e;
    }

    void update(long now) {
        var crew =
                e.onlinePlayers().stream()
                        .filter(
                                p -> {
                                    Member m = e.members.get(p.getUniqueId());
                                    return m != null && m.present() && e.inArena(BossItems.loc(p));
                                })
                        .toList();
        if (crew.size() != 2 || !e.fight.state().fighting() || e.catfish.closing()) {
            clear();
            return;
        }
        for (int i = 0; i < 2; i++) {
            Player viewer = crew.get(i);
            Player ally = crew.get(1 - i);
            Member member = e.members.get(ally.getUniqueId());
            if (member != null)
                views.computeIfAbsent(viewer.getUniqueId(), ignored -> new View(viewer))
                        .render(viewer, ally, member, now);
        }
    }

    void clear() {
        views.forEach(
                (id, view) -> {
                    Player player = Bukkit.getPlayer(id);
                    if (player != null) player.hideBossBar(view.bar);
                    view.removeMarker();
                });
        views.clear();
    }

    static String direction(double dx, double dz, float yaw) {
        double bearing = Math.toDegrees(Math.atan2(-dx, dz));
        int sector = Math.floorMod(Math.round((bearing - yaw) / 45), 8);
        return switch (sector) {
            case 0 -> "↑";
            case 1 -> "↗";
            case 2 -> "→";
            case 3 -> "↘";
            case 4 -> "↓";
            case 5 -> "↙";
            case 6 -> "←";
            default -> "↖";
        };
    }

    static BossBar.Color color(double fraction, boolean down) {
        if (down || fraction <= .3) return BossBar.Color.RED;
        return fraction <= .6 ? BossBar.Color.YELLOW : BossBar.Color.GREEN;
    }

    private final class View {
        final BossBar bar =
                BossBar.bossBar(
                        Component.empty(), 1, BossBar.Color.GREEN, BossBar.Overlay.PROGRESS);
        private @Nullable TextDisplay marker;

        View(Player viewer) {
            viewer.showBossBar(bar);
        }

        void render(Player viewer, Player ally, Member member, long now) {
            var attr = ally.getAttribute(Attribute.MAX_HEALTH);
            double max = attr != null ? attr.getValue() : 20;
            double hp = ally.getHealth();
            double ratio = Math.clamp(hp / Math.max(1, max), 0, 1);
            boolean down = member.fallen(now);
            bar.progress((float) ratio);
            bar.color(color(ratio, down));
            var player = Placeholder.unparsed("player", member.name);
            var health =
                    Placeholder.unparsed(
                            "health", (int) Math.ceil(hp) + "/" + (int) Math.ceil(max));
            if (!down) {
                removeMarker();
                bar.name(e.msg("raft.ally_hp", player, health));
                return;
            }
            Location at = BossItems.loc(ally);
            Location from = BossItems.loc(viewer);
            double distance = at.distance(from);
            boolean near = distance <= e.bb.tuning().rescueRange();
            String arrow =
                    direction(at.getX() - from.getX(), at.getZ() - from.getZ(), from.getYaw());
            bar.name(
                    e.msg(
                            near ? "raft.ally_near" : "raft.ally_down",
                            player,
                            health,
                            Placeholder.unparsed("arrow", arrow),
                            Placeholder.unparsed(
                                    "distance", Integer.toString((int) Math.ceil(distance)))));
            beacon(viewer, at, near);
        }

        private void beacon(Player viewer, Location at, boolean near) {
            Location top = at.clone().add(0, 2.4, 0);
            TextDisplay sign = marker;
            if (sign == null || !sign.isValid()) {
                sign =
                        e.world.spawn(
                                top,
                                TextDisplay.class,
                                t -> {
                                    t.setVisibleByDefault(false);
                                    t.setPersistent(false);
                                    t.setBillboard(Display.Billboard.CENTER);
                                    t.setSeeThrough(true);
                                    t.setShadowed(true);
                                    t.setBrightness(new Display.Brightness(15, 15));
                                    t.setTeleportDuration(4);
                                    t.text(e.msg("raft.rescue_marker"));
                                });
                marker = sign;
                viewer.showEntity(e.mgr.plugin(), sign);
                viewer.playSound(at, Sound.BLOCK_BELL_USE, 1.2f, 1.4f);
            } else if (BossItems.loc(sign).distanceSquared(top) > .01) {
                var _ = sign.teleport(top);
            }
            var dust =
                    new Particle.DustOptions(near ? Color.LIME : Color.fromRGB(255, 75, 62), 1.4f);
            for (int i = 0; i < 12; i++) {
                double angle = i * Math.PI / 6;
                viewer.spawnParticle(
                        Particle.DUST,
                        at.clone().add(Math.cos(angle) * .85, .16, Math.sin(angle) * .85),
                        1,
                        0,
                        0,
                        0,
                        0,
                        dust);
                if (!near)
                    viewer.spawnParticle(
                            Particle.DUST,
                            at.clone().add(0, .3 + .15 * i, 0),
                            1,
                            .05,
                            0,
                            .05,
                            0,
                            dust);
            }
        }

        void removeMarker() {
            if (marker != null) marker.remove();
            marker = null;
        }
    }
}
