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
import org.bukkit.entity.TextDisplay;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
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

    private final Location center;
    private final RigInstance rig;
    private final Interaction hit;
    private final TextDisplay label;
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

    CrabMotion(Location center, RigInstance rig, Interaction hit, TextDisplay label) {
        this.center = center;
        this.rig = rig;
        this.hit = hit;
        this.label = label;
        facing = rig.yaw();
        rest();
    }

    void provoke(Player player, Settings settings) {
        if (!settings.behavior().targets(true)) return;
        if (attacker == null) cooldown = Math.max(cooldown, 8);
        attacker = player.getUniqueId();
        anger = settings.memory();
    }

    private boolean eligible(Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.getWorld().equals(hit.getWorld())
                && (p.getGameMode() == GameMode.SURVIVAL || p.getGameMode() == GameMode.ADVENTURE)
                && Objects.requireNonNull(p.getLocation()).distanceSquared(center) <= 225;
    }

    private @Nullable Player target(Settings settings, Location at) {
        UUID id = attacker;
        if (id != null) {
            Player p = Bukkit.getPlayer(id);
            if (settings.behavior().targets(true) && anger > 0 && p != null && eligible(p))
                return p;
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
        anger = Math.max(0, anger - PERIOD);
        Location at = hit.getLocation();
        Player p = target(settings, at);
        if ("pinch".equals(rig.animation())) {
            // The original claw closes at 0.35 s in the 0.75 s clip.
            UUID victim = pinching;
            if (victim != null && pinchClosed(rig.frame(), rig.frameCount())) {
                pinching = null;
                if (p != null && victim.equals(p.getUniqueId()) && inReach(p, at, hit)) {
                    p.damage(settings.damage(), hit);
                }
            }
            return;
        }
        pinching = null;
        if (p == null && "dance".equals(rig.animation())) return;
        if (p != null) {
            Location goal = Objects.requireNonNull(p.getLocation());
            double angle =
                    Math.toDegrees(Math.atan2(at.getX() - goal.getX(), goal.getZ() - at.getZ()));
            if (inReach(p, at, hit)) {
                face(angle);
                animate(false, false);
                speed = 0;
                if (cooldown == 0 && Math.abs(delta(facing, angle)) < 35) {
                    cooldown = settings.delay();
                    if (rig.playOnce("pinch", "idle")) pinching = p.getUniqueId();
                    else p.damage(settings.damage(), hit);
                }
                return;
            }
            if (!step(at, angle, settings.chase(), true)) {
                if (!step(at, angle + side * 60, settings.chase(), true)
                        && !step(at, angle - side * 60, settings.chase(), true))
                    animate(false, false);
            }
            return;
        }
        if (pause > 0) {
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
                || !step(at, heading, settings.walk() * Math.min(1, walking / 6.0), false)) {
            rest();
            if (walkingFinished && --restsUntilDance <= 0) {
                restsUntilDance = random.nextInt(3, 7);
                var _ = rig.playOnce("dance", "idle");
            }
        }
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

    private void face(double goal) {
        facing = (float) Math.IEEEremainder(facing + Math.clamp(delta(facing, goal), -14, 14), 360);
        rig.setHeading(facing, 0);
    }

    private void rest() {
        pause = ThreadLocalRandom.current().nextInt(20, 66);
        side = ThreadLocalRandom.current().nextBoolean() ? 1 : -1;
        walking = 0;
        speed = 0;
        animate(false, false);
    }

    private void animate(boolean moving, boolean chasing) {
        String animation = moving ? "walk" : "idle";
        if (!animation.equals(rig.animation()) && !rig.play(animation, 3) && moving) {
            var _ = rig.play("swim", 3);
        }
        double rate = moving && chasing ? 1.4 : 1;
        if (rig.speed() != rate) rig.setSpeed(rate);
    }

    private boolean step(Location at, double angle, double desired, boolean chasing) {
        double next = speed + Math.clamp(desired - speed, -.65, .65);
        double distance = next * PERIOD / 20;
        double radians = Math.toRadians(angle);
        Location to =
                at.clone().add(-Math.sin(radians) * distance, 0, Math.cos(radians) * distance);
        World world = hit.getWorld();
        if (!ground(world, to)
                || !world.getWorldBorder().isInside(to)
                || center.distanceSquared(to) > 225) return false;
        // The original walk already rotates body_root by 90 degrees for a sideways gait.
        // Align its travel axis directly with the chosen path, including detours.
        face(angle);
        if (Math.abs(delta(facing, angle)) > 14) {
            speed = 0;
            animate(false, false);
            return true;
        }
        if (!hit.teleport(to)) return false;
        speed = next;
        rig.moveTo(to, PERIOD);
        var _ = label.teleport(to.clone().add(0, .75, 0));
        animate(true, chasing);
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
        int floor = y - 1;
        for (int i = minX; i <= maxX; i++) {
            for (int j = minZ; j <= maxZ; j++) {
                if (!w.isChunkLoaded(i >> 4, j >> 4)) return false;
                if (w.getBlockAt(i, y, j).getType().isOccluding()) floor = y + 1;
                else if (w.getBlockAt(i, y - 1, j).getType().isOccluding())
                    floor = Math.max(y, floor);
                else if (i == x && j == z && !w.getBlockAt(i, y - 2, j).getType().isOccluding())
                    return false;
            }
        }
        for (int i = minX; i <= maxX; i++) {
            for (int j = minZ; j <= maxZ; j++) {
                var feet = w.getBlockAt(i, floor, j);
                var head = w.getBlockAt(i, floor + 1, j);
                if (!feet.isPassable() || feet.isLiquid() || !head.isPassable() || head.isLiquid())
                    return false;
            }
        }
        to.setY(floor);
        return true;
    }
}
