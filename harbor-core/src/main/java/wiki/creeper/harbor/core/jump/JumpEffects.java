package wiki.creeper.harbor.core.jump;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import wiki.creeper.harbor.core.api.ItemModels;

/** One shared, non-persistent set per loaded pad, independent of the viewer's particle settings. */
final class JumpEffects {
    private static final float BEAM_WIDTH = 1.7f;
    private static final int PERIOD = 48;
    private final IdentityHashMap<JumpZone, Visual> active = new IdentityHashMap<>();

    private static final class Visual {
        final List<ItemDisplay> parts = new ArrayList<>(4);
        float height;
        int seen;
        int pulse;

        void remove() {
            parts.forEach(ItemDisplay::remove);
        }

        void animate(int tick) {
            for (int i = 0; i < 2; i++) {
                int age = Math.floorMod(tick + i * (PERIOD / 2), PERIOD);
                float phase = age / (float) (PERIOD - 4);
                float diameter = BEAM_WIDTH * (1.09f - .13f * phase);
                pose(
                        parts.get(i + 2),
                        height * (.05f + .83f * phase),
                        diameter,
                        1,
                        diameter,
                        age == 0 ? 0 : 4);
            }
            if (pulse > 0) {
                float width = BEAM_WIDTH * (pulse == 12 ? 1.12f : 1);
                pose(parts.get(1), height / 2, width, height, 1, 4);
                pulse -= 4;
            }
        }
    }

    private static void pose(
            ItemDisplay display, float y, float xScale, float yScale, float zScale, int duration) {
        display.setInterpolationDuration(duration);
        display.setTransformation(
                new Transformation(
                        new Vector3f(0, y, 0),
                        new Quaternionf(),
                        new Vector3f(xScale, yScale, zScale),
                        new Quaternionf()));
        display.setInterpolationDelay(0);
    }

    private static ItemDisplay spawn(World world, Location origin, ItemStack model, boolean beam) {
        return world.spawn(
                origin,
                ItemDisplay.class,
                d -> {
                    d.setPersistent(false);
                    d.setGravity(false);
                    d.setInvulnerable(true);
                    d.setBrightness(new Display.Brightness(15, 15));
                    d.setBillboard(beam ? Display.Billboard.VERTICAL : Display.Billboard.FIXED);
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    d.setItemStack(model);
                    d.setShadowRadius(0);
                    d.setViewRange(.5f);
                    d.addScoreboardTag("harbor_jumpzone");
                });
    }

    static float clearance(double origin, double ceiling) {
        return (float) Math.clamp(ceiling - origin - .03, .1, 4);
    }

    private static float height(World world, Location origin) {
        int y = origin.getBlockY() + 1;
        while (y < world.getMaxHeight()
                && y < origin.getY() + 4.03
                && world.getBlockAt(origin.getBlockX(), y, origin.getBlockZ()).isPassable()) y++;
        return clearance(origin.getY(), y);
    }

    void show(World world, JumpZone zone, int tick) {
        Location origin = new Location(world, zone.x(), zone.y() + .09, zone.z());
        if (!world.isChunkLoaded(origin.getBlockX() >> 4, origin.getBlockZ() >> 4)) return;
        Visual visual = active.get(zone);
        if (visual != null) {
            if (tick % 40 == 0 && tick != visual.seen && visual.height != height(world, origin)) {
                remove(zone);
            } else {
                visual.seen = tick;
                return;
            }
        }
        ItemStack base = ItemStack.of(Material.PAPER),
                shaft = ItemStack.of(Material.PAPER),
                halo = ItemStack.of(Material.PAPER);
        if (!ItemModels.apply(base, "harbor:jumpzone/base")
                || !ItemModels.apply(shaft, "harbor:jumpzone/shaft")
                || !ItemModels.apply(halo, "harbor:jumpzone/halo")) return;
        Visual created = new Visual();
        try {
            created.seen = tick;
            created.height = height(world, origin);
            created.parts.add(spawn(world, origin, base, false));
            created.parts.add(spawn(world, origin, shaft, true));
            created.parts.add(spawn(world, origin, halo, false));
            created.parts.add(spawn(world, origin, halo, false));
            float width = (float) (2 * JumpZone.RADIUS * 64 / 60);
            pose(created.parts.getFirst(), 0, width, 1, width, 0);
            pose(created.parts.get(1), created.height / 2, BEAM_WIDTH, created.height, 1, 0);
            created.animate(tick);
            active.put(zone, created);
        } catch (RuntimeException ex) {
            created.remove();
            throw ex;
        }
    }

    void pulse(JumpZone zone) {
        Visual visual = active.get(zone);
        if (visual != null) visual.pulse = 12;
    }

    void tick(int tick) {
        if (tick % 4 != 0) return;
        active.values()
                .removeIf(
                        v -> {
                            if (tick - v.seen > 24
                                    || v.parts.stream().anyMatch(part -> !part.isValid())) {
                                v.remove();
                                return true;
                            }
                            v.animate(tick);
                            return false;
                        });
    }

    void remove(JumpZone zone) {
        Visual v = active.remove(zone);
        if (v != null) v.remove();
    }

    void clear() {
        active.values().forEach(Visual::remove);
        active.clear();
    }
}
