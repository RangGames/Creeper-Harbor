package wiki.creeper.harbor.fishing.rpg;

import java.util.LinkedHashMap;
import java.util.Map;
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
    static final double REACH_SQUARED = 1.45 * 1.45;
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
            Behavior behavior,
            double walk,
            double chase,
            double damage,
            int delay,
            int memory,
            CrabGuard.Rules rules) {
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
                    20 * Math.clamp(b.integer("rpg.crab_chase_seconds", 10), 1, 120),
                    CrabGuard.Rules.read(b));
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
        home = hit.getLocation();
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

    private final class Threat {
        final CrabGuard guard = new CrabGuard();
        private @Nullable Location waypoint;
        private boolean route;
        private int refresh;

        void check(Location at, Location goal, boolean melee, boolean force) {
            refresh -= PERIOD;
            if (melee) {
                waypoint = null;
                refresh = 0;
                route = true;
            } else if (force
                    || refresh <= 0
                    || (waypoint != null && at.distanceSquared(waypoint) < .25)) {
                Location next = CrabRoute.next(hit.getWorld(), center, at, goal, false);
                route = next != null;
                waypoint = Objects.equals(next, goal) ? null : next;
                refresh = 10;
            }
        }
    }

    private final Map<UUID, Threat> threats = new LinkedHashMap<>();
    private final Location home;
    private int returning;
    private CrabGuard.State state = CrabGuard.State.NORMAL;

    CrabGuard.State state() {
        return state;
    }

    int incoming(Player p, Settings settings, int hp, int damage) {
        if (returning > 0) return 0;
        if (!settings.behavior().targets(true)) return damage;
        if (!eligible(p)) return 0;
        Location at = hit.getLocation();
        boolean melee = inReach(p, at, hit);
        var threat = threats.computeIfAbsent(p.getUniqueId(), ignored -> new Threat());
        threat.check(at, Objects.requireNonNull(p.getLocation()), melee, true);
        if (!p.getUniqueId().equals(attacker) && attacker != null && !threat.route) return 0;
        if (state == CrabGuard.State.GUARDED && !threat.route) return 0;
        int accepted = threat.guard.damage(hp, damage, threat.route, melee, settings.rules());
        if (!threat.guard.guarded(settings.rules())) focus(p, settings);
        return accepted;
    }

    private void focus(Player player, Settings settings) {
        if (attacker == null) cooldown = Math.max(cooldown, 8);
        if (!player.getUniqueId().equals(attacker)) {
            detourTicks = 0;
            pinching = null;
            attacker = player.getUniqueId();
            state = CrabGuard.State.NORMAL;
        }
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
        if (attacker != null) {
            Player current = null;
            Player other = null;
            var it = threats.entrySet().iterator();
            while (it.hasNext()) {
                var entry = it.next();
                var t = entry.getValue();
                Player player = Bukkit.getPlayer(entry.getKey());
                boolean primary = entry.getKey().equals(attacker);
                if (!settings.behavior().targets(true)
                        || player == null
                        || !eligible(player)
                        || (!primary && t.guard.age() >= settings.memory())) {
                    it.remove();
                    continue;
                }
                boolean melee = inReach(player, at, hit);
                t.check(at, Objects.requireNonNull(player.getLocation()), melee, false);
                t.guard.advance(t.route, melee, settings.rules());
                if (primary) {
                    anger = memoryLeft(anger, settings.memory(), player.hasLineOfSight(hit));
                    if (anger > 0 && !t.guard.expired(settings.rules())) {
                        current = player;
                        state =
                                t.guard.guarded(settings.rules())
                                        ? CrabGuard.State.GUARDED
                                        : CrabGuard.State.NORMAL;
                    }
                } else if (t.route && !t.guard.blocked()) other = player;
            }
            if (other != null && (current == null || threat(current).guard.blocked())) {
                focus(other, settings);
                return other;
            }
            if (current != null) return current;
            threats.clear();
            attacker = null;
            pinching = null;
            state = CrabGuard.State.RETURNING;
            returning = 1;
            rest();
            return null;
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
        if (closest != null) {
            threats.put(closest.getUniqueId(), new Threat());
            focus(closest, settings);
        }
        return closest;
    }

    private Threat threat(Player p) {
        return Objects.requireNonNull(threats.get(p.getUniqueId()));
    }

    private void returnHome(Location at, Settings settings) {
        returning += PERIOD;
        if (at.distanceSquared(home) <= .64) {
            if (returning >= 20) {
                returning = 0;
                state = CrabGuard.State.NORMAL;
                rest();
            } else animate(false);
            return;
        }
        if (returning > 200) {
            // Let the area replace a stranded crab if its spawn terrain changed.
            rig.remove();
            return;
        }
        if (returning % 10 == 3 || (returnStep != null && at.distanceSquared(returnStep) < .25)) {
            returnStep = CrabRoute.next(hit.getWorld(), center, at, home, true);
        }
        pursue(at, targetAngle(at, returnStep == null ? home : returnStep), settings.chase());
    }

    private @Nullable Location returnStep;

    void update(Settings settings) {
        cooldown = Math.max(0, cooldown - PERIOD);
        Location at = hit.getLocation();
        if (returning > 0) {
            returnHome(at, settings);
            return;
        }
        Player p = target(settings, at);
        if (returning > 0) return;
        if ("pinch".equals(rig.animation())) {
            // The original claw closes at 0.35 s in the 0.75 s clip.
            UUID victim = pinching;
            if (victim != null && p != null && victim.equals(p.getUniqueId())) {
                double angle = targetAngle(at, Objects.requireNonNull(p.getLocation()));
                double desired = aim(angle, clawOffset);
                face(desired, 45);
                if (pinchClosed(rig.frame(), rig.frameCount())) {
                    pinching = null;
                    boolean connected =
                            inReach(p, at, hit) && Math.abs(delta(facing, desired)) <= 25;
                    threat(p).guard.strike(connected);
                    if (connected) p.damage(settings.damage(), hit);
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
                    } else {
                        threat(p).guard.strike(true);
                        p.damage(settings.damage(), hit);
                    }
                } else {
                    animate(false);
                    // The authored idle pose has +90 degrees of body yaw.
                    face(angle + 90, 30);
                }
                return;
            }
            var t = threat(p);
            Location next = t.waypoint;
            double chase =
                    t.guard.boost(settings.rules())
                            ? Math.max(settings.chase(), settings.rules().burst())
                            : settings.chase();
            pursue(at, next == null ? angle : targetAngle(at, next), chase);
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
        return at.distanceSquared(Objects.requireNonNull(player.getLocation())) <= REACH_SQUARED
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
    static boolean ground(World w, Location to) {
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
