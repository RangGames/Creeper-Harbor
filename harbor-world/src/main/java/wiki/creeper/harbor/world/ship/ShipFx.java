package wiki.creeper.harbor.world.ship;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.ShipDef;
import wiki.creeper.harbor.world.content.WorldBalance;

/**
 * Sailing presentation (proposed). Every tick per launched ship, after the navigator:
 *
 * <ul>
 *   <li>Decoration motion: the rig turns with the boat (it rides the boat, so only its heading is
 *       sent), lifts its bow with speed, rolls in storms (storm animation), and is shifted back
 *       onto the hull when the boat's seat layout moves the decoration seat (a boat seats its
 *       passengers 0.2 ahead / 0.6 behind the centre once it carries two)
 *   <li>Wake: chained {@code K_WAKE} rows on the shared shader page of nearby viewers (water
 *       option), only while their effect table has room; viewers without the shader get a light
 *       particle wake. The bow throws water droplets (SPLASH particles) for everyone instead of a
 *       bow wave on the water
 *   <li>Sailing gauge: the driver's shader HUD (speed in knots, compass, hull), cleared when they
 *       stop driving
 * </ul>
 *
 * Speed comes from position deltas: the driver's client moves the boat, so the server side velocity
 * of a driven boat is not reliable. Main thread only.
 */
final class ShipFx {

    /** Blocks per tick → knots (20 ticks/s, 1 m/s = 1.943844 kn). */
    static final double KNOTS = 20 * 1.943844;

    /** A sharper turn than this (radians) starts a new wake piece early (proposed value). */
    private static final double TURN = Math.toRadians(12);

    /**
     * A turn starts a new piece no sooner than this many ticks (more pieces than the 16-row effect
     * table holds would be skipped and leave gaps, proposed value).
     */
    private static final int TURN_MIN_AGE = 4;

    /** Ticks without a wake after a bump (proposed value). */
    private static final int WAKE_HOLD = 12;

    /**
     * A wake piece keeps growing this many emit periods so a late next piece leaves no gap behind
     * the stern (mirrors WAKE_OVERRUN in the pack's fx_wake.glsl).
     */
    private static final double WAKE_OVERRUN = 1.5;

    /** Bow spray: droplets per side per tick at full speed, and the speed for full spray. */
    private static final int SPRAY_MAX = 4;

    private static final double SPRAY_FULL_SPEED = 0.4;

    /** The course must be within this of the bow direction (cos) to leave a wake. */
    private static final double AHEAD = Math.cos(Math.toRadians(30));

    /** Speed smoothing per tick (0..1, larger follows faster). */
    private static final double SMOOTH = 0.35;

    private static final int[] SHIP_SLOTS = {
        FxShared.H_SHIP_SPEED,
        FxShared.H_SHIP_HEADING,
        FxShared.H_SHIP_HULL,
        FxShared.H_SHIP_STATE,
        FxShared.H_SHIP_HIT
    };

    private final WorldKit kit;
    private final ShipFleet fleet;
    private final RowboatLights lights = new RowboatLights();

    /** Drivers whose sailing gauge is on → their ship. */
    private final Map<UUID, Long> gauges = new HashMap<>();

    private final Set<UUID> drivingNow = new HashSet<>();

    ShipFx(WorldKit kit, ShipFleet fleet) {
        this.kit = kit;
        this.fleet = fleet;
    }

    private FxService fx() {
        return kit.api().fx();
    }

    // ------------------------------------------------------------------ per tick

    /**
     * One ship, one tick.
     *
     * @param driver the crew member at the helm, or null
     * @param forward whether the driver holds forward
     * @param speedMult the ship's speed multiplier now (gauge full scale)
     * @param storm whether the ship is in storm waters
     */
    void tick(Afloat a, @Nullable Player driver, boolean forward, double speedMult, boolean storm) {
        Location at = WorldKit.loc(a.boat);
        Optional<ShipDef> def = fleet.def(a.row.type());
        WorldBalance.ShipFx cfg = kit.balance().shipFx();
        double top = Math.max(cfg.topSpeed() * speedMult, 0.05);
        decor(a, at, cfg, top, storm);
        if (a.deck != null) a.deck.tick(a, at);
        lights.collect(a, at);
        wake(a, at, cfg, def.orElse(null), storm);
        if (driver != null) {
            gauge(a, driver, forward, top, storm);
        }
    }

    /** After all ships ticked: turns off the gauge of players who stopped driving. */
    void endTick() {
        lights.endTick();
        Iterator<Map.Entry<UUID, Long>> it = gauges.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<UUID, Long> e = it.next();
            if (drivingNow.contains(e.getKey()) && fleet.isAfloat(e.getValue())) {
                continue;
            }
            it.remove();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null) {
                clearGauge(p);
            }
        }
        drivingNow.clear();
    }

    /** Plugin shutdown: turns every gauge off. */
    void clearAll() {
        lights.clear();
        for (UUID uuid : gauges.keySet()) {
            Player p = Bukkit.getPlayer(uuid);
            if (p != null) {
                clearGauge(p);
            }
        }
        gauges.clear();
    }

    static void motion(Afloat a, Location at) {
        double x = at.getX();
        double z = at.getZ();
        if (Double.isNaN(a.lastX)) {
            a.lastX = x;
            a.lastZ = z;
            return;
        }
        double dx = x - a.lastX;
        double dz = z - a.lastZ;
        a.lastX = x;
        a.lastZ = z;
        if (dx * dx + dz * dz > 9) {
            // Teleported: start over
            a.cruise.reset();
            a.vx = 0;
            a.vz = 0;
            a.lastStep = 0;
            a.wakeAge = -1;
            return;
        }
        double before = speed(a);
        double step = Math.hypot(dx, dz);
        double scale = sampleScale(step, a.lastStep, before);
        if (scale > 0) {
            a.vx += (dx * scale - a.vx) * SMOOTH;
            a.vz += (dz * scale - a.vz) * SMOOTH;
        }
        // A bump (block, entity, another boat): the boat stops or bounces. Hold the wake for a
        // moment so no piece starts backward or sideways off the bounce. The driver's client moves
        // the boat, so a tick often gets no update and the next one two: one still tick is not a
        // bump, two in a row are
        if (before > 0.08 && step + a.lastStep < before * 0.8) {
            a.wakeHold = WAKE_HOLD;
            a.wakeAge = -1;
        }
        a.lastStep = step;
    }

    // Hold one absent sample, then average a batched pair over both ticks.
    static double sampleScale(double step, double previous, double speed) {
        if (step == 0 && previous > 0) return 0;
        if (previous == 0 && speed > 0.08 && step > speed * 1.5) return 0.5;
        return 1;
    }

    static double speed(Afloat a) {
        return Math.hypot(a.vx, a.vz);
    }

    // ------------------------------------------------------------------ decoration

    private void decor(Afloat a, Location at, WorldBalance.ShipFx cfg, double top, boolean storm) {
        RigInstance rig = a.rig;
        if (rig == null || !rig.isValid()) {
            return;
        }
        double ratio = Math.clamp(speed(a) / top, 0.0, 1.0);
        double bob = Math.sin(a.ticks * (storm ? 0.32 : 0.09)) * (storm ? 2.5 : 0.6);
        // Turn through the part transforms (interpolated by the client), aimed a little ahead by
        // the turn rate so the model keeps up with the boat the driver's client already turned
        float yaw = at.getYaw();
        if (Double.isNaN(a.lastYaw)) {
            a.lastYaw = yaw;
        }
        double dYaw = Math.IEEEremainder(yaw - a.lastYaw, 360);
        a.lastYaw = yaw;
        a.yawRate += (dYaw - a.yawRate) * 0.5;
        float lead = (float) (a.yawRate * cfg.turnLead());
        rig.turnTo(yaw + lead, (float) (-cfg.pitch() * ratio + bob), cfg.turnTicks());
        // Put the hull back on the boat centre (the decoration seat moves with the seat layout)
        // and its waterline on the water (the seat height depends on the boat, not the model)
        double along = seatOffset(a, rig.root());
        Double surface = surface(at);
        if (surface != null) {
            double want = surface - WorldKit.loc(rig.root()).getY() - cfg.waterline();
            want = Math.clamp(want, -1.0, 1.5);
            a.lift = Double.isNaN(a.lift) ? want : a.lift + (want - a.lift) * 0.25;
        }
        double lift = Double.isNaN(a.lift) ? 0 : a.lift;
        if (along != a.appliedOffset || Math.abs(lift - a.appliedLift) > 0.01) {
            a.appliedOffset = along;
            a.appliedLift = lift;
            // Rig space faces -Z: moving the model by -along toward the bow is +along on z
            rig.setOffset(0, lift, along);
        }
        String anim = rig.animation();
        if ("ocean_explorer".equals(a.row.type().name())) {
            double radians = Math.toRadians(yaw);
            double travel = a.vz * Math.cos(radians) - a.vx * Math.sin(radians);
            String target = paddleMode(travel, storm);
            if (!target.equals(anim)) {
                var _ = rig.play(target, 2);
            }
            double rate = paddleRate(travel, storm);
            if (Math.abs(rig.speed() - rate) > 0.04) rig.setSpeed(rate);
        } else if (storm && !"storm".equals(anim)) {
            var _ = rig.play("storm");
        } else if (!storm && "storm".equals(anim)) {
            var _ = rig.play("sail");
        }
    }

    /**
     * Where the boat seats an entity along its length (vanilla boat passenger layout: alone at the
     * centre, 0.15 ahead in a chest boat; with two or more the first 0.2 ahead, the rest 0.6
     * behind).
     */
    static double seatOffset(Afloat a, Entity passenger) {
        List<Entity> passengers = a.boat.getPassengers();
        int i = passengers.indexOf(passenger);
        if (i < 0) {
            return 0;
        }
        if (passengers.size() > 1) {
            return i == 0 ? 0.2 : -0.6;
        }
        return a.boat instanceof ChestBoat ? 0.15 : 0.0;
    }

    static String paddleMode(double travel, boolean storm) {
        if (travel > 0.012) return storm ? "rough" : "cruise";
        if (travel < -0.012) return storm ? "backstorm" : "reverse";
        return storm ? "storm" : "sail";
    }

    static double paddleRate(double travel, boolean storm) {
        if (Math.abs(travel) <= 0.012) return 1.0;
        // One turn per paddle circumference, limited to avoid aliasing at high speed.
        return Math.clamp(Math.abs(travel) * 40 / (2 * Math.PI * 15 / 16), 0.45, 2.0)
                * (storm ? 0.5 : 1);
    }

    // ------------------------------------------------------------------ wake

    private void wake(
            Afloat a, Location at, WorldBalance.ShipFx cfg, @Nullable ShipDef def, boolean storm) {
        double speed = speed(a);
        if (a.wakeAge >= 0) {
            a.wakeAge++;
        }
        Double surface = surface(at);
        if (a.wakeHold > 0) {
            a.wakeHold--;
        }
        // Only sailing ahead leaves a wake: not drifting sideways or backing off after a bump.
        // Hysteresis on the speed so it does not flicker on and off near the threshold.
        double yaw = Math.toRadians(at.getYaw());
        double ahead = speed < 1e-6 ? 0 : (-Math.sin(yaw) * a.vx + Math.cos(yaw) * a.vz) / speed;
        double min = a.wakeAge >= 0 ? cfg.wakeMinSpeed() : cfg.wakeMinSpeed() * 1.5;
        if (speed < min || surface == null || a.wakeHold > 0 || ahead < AHEAD) {
            a.wakeAge = -1;
            return;
        }
        double course = Math.atan2(a.vx, a.vz);
        double turn = Math.abs(Math.IEEEremainder(course - a.wakeDir, Math.PI * 2));
        boolean due =
                a.wakeAge < 0
                        || a.wakeAge >= cfg.wakePeriod()
                        || (turn > TURN && a.wakeAge >= TURN_MIN_AGE);
        double length = def == null ? 2.2 : def.length();
        double beam = def == null ? 1.4 : def.beam();
        if (a.ticks % 3 == 0) {
            particleWake(a, at, surface, course, length, cfg.wakeView() * 0.6);
        }
        bowSpray(a, at, surface, course, length, beam, cfg.wakeView() * 0.6);
        if (!due) {
            return;
        }
        a.wakeAge = 0;
        a.wakeDir = course;
        double fx = Math.sin(course);
        double fz = Math.cos(course);
        Location stern =
                new Location(
                        at.getWorld(),
                        at.getX() - fx * length * 0.5,
                        surface,
                        at.getZ() - fz * length * 0.5);
        int color = storm ? 0xC9D3DC : cfg.wakeColor();
        FxService.Effect e =
                new FxService.Effect(
                        FxShared.K_WAKE,
                        cfg.wakePeriod(),
                        stern,
                        beam * 0.5,
                        speed * cfg.wakePeriod(),
                        course,
                        // The row lives until its newest water has faded (the shader fades the
                        // foam by the water's own age, so no piece disappears as a block)
                        cfg.wakeTicks() + (int) Math.ceil(cfg.wakePeriod() * WAKE_OVERRUN),
                        color);
        double r2 = cfg.wakeView() * cfg.wakeView();
        FxService service = fx();
        for (Player p : a.boat.getWorld().getPlayers()) {
            if (WorldKit.loc(p).distanceSquared(at) > r2) {
                continue;
            }
            FxService.View view = service.view(p, FxOption.WATER);
            if (view != null && view.effectRoom() >= cfg.wakeRoom()) {
                view.effect(e);
            }
        }
    }

    /** Light particle wake for viewers without the shader water option. */
    private void particleWake(
            Afloat a, Location at, double surface, double course, double length, double view) {
        double speed = speed(a);
        double fx = Math.sin(course);
        double fz = Math.cos(course);
        double sx = -fz;
        double sz = fx;
        World world = a.boat.getWorld();
        Location stern =
                new Location(
                        world,
                        at.getX() - fx * length * 0.55,
                        surface + 0.05,
                        at.getZ() - fz * length * 0.55);
        int foam = speed > 0.2 ? 3 : 2;
        FxService fxs = fx();
        double r2 = view * view;
        for (Player p : world.getPlayers()) {
            if (WorldKit.loc(p).distanceSquared(at) > r2 || fxs.enabled(p, FxOption.WATER)) {
                continue;
            }
            for (int side = -1; side <= 1; side += 2) {
                Location l = stern.clone().add(sx * side * 0.45, 0, sz * side * 0.45);
                p.spawnParticle(Particle.FISHING, l, foam, 0.15, 0.0, 0.15, 0.01);
            }
        }
    }

    /**
     * Bow spray for everyone (proposed): water droplets thrown up and out from both sides of the
     * bow, more and farther the faster the ship goes. Replaces the old bow wave drawn on the water.
     */
    private void bowSpray(
            Afloat a,
            Location at,
            double surface,
            double course,
            double length,
            double beam,
            double view) {
        double speed = speed(a);
        double k = Math.clamp(speed / SPRAY_FULL_SPEED, 0.0, 1.0);
        int count = (int) Math.round(k * SPRAY_MAX);
        if (count <= 0) {
            return;
        }
        double fx = Math.sin(course);
        double fz = Math.cos(course);
        double sx = -fz;
        double sz = fx;
        World world = a.boat.getWorld();
        double r2 = view * view;
        List<Player> viewers = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            if (WorldKit.loc(p).distanceSquared(at) <= r2) {
                viewers.add(p);
            }
        }
        if (viewers.isEmpty()) {
            return;
        }
        ThreadLocalRandom rnd = ThreadLocalRandom.current();
        double out = 0.08 + 0.32 * k;
        for (int side = -1; side <= 1; side += 2) {
            for (int i = 0; i < count; i++) {
                // Along the forward third of the hull, at the waterline beside it
                double along = length * (0.25 + 0.22 * rnd.nextDouble());
                double off = beam * 0.5 + 0.05;
                Location l =
                        new Location(
                                world,
                                at.getX() + fx * along + sx * side * off,
                                surface + 0.08,
                                at.getZ() + fz * along + sz * side * off);
                // Out to the side and a little forward with the ship (SPLASH: count 0 means the
                // offsets are the velocity; it gets a small upward kick of its own)
                double spread = out * (0.75 + 0.5 * rnd.nextDouble());
                double vx = sx * side * spread + fx * speed * 0.5;
                double vz = sz * side * spread + fz * speed * 0.5;
                for (Player p : viewers) {
                    p.spawnParticle(Particle.SPLASH, l, 0, vx, 0.0, vz, 1.0);
                }
            }
        }
    }

    /** Water surface height at the boat, or null when it is not on water. */
    private static @Nullable Double surface(Location at) {
        World world = at.getWorld();
        if (world == null) {
            return null;
        }
        for (int dy = 0; dy >= -1; dy--) {
            Block b = world.getBlockAt(at.getBlockX(), at.getBlockY() + dy, at.getBlockZ());
            if (b.getType() == Material.WATER) {
                // Rendered height of a still water surface (8/9 of the block)
                return b.getY() + 0.889;
            }
        }
        return null;
    }

    // ------------------------------------------------------------------ sailing gauge

    private void gauge(Afloat a, Player driver, boolean forward, double top, boolean storm) {
        UUID uuid = driver.getUniqueId();
        drivingNow.add(uuid);
        FxService.View view = fx().view(driver, FxOption.HUD);
        if (view == null) {
            if (gauges.remove(uuid) != null) {
                clearGauge(driver);
            }
            return;
        }
        gauges.put(uuid, a.row.shipId());
        double hull = hullRatio(a);
        int knots = (int) Math.round(speed(a) * KNOTS * 100);
        int topKnots = Math.clamp((int) Math.ceil(top * KNOTS), 1, 255);
        int state =
                (storm ? FxShared.SHIP_STORM : 0)
                        | (forward ? FxShared.SHIP_DRIVING : 0)
                        | (hull < 0.25 ? FxShared.SHIP_LOW : 0)
                        | (topKnots << FxShared.SHIP_MAX_SHIFT);
        Location at = WorldKit.loc(a.boat);
        set(view, FxShared.H_SHIP_SPEED, Math.clamp(knots, 0, 0xFFFF));
        set(view, FxShared.H_SHIP_HEADING, FxShared.angle(-Math.toRadians(at.getYaw())));
        set(view, FxShared.H_SHIP_HULL, FxShared.ratio(hull));
        set(view, FxShared.H_SHIP_STATE, state & 0xFFFF);
        if (a.lastDurability >= 0 && a.row.durability() < a.lastDurability) {
            view.stamp(FxShared.HUD_BASE + FxShared.H_SHIP_HIT);
        } else if (view.get(FxShared.HUD_BASE + FxShared.H_SHIP_HIT) == 0) {
            set(view, FxShared.H_SHIP_HIT, FxShared.NEVER);
        }
        a.lastDurability = a.row.durability();
        view.widgets(FxShared.W_SHIP, true);
    }

    private double hullRatio(Afloat a) {
        int max = Math.max(1, fleet.info(a.row).maxDurability());
        return Math.clamp(a.row.durability() / (double) max, 0.0, 1.0);
    }

    private static void set(FxService.View view, int offset, int value) {
        int slot = FxShared.HUD_BASE + offset;
        if (view.get(slot) != value) {
            view.set(slot, value);
        }
    }

    private void clearGauge(Player player) {
        FxService.View view = fx().view(player);
        if (view == null) {
            return;
        }
        view.widgets(FxShared.W_SHIP, false);
        for (int s : SHIP_SLOTS) {
            set(view, s, 0);
        }
    }
}
