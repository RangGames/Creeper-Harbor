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
    private static final int STEP = 2;
    private static final int LEVELS = 12;
    private static final Frame[] FLOOR = cycle(32, true);
    private static final Frame[] RISE = cycle(48, false);

    record Frame(float y, float width, int opacity) {}

    private static double smooth(double v) {
        double x = Math.clamp(v, 0, 1);
        return x * x * (3 - 2 * x);
    }

    static Frame frame(boolean floor, double phase) {
        double radius = floor ? JumpZone.RADIUS * (1 - Math.pow(1 - phase, 1.55)) : 1;
        double y = floor ? 0 : .03 + .89 * (1 - Math.pow(1 - phase, 1.28));
        double alpha =
                floor
                        ? smooth(phase / .11) * smooth((1 - phase) / .34)
                        : smooth(phase / .09) * smooth((.98 - phase) / .89);
        // The visible ring occupies 120 of the 128 model units.
        return new Frame(
                (float) y, (float) (radius * 2 * 128 / 120), (int) Math.round(alpha * LEVELS));
    }

    private static Frame[] cycle(int ticks, boolean floor) {
        Frame[] frames = new Frame[ticks / STEP];
        for (int i = 0; i < frames.length; i++)
            frames[i] = frame(floor, i / (double) frames.length);
        return frames;
    }

    private final ItemStack[] base = new ItemStack[LEVELS + 1];
    private final ItemStack[] halo = new ItemStack[LEVELS + 1];

    private static boolean load(ItemStack[] models, String name, Frame[] frames) {
        models[0] = ItemStack.empty();
        for (Frame frame : frames) {
            int level = frame.opacity();
            if (models[level] != null) continue;
            ItemStack item = ItemStack.of(Material.PAPER);
            if (!ItemModels.apply(
                    item, "harbor:jumpzone/" + name + (level == LEVELS ? "" : "_" + level)))
                return false;
            models[level] = item;
        }
        return true;
    }

    private final IdentityHashMap<JumpZone, Visual> active = new IdentityHashMap<>();

    private final class Visual {
        final int[] levels = {-1, -1, -1, -1};
        final List<ItemDisplay> parts = new ArrayList<>(4);
        float height;
        int seen;
        int pulse;

        void remove() {
            parts.forEach(ItemDisplay::remove);
        }

        void ring(int part, int time, Frame[] cycle, ItemStack[] models) {
            int index = Math.floorMod(time, cycle.length);
            Frame f = cycle[index];
            boolean reset = index == 0 || levels[part] < 0;
            if (levels[part] != f.opacity()) {
                parts.get(part).setItemStack(models[f.opacity()]);
                levels[part] = f.opacity();
            }
            pose(
                    parts.get(part),
                    height * f.y(),
                    Math.max(.001f, f.width()),
                    1,
                    Math.max(.001f, f.width()),
                    reset ? 0 : STEP);
        }

        void animate(int tick) {
            int time = tick / STEP;
            ring(0, time, FLOOR, base);
            ring(2, time, RISE, halo);
            ring(3, time + RISE.length / 2, RISE, halo);
            if (pulse > 0 && tick % 4 == 0) {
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
        ItemStack shaft = ItemStack.of(Material.PAPER);
        if (!ItemModels.apply(shaft, "harbor:jumpzone/shaft")
                || !load(base, "base", FLOOR)
                || !load(halo, "halo", RISE)) return;
        Visual created = new Visual();
        try {
            created.seen = tick;
            created.height = height(world, origin);
            created.parts.add(spawn(world, origin, base[0], false));
            created.parts.add(spawn(world, origin, shaft, true));
            created.parts.add(spawn(world, origin, halo[0], false));
            created.parts.add(spawn(world, origin, halo[0], false));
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
        if (tick % STEP != 0) return;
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
