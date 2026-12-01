package wiki.creeper.harbor.boss.encounter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import wiki.creeper.harbor.boss.logic.Geometry;

/**
 * One snag of the hook phase (proposed): a mud clump or reed tangle the boss threw on an anchor's
 * line. A glowing BlockDisplay floats on the water with an Interaction for right-clicks and harpoon
 * hits; a dust ring shrinks over the clearing window and a dotted line ties it to the anchor it
 * pulls. Entities are shown only to viewers. Main thread only.
 */
final class Snag {

    /** Marker size (blocks, proposed value). */
    private static final float SIZE = 0.9f;

    /** Hitbox a bit larger than the marker so it is easy to click and to hit (proposed value). */
    private static final float HITBOX = 1.4f;

    final int id;
    final UUID anchor;
    final String anchorName;
    final Location at;
    final long start;
    final long end;
    int clicksLeft;
    private final BlockDisplay display;
    private final Interaction hitbox;
    private final Particle.DustOptions dust;

    Snag(
            Plugin plugin,
            int id,
            Member anchor,
            Location at,
            long start,
            long end,
            int clicks,
            Material block,
            int color,
            boolean visibleByDefault,
            Collection<? extends Player> viewers) {
        this.id = id;
        this.anchor = anchor.uuid;
        this.anchorName = anchor.name;
        this.at = at.clone();
        this.start = start;
        this.end = end;
        this.clicksLeft = clicks;
        this.dust = new Particle.DustOptions(Color.fromRGB(color & 0xFFFFFF), 1.1f);
        var world = at.getWorld();
        display =
                world.spawn(
                        at,
                        BlockDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setVisibleByDefault(visibleByDefault);
                            d.setBlock(block.createBlockData());
                            d.setGlowing(true);
                            d.setGlowColorOverride(Color.fromRGB(color & 0xFFFFFF));
                            d.setTransformation(
                                    new Transformation(
                                            new Vector3f(-SIZE / 2, -0.3f, -SIZE / 2),
                                            new AxisAngle4f(),
                                            new Vector3f(SIZE, SIZE, SIZE),
                                            new AxisAngle4f()));
                        });
        hitbox =
                world.spawn(
                        at.clone().add(0, -0.4, 0),
                        Interaction.class,
                        x -> {
                            x.setPersistent(false);
                            x.setVisibleByDefault(visibleByDefault);
                            x.setInteractionWidth(HITBOX);
                            x.setInteractionHeight(HITBOX);
                            x.setResponsive(true);
                        });
        if (!visibleByDefault) {
            for (Player p : viewers) {
                p.showEntity(plugin, display);
                p.showEntity(plugin, hitbox);
            }
        }
    }

    Interaction hitbox() {
        return hitbox;
    }

    /**
     * Where a harpoon segment from → to enters the hitbox (0..1 along the segment), or −1 for a
     * miss.
     */
    double intersect(Location from, Location to) {
        Location h = BossItems.loc(hitbox);
        return Geometry.Aabb.interaction(h.getX(), h.getY(), h.getZ(), HITBOX, HITBOX)
                .grow(0.2)
                .intersect(from.getX(), from.getY(), from.getZ(), to.getX(), to.getY(), to.getZ());
    }

    /** Shrinking ring and the dotted line to the anchor (called every 2 ticks). */
    void particles(long now, Collection<? extends Player> viewers, Location anchorAt) {
        double left = 1.0 - Math.clamp((double) (now - start) / Math.max(1, end - start), 0, 1);
        double r = 0.4 + 1.2 * left;
        List<double[]> ring = new ArrayList<>();
        for (int i = 0; i < 14; i++) {
            double a = Math.PI * 2 * i / 14;
            ring.add(new double[] {at.getX() + Math.cos(a) * r, at.getZ() + Math.sin(a) * r});
        }
        double dx = anchorAt.getX() - at.getX();
        double dz = anchorAt.getZ() - at.getZ();
        for (Player p : viewers) {
            for (double[] pt : ring) {
                p.spawnParticle(Particle.DUST, pt[0], at.getY() + 0.1, pt[1], 1, 0, 0, 0, 0, dust);
            }
            for (int i = 1; i < 6; i++) {
                double t = i / 6.0;
                p.spawnParticle(
                        Particle.DUST,
                        at.getX() + dx * t,
                        at.getY() + 0.4 + 0.6 * t,
                        at.getZ() + dz * t,
                        1,
                        0,
                        0,
                        0,
                        0,
                        dust);
            }
        }
    }

    /** Arc of dust from the boss to where the snag lands (shown once when thrown). */
    static void throwArc(
            Location from, Location to, int color, Collection<? extends Player> viewers) {
        Particle.DustOptions d = new Particle.DustOptions(Color.fromRGB(color & 0xFFFFFF), 1.4f);
        for (Player p : viewers) {
            for (int i = 0; i <= 12; i++) {
                double t = i / 12.0;
                double x = from.getX() + (to.getX() - from.getX()) * t;
                double z = from.getZ() + (to.getZ() - from.getZ()) * t;
                double y = from.getY() + 1 + (to.getY() - from.getY() - 1) * t + 4 * t * (1 - t);
                p.spawnParticle(Particle.DUST, x, y, z, 1, 0, 0, 0, 0, d);
            }
        }
    }

    void remove() {
        display.remove();
        hitbox.remove();
    }
}
