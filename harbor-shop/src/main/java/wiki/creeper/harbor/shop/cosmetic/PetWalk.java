package wiki.creeper.harbor.shop.cosmetic;

import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.shop.content.ShopSettings;
import wiki.creeper.harbor.shop.util.Locs;

/**
 * Ground following for walking pets (shop.yml {@code pet.rigs} movement {@code walk}, proposed). A
 * walking pet stands on the ground (its rig origin is its feet), climbs and drops single steps,
 * floats on water and does not pass through walls: blocked, it tries a short detour to either side
 * and otherwise waits ({@link PetManager} teleports it next to the owner when it makes no
 * progress).
 */
final class PetWalk {

    /** Longest move checked at once, so a fast catch-up cannot skip over a thin wall. */
    private static final double SUB_STEP = 0.35;

    /** The point this far ahead of the body must be free too, keeping the head out of walls. */
    private static final double LOOK_AHEAD = 0.3;

    /** Detour angles tried, in degrees off the direct line, when the direct line is blocked. */
    private static final double[] DETOURS = {45, 90};

    private PetWalk() {}

    /** Where the pet stands: feet height and whether that is a water surface. */
    record Ground(double y, boolean water) {}

    /** One walking move: the new position, its ground, the walked direction and detour side. */
    record Step(double x, double z, Ground ground, float yaw, int side) {}

    /**
     * Ground under x/z reachable from feetY by walking: at most {@code up} higher, at most {@code
     * down} lower, a free block at the feet. Water counts as ground (its surface). Null for a wall,
     * a deep drop or a spot under water.
     */
    static @Nullable Ground standAt(
            World world, double x, double z, double feetY, double up, double down) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int y = (int) Math.floor(feetY + 0.5);
        Block start = world.getBlockAt(bx, y, bz);
        if (PetTerrain.water(start)) {
            for (int i = 1; i <= 2; i++) {
                Block b = world.getBlockAt(bx, y + i, bz);
                if (!PetTerrain.water(b)) {
                    double surface = y + i - 1 + 0.9;
                    return b.isPassable() && surface - feetY <= up
                            ? new Ground(surface, true)
                            : null;
                }
            }
            return null;
        }
        if (!start.isPassable()) {
            Block above = world.getBlockAt(bx, y + 1, bz);
            double top = PetTerrain.top(start);
            return above.isPassable() && !PetTerrain.water(above) && top - feetY <= up
                    ? new Ground(top, false)
                    : null;
        }
        int depth = (int) Math.ceil(down) + 1;
        for (int i = 1; i <= depth; i++) {
            Block b = world.getBlockAt(bx, y - i, bz);
            if (PetTerrain.water(b)) {
                double surface = y - i + 0.9;
                return feetY - surface <= down ? new Ground(surface, true) : null;
            }
            if (!b.isPassable()) {
                double top = PetTerrain.top(b);
                return feetY - top <= down ? new Ground(top, false) : null;
            }
        }
        return null;
    }

    /**
     * Walks up to {@code distance} from x/z along (ux, uz) (a unit vector). When the direct line is
     * blocked right away, tries 45° and then 90° off it, the last detour side first (so the pet
     * keeps sliding along the same wall). Null when every direction is blocked.
     */
    static @Nullable Step advance(
            World world,
            double x,
            double z,
            double feetY,
            double ux,
            double uz,
            double distance,
            int side,
            ShopSettings.Pet cfg) {
        Step direct = line(world, x, z, feetY, ux, uz, distance, side, cfg);
        if (direct != null) {
            return direct;
        }
        for (double angle : DETOURS) {
            for (int sign : new int[] {side, -side}) {
                double rad = Math.toRadians(angle * sign);
                double cos = Math.cos(rad);
                double sin = Math.sin(rad);
                Step detour =
                        line(
                                world,
                                x,
                                z,
                                feetY,
                                ux * cos - uz * sin,
                                ux * sin + uz * cos,
                                distance * 0.7,
                                sign,
                                cfg);
                if (detour != null) {
                    return detour;
                }
            }
        }
        return null;
    }

    private static @Nullable Step line(
            World world,
            double x,
            double z,
            double feetY,
            double vx,
            double vz,
            double distance,
            int side,
            ShopSettings.Pet cfg) {
        double cx = x;
        double cz = z;
        double cy = feetY;
        Ground ground = null;
        double done = 0;
        while (done < distance - 1e-6) {
            double d = Math.min(SUB_STEP, distance - done);
            double nx = cx + vx * d;
            double nz = cz + vz * d;
            Ground here = standAt(world, nx, nz, cy, cfg.stepUp(), cfg.stepDown());
            if (here == null
                    || standAt(
                                    world,
                                    nx + vx * LOOK_AHEAD,
                                    nz + vz * LOOK_AHEAD,
                                    here.y(),
                                    cfg.stepUp(),
                                    cfg.stepDown())
                            == null) {
                break;
            }
            cx = nx;
            cz = nz;
            cy = here.y();
            ground = here;
            done += d;
        }
        return ground == null ? null : new Step(cx, cz, ground, PetTerrain.yawOf(vx, vz), side);
    }

    /**
     * One follow update of a walking pet: walks toward the owner on the ground, around walls when
     * it can, and jumps next to the owner after {@code stuck_ticks} without getting closer. Returns
     * where to put the pet; updates its moving / detour / progress state.
     */
    static Step follow(
            Player player,
            PetState.Pet pet,
            ShopSettings.Pet cfg,
            double dx,
            double dz,
            double dist,
            long tick) {
        Location p = pet.pos;
        float yaw = pet.rig.yaw();
        double x = p.getX();
        double z = p.getZ();
        Ground ground = null;
        double gap = dist - cfg.followDistance();
        pet.moving = !pet.staying && (pet.moving ? gap > 0.15 : gap > 1.0);
        if (!pet.moving) {
            pet.bestDistance = Double.MAX_VALUE;
            pet.progressTick = tick;
            float toOwner = PetTerrain.yawOf(dx, dz);
            if (!pet.staying && dist > 0.3 && Math.abs(PetTerrain.wrap(toOwner - yaw)) > 25) {
                yaw = PetTerrain.turn(yaw, toOwner, 20); // idle: slowly looks at the owner
            }
        } else {
            if (dist < pet.bestDistance - 0.5) {
                pet.bestDistance = dist;
                pet.progressTick = tick;
            } else if (tick - pet.progressTick > cfg.stuckTicks()) {
                pet.moving = false;
                return catchUp(player, PetTerrain.besideOwner(player, cfg), cfg);
            }
            double speed = cfg.motion(pet.rig.rig()).moveSpeed();
            double perTick = speed * Math.min(4.0, 1.0 + Math.max(0, gap - 2) * 0.35);
            double step = Math.min(gap, perTick * cfg.updateTicks());
            Step s =
                    advance(
                            p.getWorld(),
                            x,
                            z,
                            pet.feetY,
                            dx / dist,
                            dz / dist,
                            step,
                            pet.detourSide,
                            cfg);
            if (s == null) {
                pet.moving = false; // blocked: waits (idle) until a way opens or it gives up
            } else {
                x = s.x();
                z = s.z();
                ground = s.ground();
                pet.detourSide = s.side();
                yaw = PetTerrain.turn(yaw, s.yaw(), 60);
            }
        }
        if (ground == null) {
            ground = standAt(p.getWorld(), x, z, pet.feetY, cfg.stepUp(), 8);
        }
        if (ground == null) {
            ground = new Ground(pet.feetY, pet.mode == PetState.Mode.WATER);
        }
        return new Step(x, z, ground, yaw, pet.detourSide);
    }

    /**
     * A spot near the owner to jump to: {@code preferred} (beside or behind them) if the pet can
     * stand there, else the owner's own spot, else the surface below the owner (flying or diving
     * owner).
     */
    static Step catchUp(Player owner, Location preferred, ShopSettings.Pet cfg) {
        Location o = Locs.of(owner);
        World world = o.getWorld();
        double down = Math.max(cfg.stepDown(), 8);
        Ground g = standAt(world, preferred.getX(), preferred.getZ(), o.getY(), cfg.stepUp(), down);
        if (g != null) {
            return new Step(preferred.getX(), preferred.getZ(), g, preferred.getYaw(), 1);
        }
        g = standAt(world, o.getX(), o.getZ(), o.getY(), cfg.stepUp(), down);
        if (g == null) {
            double[] s = PetTerrain.surface(world, o.getX(), o.getZ(), o.getY());
            g = new Ground(s[0], s[1] > 0);
        }
        return new Step(o.getX(), o.getZ(), g, preferred.getYaw(), 1);
    }
}
