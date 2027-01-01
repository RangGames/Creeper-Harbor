package wiki.creeper.harbor.core.furniture;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.Particle;
import org.bukkit.Registry;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.scheduler.BukkitTask;
import org.bukkit.util.Transformation;
import org.joml.AxisAngle4f;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.core.task.Tasks;

/** Track the loaded displays and the effects scheduled for them. */
final class FurnitureVisuals {
    private final FurnitureManager furniture;

    /** Light of glowing furniture models: full block and sky light whatever the world light. */
    static final Display.Brightness GLOW = new Display.Brightness(15, 15);

    /**
     * Ticks between two motion updates of a spinning or floating model (proposed). The client
     * interpolates the transformation over the same ticks, so the motion is smooth.
     */
    private static final int MOTION_PERIOD = 4;

    /** Motion updates between two puffs of a piece's particle (proposed: soft, not a stream). */
    private static final int PARTICLE_EVERY = 2;

    /** Fresh green tint for furniture using tinted_leaves (proposed value). */
    private static final Color LEAF_GREEN = Color.fromRGB(0x61BC40);

    /** Loaded models of furniture that moves or sparkles (proposed); dropped once unloaded. */
    private final Set<ItemDisplay> lively = new HashSet<>();

    private final Tasks tasks;
    private final Set<UUID> hissing = new HashSet<>();
    private final BukkitTask livelyTask;

    private int livelyTicks;

    FurnitureVisuals(FurnitureManager furniture, Tasks tasks) {
        this.furniture = furniture;
        this.tasks = tasks;
        this.livelyTask = tasks.timer(MOTION_PERIOD, MOTION_PERIOD, this::animate);
    }

    void track(ItemDisplay display, FurnitureDef def) {
        if (lively(def)) lively.add(display);
    }

    void shutdown() {
        livelyTask.cancel();
        lively.clear();
    }

    void hiss(Interaction box) {
        UUID key = box.getUniqueId();
        if (!hissing.add(key)) return;
        tasks.later(24, () -> hissing.remove(key));
        double height = box.getInteractionHeight();
        Location head = FurnitureManager.feet(box).add(0, height * .81, 0);
        box.getWorld().playSound(head, Sound.ENTITY_CREEPER_PRIMED, .65f, height > 1 ? 1f : 1.25f);
        for (int i = 0; i < 3; i++) {
            int burst = i;
            tasks.later(
                    1 + i * 3,
                    () -> {
                        if (!box.isValid()) return;
                        double radius = box.getInteractionWidth() * .62;
                        double phase = ThreadLocalRandom.current().nextDouble(Math.PI * 2);
                        for (int j = 0; j < 7; j++) {
                            double angle = phase + j * Math.PI * 2 / 7;
                            Location at =
                                    head.clone()
                                            .add(
                                                    radius * Math.cos(angle),
                                                    height
                                                            * (burst * .085
                                                                    + ThreadLocalRandom.current()
                                                                            .nextDouble(-.1, .11)),
                                                    radius * Math.sin(angle));
                            boolean smoke = (j + burst) % 3 == 0;
                            box.getWorld()
                                    .spawnParticle(
                                            smoke ? Particle.SMOKE : Particle.HAPPY_VILLAGER,
                                            at,
                                            1,
                                            0,
                                            0,
                                            0,
                                            smoke ? .012 : 0);
                        }
                    });
        }
    }

    /** Offset of the model along its local Z axis. */
    static float wallShift(FurnitureDef def, float yaw) {
        if (def.wallOffset() == 0 || yaw % 90 == 0) return (float) def.wallOffset();
        // At an angle the leading corner reaches the wall before the centre of the back edge.
        double angle = Math.toRadians(Math.abs(Location.normalizeYaw(yaw)) % 90);
        double major = Math.max(Math.cos(angle), Math.sin(angle));
        double minor = Math.min(Math.cos(angle), Math.sin(angle));
        return (float) (def.wallOffset() + (0.5 - minor * def.width() / 2) / major - 0.5);
    }

    static Transformation modelTransform(FurnitureDef def, float yaw) {
        float scale = (float) def.scale();
        return new Transformation(
                // The display faces away from the placer. Local +Z points into the wall.
                new Vector3f(0f, 0f, wallShift(def, yaw)),
                new AxisAngle4f((float) Math.toRadians(def.yaw()), 0f, 1f, 0f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f());
    }

    void syncLoaded() {
        for (World world : Bukkit.getWorlds()) {
            world.getEntitiesByClass(ItemDisplay.class).forEach(this::syncGlow);
        }
    }

    void syncGlow(Entity entity) {
        if (!(entity instanceof ItemDisplay display) || !FurnitureManager.isFurniture(display)) {
            return;
        }
        Optional<FurnitureDef> def = FurnitureManager.furnitureOf(display).flatMap(furniture::def);
        def.map(d -> modelTransform(d, display.getLocation().getYaw()))
                .filter(t -> !t.equals(display.getTransformation()))
                .ifPresent(display::setTransformation);
        if (def.filter(FurnitureVisuals::lively).isPresent()) {
            lively.add(display);
        }
        boolean glow = def.map(FurnitureDef::glow).orElse(false);
        if (glow) {
            if (!GLOW.equals(display.getBrightness())) {
                display.setBrightness(GLOW);
            }
        } else if (GLOW.equals(display.getBrightness())) {
            display.setBrightness(null);
        }
    }

    /** Whether the piece moves or sparkles (proposed), so its model is kept in {@link #lively}. */
    private static boolean lively(FurnitureDef def) {
        return def.particle() != null || def.spin() != 0 || def.bob() > 0;
    }

    /**
     * Moves and sparkles the loaded lively pieces (proposed): spinning and floating models get
     * their next pose, interpolated by the client over {@link #MOTION_PERIOD} ticks, and every
     * {@link #PARTICLE_EVERY} updates a particle or two rise on a ring just outside the hitbox.
     */
    private void animate() {
        int tick = livelyTicks++;
        boolean puff = tick % PARTICLE_EVERY == 0;
        double now = Bukkit.getCurrentTick() + MOTION_PERIOD;
        lively.removeIf(
                display -> {
                    if (!display.isValid()) {
                        return true;
                    }
                    FurnitureDef def =
                            FurnitureManager.furnitureOf(display)
                                    .flatMap(furniture::def)
                                    .orElse(null);
                    if (def == null || !lively(def)) {
                        return true;
                    }
                    if (display.getTrackedBy().isEmpty()) {
                        return false; // nobody sees it
                    }
                    if (def.spin() != 0 || def.bob() > 0) {
                        display.setInterpolationDelay(0);
                        display.setInterpolationDuration(MOTION_PERIOD);
                        display.setTransformation(motionTransform(def, now, bobPhase(display)));
                    }
                    if (puff && def.particle() != null) {
                        Particle particle = particle(def.particle());
                        if (particle != null
                                && particleDue(tick, particle == Particle.TINTED_LEAVES)) {
                            sparkle(display, def, particle);
                        }
                    }
                    return false;
                });
    }

    /**
     * Where in its float a piece starts (0~1, proposed), from its model's id: every placed piece
     * floats on its own beat, so neighbours never rise and fall together.
     */
    private static double bobPhase(ItemDisplay display) {
        return Math.floorMod(display.getUniqueId().hashCode(), 1000) / 1000.0;
    }

    /** {@link #modelTransform} turned by the spin and lifted by the float at this tick. */
    private static Transformation motionTransform(FurnitureDef def, double tick, double phase) {
        double turn = def.spin() == 0 ? 0 : tick / (def.spin() * 20.0);
        float angle = (float) (Math.toRadians(def.yaw()) + (turn - Math.floor(turn)) * Math.PI * 2);
        float lift =
                (float)
                        (def.bob()
                                * (1
                                        - Math.cos(
                                                (tick / (def.bobSeconds() * 20.0) + phase)
                                                        * Math.PI
                                                        * 2))
                                / 2);
        float scale = (float) def.scale();
        return new Transformation(
                new Vector3f(0f, lift, 0f),
                new AxisAngle4f(angle, 0f, 1f, 0f),
                new Vector3f(scale, scale, scale),
                new AxisAngle4f());
    }

    /** Long-lived leaves use one in three of the normal emission periods. */
    static boolean particleDue(int tick, boolean leaves) {
        return tick % (leaves ? 3 * PARTICLE_EVERY : PARTICLE_EVERY) == 0;
    }

    /** A particle or two on a ring just outside the hitbox, from the floor to the top. */
    private static void sparkle(ItemDisplay display, FurnitureDef def, Particle particle) {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        Location model = display.getLocation();
        double floor = model.getY() - def.offsetY();
        int puffs = random.nextInt(3) == 0 ? 2 : 1;
        for (int i = 0; i < puffs; i++) {
            double angle = random.nextDouble(Math.PI * 2);
            double radius = def.width() / 2 * random.nextDouble(0.85, 1.3);
            model.getWorld()
                    .spawnParticle(
                            particle,
                            model.getX() + Math.cos(angle) * radius,
                            floor + random.nextDouble(0.2, def.height()),
                            model.getZ() + Math.sin(angle) * radius,
                            1,
                            0,
                            0,
                            0,
                            0.005,
                            particle == Particle.TINTED_LEAVES ? LEAF_GREEN : null);
        }
    }

    /** Only accept particles whose required data is supplied by sparkle. */
    private static @Nullable Particle particle(String key) {
        NamespacedKey nk = NamespacedKey.fromString(key);
        Particle particle = nk == null ? null : Registry.PARTICLE_TYPE.get(nk);
        return particle != null
                        && (particle == Particle.TINTED_LEAVES
                                || particle.getDataType() == Void.class)
                ? particle
                : null;
    }

    // ------------------------------------------------------------------ Helpers

}
