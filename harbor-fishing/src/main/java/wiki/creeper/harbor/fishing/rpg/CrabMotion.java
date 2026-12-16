package wiki.creeper.harbor.fishing.rpg;

import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.rig.Quat;
import wiki.creeper.harbor.common.rig.RigDef;
import wiki.creeper.harbor.common.rig.RigSampler;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.core.api.RigInstance;

/** Ground movement, animation and combat share a single position and clock. */
final class CrabMotion {
    static final int PERIOD = 2;

    enum Behavior {
        RETALIATORY,
        AGGRESSIVE,
        PEACEFUL;

        boolean targets(boolean provoked) {
            return this == AGGRESSIVE || (this == RETALIATORY && provoked);
        }
    }

    record Settings(
            Behavior behavior, double walk, double chase, double damage, int delay, int memory) {
        static Settings read(Balance b) {
            Behavior behavior =
                    switch (b.string("rpg.crab_behavior").orElse("retaliatory")) {
                        case "aggressive" -> Behavior.AGGRESSIVE;
                        case "peaceful" -> Behavior.PEACEFUL;
                        default -> Behavior.RETALIATORY;
                    };
            return new Settings(
                    behavior,
                    Math.clamp(b.number("rpg.crab_walk_speed", 1.3), .3, 4),
                    Math.clamp(b.number("rpg.crab_chase_speed", 2.6), .3, 4),
                    Math.max(0, b.number("rpg.crab_damage", 2)),
                    Math.max(10, b.integer("rpg.crab_attack_ticks", 30)),
                    20 * Math.clamp(b.integer("rpg.crab_chase_seconds", 10), 1, 120));
        }
    }

    private static final int HOME_RADIUS = 15;
    private static final int CHASE_RADIUS = 32;
    private final Location center;
    private final double clawOffset;
    private int detourTicks;
    private double detourAngle;
    private final RigInstance rig;
    private final Interaction hit;
    private final CrabLabel label;
    private @Nullable UUID attacker;
    private @Nullable UUID pinching;
    private int restsUntilDance = ThreadLocalRandom.current().nextInt(2, 6);
    private int anger;
    private int cooldown;
    private int pause;
    private int walking;
    private double heading;
    private double speed;
    private int side;
    private float facing;

    CrabMotion(Location center, RigInstance rig, Interaction hit, CrabLabel label, RigDef model) {
        this.center = center;
        clawOffset = clawOffset(model);
        this.rig = rig;
        this.hit = hit;
        this.label = label;
        facing = rig.yaw();
        rest();
    }

    // Measure the contact point in the authored pinch pose. The left claw extends
    // three model pixels along local -Z, one pixel below its hinge.
    static double clawOffset(RigDef model) {
        var pinch = model.animations().get("pinch");
        if (pinch == null) return 0;
        var pose = RigSampler.pose(model, pinch, 7);
        for (int i = 0; i < model.bones().size(); i++) {
            if (!model.bones().get(i).name().equals("left_claw")) continue;
            Vec3 tip = pose[i].apply(new Vec3(0, -1.0 / 16, -3.0 / 16));
            float yaw = RigSampler.entityHeading(model, 0, 0)[0];
            Vec3 contact = Quat.entity(yaw, 0).rotate(tip);
            return bearing(contact.x(), contact.z());
        }
        return 0;
    }

    static double bearing(double dx, double dz) {
        return Math.toDegrees(Math.atan2(-dx, dz));
    }

    static double aim(double goal, double offset) {
        return Math.IEEEremainder(goal - offset, 360);
    }

    static int memoryLeft(int remaining, int memory, boolean visible) {
        return visible ? memory : Math.max(0, remaining - PERIOD);
    }

    static boolean withinLeash(double distanceSquared) {
        return distanceSquared <= CHASE_RADIUS * CHASE_RADIUS;
    }

    void provoke(Player player, Settings settings) {
        if (!settings.behavior().targets(true)) return;
        if (attacker == null) cooldown = Math.max(cooldown, 8);
        detourTicks = 0;
        attacker = player.getUniqueId();
        anger = settings.memory();
    }

    private boolean eligible(Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.getWorld().equals(hit.getWorld())
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)
                && withinLeash(Objects.requireNonNull(p.getLocation()).distanceSquared(center));
    }

    private @Nullable Player target(Settings settings, Location at) {
        UUID id = attacker;
        if (id != null) {
            Player p = Bukkit.getPlayer(id);
            if (settings.behavior().targets(true) && p != null && eligible(p)) {
                anger = memoryLeft(anger, settings.memory(), p.hasLineOfSight(hit));
                if (anger > 0) return p;
            }
            attacker = null;
            rest();
        }
        if (!settings.behavior().targets(false)) return null;
        Player closest = null;
        double nearest = 64;
        for (Player p : hit.getWorld().getNearbyPlayers(at, 8)) {
            double d = Objects.requireNonNull(p.getLocation()).distanceSquared(at);
            if (d < nearest && eligible(p) && p.hasLineOfSight(hit)) {
                closest = p;
                nearest = d;
            }
        }
        if (closest != null) provoke(closest, settings);
        return closest;
    }

    void update(Settings settings) {
        cooldown = Math.max(0, cooldown - PERIOD);
        Location at = hit.getLocation();
        Player p = target(settings, at);
        if ("pinch".equals(rig.animation())) {
            // The original claw closes at 0.35 s in the 0.75 s clip.
            UUID victim = pinching;
            if (victim != null && p != null && victim.equals(p.getUniqueId())) {
                double angle = targetAngle(at, Objects.requireNonNull(p.getLocation()));
                double desired = aim(angle, clawOffset);
                face(desired, 45);
                if (pinchClosed(rig.frame(), rig.frameCount())) {
                    pinching = null;
                    if (inReach(p, at, hit) && Math.abs(delta(facing, desired)) <= 25)
                        p.damage(settings.damage(), hit);
                }
            }
            return;
        }
        pinching = null;
        if (p == null && "dance".equals(rig.animation())) return;
        if (p != null) {
            Location goal = Objects.requireNonNull(p.getLocation());
            double angle = targetAngle(at, goal);
            if (inReach(p, at, hit)) {
                detourTicks = 0;
                speed = 0;
                if (cooldown == 0) {
                    cooldown = settings.delay();
                    if (rig.playOnce("pinch", "idle")) {
                        pinching = p.getUniqueId();
                        face(aim(angle, clawOffset), 45);
                    } else p.damage(settings.damage(), hit);
                } else {
                    animate(false);
                    // The authored idle pose has +90 degrees of body yaw.
                    face(angle + 90, 30);
                }
                return;
            }
            pursue(at, angle, settings.chase());
            return;
        }
        if (at.distanceSquared(center) > HOME_RADIUS * HOME_RADIUS) {
            pursue(at, targetAngle(at, center), settings.walk());
            return;
        }
        if (pause > 0) {
            animate(false);
            pause -= PERIOD;
            return;
        }
        var random = ThreadLocalRandom.current();
        if (walking <= 0) {
            walking = random.nextInt(28, 76);
            heading = facing + side * random.nextDouble(25, 100);
            if (at.distanceSquared(center) > 121) {
                heading =
                        Math.toDegrees(
                                        Math.atan2(
                                                at.getX() - center.getX(),
                                                center.getZ() - at.getZ()))
                                + random.nextDouble(-35, 35);
            }
        }
        walking -= PERIOD;
        heading += random.nextDouble(-4, 4);
        boolean walkingFinished = walking <= 0;
        if (walkingFinished
                || !step(at, heading, settings.walk() * Math.min(1, walking / 6.0), HOME_RADIUS)) {
            rest();
            if (walkingFinished && --restsUntilDance <= 0) {
                restsUntilDance = random.nextInt(3, 7);
                var _ = rig.playOnce("dance", "idle");
            }
        }
    }

    private static double targetAngle(Location from, Location goal) {
        return bearing(goal.getX() - from.getX(), goal.getZ() - from.getZ());
    }

    private void pursue(Location at, double angle, double desired) {
        // Keep a short lateral detour instead of turning back into the same wall every tick.
        if (detourTicks > 0 && step(at, detourAngle, desired, CHASE_RADIUS)) {
            if (speed > 0) detourTicks -= PERIOD;
            return;
        }
        detourTicks = 0;
        if (step(at, angle, desired, CHASE_RADIUS)) return;
        for (int turn = 45; turn <= 135; turn += 45) {
            for (int direction = 1; direction >= -1; direction -= 2) {
                detourAngle = angle + side * direction * turn;
                if (step(at, detourAngle, desired, CHASE_RADIUS)) {
                    detourTicks = 8;
                    return;
                }
            }
        }
        speed = 0;
        animate(false);
    }

    private static boolean inReach(Player player, Location at, Interaction hitbox) {
        return at.distanceSquared(Objects.requireNonNull(player.getLocation())) <= 1.45 * 1.45
                && player.hasLineOfSight(hitbox);
    }

    static boolean pinchClosed(int frame, int frames) {
        return frame * 15 >= 7 * (frames - 1);
    }

    static double delta(double from, double to) {
        return Math.IEEEremainder(to - from, 360);
    }

    private void face(double goal, double turn) {
        facing =
                (float)
                        Math.IEEEremainder(
                                facing + Math.clamp(delta(facing, goal), -turn, turn), 360);
        rig.setHeading(facing, 0);
    }

    private void rest() {
        detourTicks = 0;
        pause = ThreadLocalRandom.current().nextInt(20, 66);
        side = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
        walking = 0;
        speed = 0;
        animate(false);
    }

    private void animate(boolean moving) {
        String animation = moving ? "walk" : "idle";
        if (!animation.equals(rig.animation()) && !rig.play(animation, 3) && moving) {
            var _ = rig.play("swim", 3);
        }
    }

    private boolean step(Location at, double angle, double desired, int radius) {
        double next = speed + Math.clamp(desired - speed, -.65, .65);
        double distance = next * PERIOD / 20;
        double radians = Math.toRadians(angle);
        Location to =
                at.clone().add(-Math.sin(radians) * distance, 0, Math.cos(radians) * distance);
        World world = hit.getWorld();
        if (!ground(world, to)
                || !world.getWorldBorder().isInside(to)
                || center.distanceSquared(to) > radius * radius) return false;
        // The original walk already rotates body_root by 90 degrees for a sideways gait.
        // Align its travel axis directly with the chosen path, including detours.
        face(angle, 24);
        if (Math.abs(delta(facing, angle)) > 14) {
            speed = 0;
            animate(false);
            return true;
        }
        if (!hit.teleport(to)) return false;
        speed = next;
        rig.moveTo(to, PERIOD);
        label.moveTo(to);
        animate(true);
        return true;
    }

    /** Require support under the body and clearance at each edge without loading chunks. */
    private static boolean ground(World w, Location to) {
        int x = to.getBlockX(), z = to.getBlockZ(), y = to.getBlockY();
        if (!w.isChunkLoaded(x >> 4, z >> 4)
                || y <= w.getMinHeight() + 1
                || y + 2 >= w.getMaxHeight()) return false;
        int minX = (int) Math.floor(to.getX() - .36), maxX = (int) Math.floor(to.getX() + .36);
        int minZ = (int) Math.floor(to.getZ() - .36), maxZ = (int) Math.floor(to.getZ() + .36);
        double floor = to.getY() - 1;
        for (int i = minX; i <= maxX; i++) {
            for (int j = minZ; j <= maxZ; j++) {
                if (!w.isChunkLoaded(i >> 4, j >> 4)) return false;
                double top = surface(w, i, y, j);
                if (i == x && j == z && top < to.getY() - 1.001) return false;
                floor = Math.max(floor, top);
            }
        }
        if (floor > to.getY() + 1.001) return false;
        for (int i = minX; i <= maxX; i++) {
            for (int j = minZ; j <= maxZ; j++) {
                for (int k = (int) Math.floor(floor); k <= Math.floor(floor + .65); k++) {
                    var block = w.getBlockAt(i, k, j);
                    if (block.isLiquid()
                            || (!block.isPassable()
                                    && block.getBoundingBox().getMaxY() > floor + .001))
                        return false;
                }
            }
        }
        to.setY(floor);
        return true;
    }

    // Slabs, stairs and paths can support the crab without occluding a whole block.
    private static double surface(World world, int x, int y, int z) {
        for (int k = y; k >= y - 2; k--) {
            var block = world.getBlockAt(x, k, z);
            if (!block.isPassable()) return block.getBoundingBox().getMaxY();
        }
        return Double.NEGATIVE_INFINITY;
    }
}
