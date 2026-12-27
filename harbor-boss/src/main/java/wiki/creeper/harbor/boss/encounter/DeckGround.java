package wiki.creeper.harbor.boss.encounter;

import java.util.UUID;
import java.util.function.Predicate;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef;

/**
 * Where players actually stand on the deck of one encounter, and whether a player has really gone
 * into the water. The arena's deck point comes from content coordinates that may not match the
 * built platform, so the standing spot is searched near it instead of trusting its Y (proposed).
 * Main thread only.
 */
final class DeckGround {

    /** Search range around the configured point (blocks up / down). */
    private static final int UP = 4;

    private static final int DOWN = 24;

    /** Below the deck by this much counts as fallen even without water (void, deep pit). */
    static final double DROP_LIMIT = 12;

    private final Encounter e;
    private @Nullable Location spawn;

    /** Whether a platform was found at the deck point (false: open water, nothing built yet). */
    private boolean platform;

    DeckGround(Encounter e) {
        this.e = e;
    }

    /** Deck spawn on the actual platform near the configured point (searched once per fight). */
    Location spawn() {
        Location s = spawn;
        if (s == null) {
            Location point = e.deck(e.def.arena().deck().spawn());
            if (e.catfish.enabled()) {
                point.add(.5, 0, .5);
                point.setYaw(180);
            }
            // Nothing built there: lay a temporary deck first (balance.yml boss.deck)
            e.mgr.decks().claim(e, point);
            Location found = standable(point);
            platform = found != null;
            if (found == null) {
                // Without a platform every player stands in water: the water rule would throw
                // them into the fall loop (blindness, teleport back into the same water) forever
                e.mgr.log()
                        .warn(
                                "보스 갑판 {} 슬롯 {}에 설 수 있는 바닥이 없습니다 ({}, {}, {}). 경기장에"
                                        + " 갑판을 지어 주세요. 그 전까지 물에 빠짐은 높이로만 판정합니다",
                                e.def.id(),
                                e.slot,
                                point.getBlockX(),
                                point.getBlockY(),
                                point.getBlockZ());
            }
            s = found == null ? point : found;
            spawn = s;
        }
        // A moving deck carries the spot with it (proposed)
        return e.ship.active() && !e.catfish.enabled() ? e.ship.carried(s) : s.clone();
    }

    /**
     * Fallen into the water: in water with nothing solid underfoot (swimming or sinking), or far
     * below the deck. Standing on a platform, even in shallow water, is not a fall. With no
     * platform at the deck point only the height rule applies.
     */
    boolean fallen(Player player) {
        double deckY = spawn().getY();
        Location at = BossItems.loc(player);
        if (e.catfish.enabled() && at.getY() < deckY - 1) return true;
        if (e.ship.active() && !e.catfish.enabled()) {
            // Moving deck: in the water anywhere off the deck, or well below it
            return !e.ship.standing(player) && (player.isInWater() || at.getY() < deckY - 2.5);
        }
        if (at.getY() < deckY - DROP_LIMIT) {
            return true;
        }
        if (!platform || !player.isInWater()) {
            return false;
        }
        Block below = at.clone().subtract(0, 0.2, 0).getBlock();
        return !below.isSolid();
    }

    /**
     * The nearest spot at the point's x/z with a solid block underneath and room for a player (feet
     * and head passable, not liquid). Null if none is found (e.g. open water: no platform built).
     */
    static @Nullable Location standable(Location point) {
        World world = point.getWorld();
        if (world == null) {
            return null;
        }
        int x = point.getBlockX();
        int z = point.getBlockZ();
        int y0 = point.getBlockY();
        for (int d = 0; d <= DOWN; d++) {
            if (fits(world, x, y0 - d, z)) {
                return at(point, y0 - d);
            }
            if (d > 0 && d <= UP && fits(world, x, y0 + d, z)) {
                return at(point, y0 + d);
            }
        }
        return null;
    }

    record Offset(int dx, int dz) {}

    // Prefer separated spots in the middle of the ship, then fill gaps on smaller platforms.
    private static final int[] ORDER = {0, -2, 2, -1, 1, -3, 3};

    static @Nullable Offset station(int index, Predicate<Offset> clear) {
        for (int gap : new int[] {2, 1}) {
            for (int dz : ORDER) {
                for (int dx : ORDER) {
                    if ((dx % 2 == 0 && dz % 2 == 0) != (gap == 2)) continue;
                    Offset candidate = new Offset(dx, dz);
                    if (clear.test(candidate) && index-- == 0) return candidate;
                }
            }
        }
        return null;
    }

    /** Keep the crew in roster order even if the leader disconnects during the opening shot. */
    Location landing(UUID player) {
        BossDef.ArenaMode mode = e.def.arena().mode();
        if (!e.catfish.enabled()
                && mode != BossDef.ArenaMode.INSTANCE
                && mode != BossDef.ArenaMode.DUNGEON) return landing();
        Location center = spawn();
        if (!platform) return landing();
        int rank = 0;
        for (UUID member : e.members.keySet()) {
            if (member.equals(player)) break;
            rank++;
        }
        // The raft tilts visually but the collision deck and stations remain level.
        boolean moving = e.ship.active() && !e.catfish.enabled();
        Location base = moving ? e.ship.level(center) : center;
        int x = (int) Math.floor(base.getX() + 1e-6);
        int y = (int) Math.floor(base.getY() + 1e-6);
        int z = (int) Math.floor(base.getZ() + 1e-6);
        Offset spot =
                station(
                        rank,
                        c ->
                                moving
                                        ? e.ship.openColumn(x + c.dx(), z + c.dz())
                                        : fits(e.world, x + c.dx(), y, z + c.dz()));
        if (spot == null) return landing();
        Location out = new Location(e.world, x + spot.dx() + .5, y, z + spot.dz() + .5);
        if (moving) out = e.ship.carried(out).add(0, .25, 0);
        var facing =
                e.deck(e.def.arena().deck().boss()).toVector().subtract(out.toVector()).setY(0);
        if (facing.lengthSquared() > 1e-6) out.setDirection(facing);
        return out;
    }

    /** Recheck the deck after floor changes. Center the player inside a clear cell. */
    Location landing() {
        Location point = spawn();
        if (e.ship.active() && !e.catfish.enabled()) {
            // The configured spawn is a block corner on the moving ships. Center the
            // landing in deck space before applying the current spin and tilt.
            Location level = e.ship.level(point);
            level.setX(Math.floor(level.getX() + 1e-6) + .5);
            level.setZ(Math.floor(level.getZ() + 1e-6) + .5);
            return e.ship.carried(level).add(0, .25, 0);
        }
        if (!platform) return point;
        int y = point.getBlockY();
        for (int radius = 0; radius <= 2; radius++) {
            for (int dx = -radius; dx <= radius; dx++) {
                for (int dz = -radius; dz <= radius; dz++) {
                    if (Math.max(Math.abs(dx), Math.abs(dz)) != radius) {
                        continue;
                    }
                    int x = point.getBlockX() + dx;
                    int z = point.getBlockZ() + dz;
                    if (fits(e.world, x, y, z)) {
                        return new Location(
                                e.world, x + 0.5, y, z + 0.5, point.getYaw(), point.getPitch());
                    }
                }
            }
        }
        // If the entire patch is raised, stay on top rather than searching below the deck.
        int x = point.getBlockX();
        int z = point.getBlockZ();
        for (int dy = 1; dy <= UP; dy++) {
            if (fits(e.world, x, y + dy, z)) {
                return new Location(
                        e.world, x + 0.5, y + dy, z + 0.5, point.getYaw(), point.getPitch());
            }
        }
        return point;
    }

    private static boolean fits(World world, int x, int y, int z) {
        if (y <= world.getMinHeight() || y + 1 >= world.getMaxHeight()) {
            return false;
        }
        Block feet = world.getBlockAt(x, y, z);
        Block head = world.getBlockAt(x, y + 1, z);
        Block ground = world.getBlockAt(x, y - 1, z);
        return ground.isSolid()
                && feet.isPassable()
                && !feet.isLiquid()
                && head.isPassable()
                && !head.isLiquid();
    }

    private static Location at(Location point, int y) {
        Location out = point.clone();
        out.setY(y);
        return out;
    }
}
