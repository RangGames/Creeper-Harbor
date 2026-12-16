package wiki.creeper.harbor.boss.encounter;

import io.papermc.paper.entity.TeleportFlag;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.Shulker;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.logic.DeckMotion;
import wiki.creeper.harbor.common.rig.Vec3;

/**
 * Moving deck (proposed, bosses/*.yml {@code arena.moving}). When the fight opens, the arena
 * structure's blocks turn into display blocks around a pivot and the water comes back under them;
 * invisible 2×2 shulkers riding display carriers are the floor players stand on. The deck bobs on
 * the waves, tilts when the boss grabs it, turns in a whirlpool and jolts when rammed ({@link
 * DeckMotion}). Players standing on it are carried with relative teleports, slide toward the low
 * side of a tilt and are kept off the rim. Entities placed on the deck (helm, repair spots, guns)
 * ride along. At the end the blocks go back where they were built. Main thread only.
 */
final class MovingDeck {

    /** A deck block: its corner relative to the pivot and its look. */
    private record Piece(BlockDisplay display, double x, double y, double z) {}

    /** A 2×2 floor collider: the carrier's local spot (surface center) and the shulker. */
    private record Floor(ItemDisplay carrier, Shulker shulker, double x, double y, double z) {}

    /** An entity carried along (local spot). */
    private record Rider(Entity entity, double x, double y, double z) {}

    private static final double FLOOR_SIZE = 2.0;

    private final Encounter e;
    private final List<Piece> pieces = new ArrayList<>();
    private final List<Floor> floors = new ArrayList<>();
    private final List<Rider> riders = new ArrayList<>();
    private final List<Map.Entry<Block, BlockData>> built = new ArrayList<>();

    /** Local floor columns (x, z of the block corner) the deck covers. */
    private final Set<Long> footprint = new HashSet<>();

    /**
     * Deck columns with something standing on them (mast, cabin, cargo): display blocks do not
     * collide, so players are pushed out of these.
     */
    private final Set<Long> blocked = new HashSet<>();

    private @Nullable DeckMotion motion;
    private @Nullable Location pivot;
    private DeckMotion.Pose pose = DeckMotion.Pose.REST;
    private double surface;

    MovingDeck(Encounter e) {
        this.e = e;
    }

    boolean active() {
        return motion != null;
    }

    // ------------------------------------------------------------------ Build

    /** INTRO: turns the placed structure into the moving deck (moving arenas only). */
    void spawn() {
        if ((!e.catfish.enabled() && !e.def.arena().moving()) || motion != null) {
            return;
        }
        Location spawn = e.deckSpawn();
        Location p =
                new Location(
                        e.world,
                        e.center.getBlockX() + 0.5,
                        spawn.getY(),
                        e.center.getBlockZ() + 0.5);
        List<Map.Entry<Block, BlockData>> cells = e.mgr.decks().claimed(e);
        Map<Long, BlockData> solid = new HashMap<>();
        Map<Long, Block> byKey = new HashMap<>();
        for (var cell : cells) {
            Block b = cell.getKey();
            if (b.getType().isAir() || b.isLiquid()) {
                continue;
            }
            long k = key(b.getX(), b.getY(), b.getZ());
            solid.put(k, b.getBlockData());
            byKey.put(k, b);
        }
        if (solid.isEmpty()) {
            e.mgr.log().warn("보스 {}: 움직이는 갑판으로 바꿀 블록이 없습니다", e.def.id());
            return;
        }
        pivot = p;
        surface = spawn.getY() - p.getY();
        int floorY = spawn.getBlockY() - 1;
        var t = e.bb.tuning();
        int update = t.deckUpdateTicks();
        for (var cell : cells) {
            Block b = cell.getKey();
            BlockData data = solid.get(key(b.getX(), b.getY(), b.getZ()));
            if (data == null) {
                continue;
            }
            built.add(Map.entry(b, data));
            double lx = b.getX() - p.getX();
            double ly = b.getY() - p.getY();
            double lz = b.getZ() - p.getZ();
            if (b.getY() == floorY) {
                footprint.add(column(b.getX() - p.getBlockX(), b.getZ() - p.getBlockZ()));
            } else if ((b.getY() == floorY + 1 || b.getY() == floorY + 2)
                    && !b.isPassable()
                    && b.getBoundingBox().getHeight() > 0.5) {
                blocked.add(column(b.getX() - p.getBlockX(), b.getZ() - p.getBlockZ()));
            }
            if (!hidden(solid, b)) {
                BlockDisplay d =
                        e.world.spawn(
                                p,
                                BlockDisplay.class,
                                x -> {
                                    x.setPersistent(false);
                                    if (e.catfish.enabled()) x.setVisibleByDefault(false);
                                    x.setBlock(data);
                                    x.setDisplayWidth(64);
                                    x.setDisplayHeight(64);
                                    x.setViewRange(2.0f);
                                    x.setInterpolationDelay(0);
                                    x.setInterpolationDuration(update);
                                });
                pieces.add(new Piece(d, lx, ly, lz));
            }
        }
        boolean raft = e.catfish.enabled();
        if (!raft) {
            // Floor colliders: one scaled shulker per 2×2 tile of the footprint
            Set<Long> tiles = new HashSet<>();
            for (long c : footprint) {
                int cx = (int) (c >> 32);
                int cz = (int) c;
                tiles.add(column(Math.floorDiv(cx, 2) * 2, Math.floorDiv(cz, 2) * 2));
            }
            for (long tile : tiles) {
                double lx = (int) (tile >> 32) + 1 - 0.5;
                double lz = (int) tile + 1 - 0.5;
                spawnFloor(p, lx, surface, lz, update);
            }
        }
        // The water comes back under the display blocks
        for (var cell : cells) {
            Block b = cell.getKey();
            if (byKey.containsKey(key(b.getX(), b.getY(), b.getZ()))) {
                // Static collision stays continuous even if the client misses a display update.
                if (raft
                        && (b.getY() == floorY
                                || (b.getY() == floorY + 1
                                        && !b.isPassable()
                                        && b.getBoundingBox().getHeight() > .5))) {
                    b.setType(Material.BARRIER, false);
                } else b.setBlockData(cell.getValue(), false);
            }
        }
        var rules = t.deckRules();
        motion =
                new DeckMotion(
                        raft
                                ? new DeckMotion.Rules(0, 0, rules.periodTicks(), rules.tiltRate())
                                : rules);
        apply(e.mgr.now(), true);
        if (raft) for (Player player : e.onlinePlayers()) showRaft(player);
        e.mgr.log()
                .info(
                        "보스 {}: 움직이는 갑판 블록 {}개 (보이는 것 {}), 바닥 {}칸",
                        e.def.id(),
                        built.size(),
                        pieces.size(),
                        raft ? footprint.size() : floors.size());
    }

    void showRaft(Player player) {
        for (Piece piece : pieces) player.showEntity(e.mgr.plugin(), piece.display());
    }

    private void spawnFloor(Location p, double lx, double ly, double lz, int update) {
        ItemDisplay carrier =
                e.world.spawn(
                        p.clone().add(lx, ly - FLOOR_SIZE, lz),
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setTeleportDuration(update);
                        });
        Shulker shulker =
                e.world.spawn(
                        carrier.getLocation(),
                        Shulker.class,
                        s -> {
                            s.setPersistent(false);
                            s.setAI(false);
                            s.setInvisible(true);
                            s.setSilent(true);
                            s.setInvulnerable(true);
                            s.setGravity(false);
                            s.setCollidable(true);
                            s.setPeek(0);
                            AttributeInstance scale = s.getAttribute(Attribute.SCALE);
                            if (scale != null) {
                                scale.setBaseValue(FLOOR_SIZE);
                            }
                        });
        carrier.addPassenger(shulker);
        floors.add(new Floor(carrier, shulker, lx, ly, lz));
    }

    /** A block whose six neighbours are all deck blocks is never seen. */
    private static boolean hidden(Map<Long, BlockData> solid, Block b) {
        int x = b.getX();
        int y = b.getY();
        int z = b.getZ();
        return solid.containsKey(key(x + 1, y, z))
                && solid.containsKey(key(x - 1, y, z))
                && solid.containsKey(key(x, y + 1, z))
                && solid.containsKey(key(x, y - 1, z))
                && solid.containsKey(key(x, y, z + 1))
                && solid.containsKey(key(x, y, z - 1));
    }

    /** Carries an entity on the deck (no effect on a fixed deck). */
    void carry(Entity entity, Location level) {
        Location p = pivot;
        if (p == null) {
            return;
        }
        Location at = level;
        riders.add(
                new Rider(
                        entity, at.getX() - p.getX(), at.getY() - p.getY(), at.getZ() - p.getZ()));
    }

    // ------------------------------------------------------------------ Motion

    void jolt(double heave) {
        DeckMotion m = motion;
        if (m != null) {
            m.jolt(heave);
        }
    }

    void tilt(double degrees, int ticks) {
        DeckMotion m = motion;
        if (m != null) {
            m.tilt(degrees, ticks, e.mgr.now());
        }
    }

    /** The captain steering against a tilt takes part of it out. */
    void counterTilt(double share) {
        DeckMotion m = motion;
        if (m != null) {
            m.counterTilt(share);
        }
    }

    void turn(double degrees, int ticks) {
        DeckMotion m = motion;
        if (m != null) {
            m.spin(degrees, ticks, e.mgr.now());
        }
    }

    boolean tilting() {
        DeckMotion m = motion;
        return m != null && m.tilting();
    }

    /** Side of the current tilt: −1 left (−x low), +1 right, 0 level. */
    int tiltSide() {
        DeckMotion m = motion;
        if (m == null || !m.tilting()) {
            return 0;
        }
        return m.tiltRoll() > 0 ? 1 : -1;
    }

    void tick(long now) {
        DeckMotion m = motion;
        if (m == null) {
            return;
        }
        m.tick(now);
        if (now % e.bb.tuning().deckUpdateTicks() == 0) {
            apply(now, false);
        }
        if (!e.catfish.enabled() && now % 2 == 0) {
            slideAndKeep(m);
        }
    }

    private void apply(long now, boolean first) {
        DeckMotion m = motion;
        Location p = pivot;
        if (m == null || p == null) {
            return;
        }
        DeckMotion.Pose old = pose;
        DeckMotion.Pose next = e.catfish.enabled() ? m.raftPose(now) : m.at(now);
        if (!first && e.catfish.enabled() && old.equals(next)) return;
        pose = next;
        float[] q = next.quaternion();
        Quaternionf rot = new Quaternionf(q[0], q[1], q[2], q[3]);
        for (Piece piece : pieces) {
            double[] w = next.toWorld(piece.x(), piece.y(), piece.z());
            BlockDisplay d = piece.display();
            if (!d.isValid()) {
                continue;
            }
            d.setInterpolationDelay(0);
            d.setTransformation(
                    new Transformation(
                            new Vector3f((float) w[0], (float) w[1], (float) w[2]),
                            rot,
                            new Vector3f(1, 1, 1),
                            new Quaternionf()));
        }
        for (Floor f : floors) {
            double[] w = next.toWorld(f.x(), f.y(), f.z());
            Location at = p.clone().add(w[0], w[1] - FLOOR_SIZE, w[2]);
            f.carrier().teleport(at);
        }
        for (Rider r : riders) {
            if (!r.entity().isValid()) {
                continue;
            }
            double[] w = next.toWorld(r.x(), r.y(), r.z());
            Location at = p.clone().add(w[0], w[1], w[2]);
            at.setYaw(r.entity().getLocation().getYaw());
            r.entity().teleport(at);
        }
        if (!first && !e.catfish.enabled()) {
            carryPlayers(old, next, p);
        }
    }

    /** Players standing on the deck move with it (relative teleport keeps their own motion). */
    private void carryPlayers(DeckMotion.Pose old, DeckMotion.Pose next, Location p) {
        double dyaw = next.yaw() - old.yaw();
        for (Player pl : e.onlinePlayers()) {
            if (pl.getSpectatorTarget() != null) {
                continue;
            }
            Location at = BossItems.loc(pl);
            double[] local =
                    old.toLocal(at.getX() - p.getX(), at.getY() - p.getY(), at.getZ() - p.getZ());
            if (!onDeck(local)) {
                continue;
            }
            double[] w = next.toWorld(local[0], local[1], local[2]);
            double dx = p.getX() + w[0] - at.getX();
            double dy = p.getY() + w[1] - at.getY();
            double dz = p.getZ() + w[2] - at.getZ();
            if (Math.abs(dx) + Math.abs(dy) + Math.abs(dz) + Math.abs(dyaw) < 1e-4) {
                continue;
            }
            Location to = at.clone().add(dx, Math.max(dy, -0.05), dz);
            to.setYaw((float) (to.getYaw() + dyaw));
            pl.teleport(
                    to,
                    TeleportFlag.Relative.VELOCITY_X,
                    TeleportFlag.Relative.VELOCITY_Y,
                    TeleportFlag.Relative.VELOCITY_Z,
                    TeleportFlag.Relative.VELOCITY_ROTATION);
        }
    }

    /** Tilt pushes players toward the low side; the rim keeps them aboard. */
    private void slideAndKeep(DeckMotion m) {
        Location p = pivot;
        if (p == null) {
            return;
        }
        double roll = m.tiltRoll();
        double slide = e.bb.tuning().deckSlide() * Math.abs(roll);
        double[] low = pose.toWorld(Math.signum(roll), 0, 0);
        for (Player pl : e.onlinePlayers()) {
            if (pl.getSpectatorTarget() != null) {
                continue;
            }
            Location at = BossItems.loc(pl);
            double[] local =
                    pose.toLocal(at.getX() - p.getX(), at.getY() - p.getY(), at.getZ() - p.getZ());
            if (local[1] < surface - 0.8 || local[1] > surface + 2.5) {
                continue;
            }
            boolean inside = inFootprint(local[0], local[2]);
            if (!inside && near(local[0], local[2])) {
                // Rim: push back toward the middle
                Vector back = new Vector(-at.getX() + p.getX(), 0, -at.getZ() + p.getZ());
                if (back.lengthSquared() > 1e-4) {
                    pl.setVelocity(back.normalize().multiply(0.3).setY(0.1));
                }
                continue;
            }
            int[] cell = cell(local[0], local[2]);
            if (inside && blocked.contains(column(cell[0], cell[1]))) {
                // Standing in a mast, cabin or crate: push out of the column
                double[] out =
                        pose.toWorld(
                                local[0] - (cell[0] + 0.5 + p.getBlockX() - p.getX()),
                                0,
                                local[2] - (cell[1] + 0.5 + p.getBlockZ() - p.getZ()));
                Vector push = new Vector(out[0], 0, out[2]);
                if (push.lengthSquared() > 1e-4) {
                    pl.setVelocity(push.normalize().multiply(0.25).setY(0.05));
                }
                continue;
            }
            if (inside && slide > 0.01) {
                Vector v = pl.getVelocity();
                pl.setVelocity(v.add(new Vector(low[0], 0, low[2]).multiply(slide)));
            }
        }
    }

    // ------------------------------------------------------------------ Queries

    /** Whether a player at this local spot stands on the deck (or just above it). */
    private boolean onDeck(double[] local) {
        return inFootprint(local[0], local[2])
                && local[1] >= surface - 0.7
                && local[1] <= surface + 1.8;
    }

    /** Whether the player stands on the moving deck (they are not in the water). */
    boolean standing(Player pl) {
        Location p = pivot;
        if (p == null || !pl.getWorld().equals(e.world)) {
            return false;
        }
        Location at = BossItems.loc(pl);
        return onDeck(
                pose.toLocal(at.getX() - p.getX(), at.getY() - p.getY(), at.getZ() - p.getZ()));
    }

    boolean inFootprint(double lx, double lz) {
        if (pivot == null) {
            return false;
        }
        int[] c = cell(lx, lz);
        return footprint.contains(column(c[0], c[1]));
    }

    /** Local block corner (relative to the pivot block) of a local spot. */
    private int[] cell(double lx, double lz) {
        Location p = pivot;
        if (p == null) {
            return new int[] {0, 0};
        }
        return new int[] {
            (int) Math.floor(lx + p.getX()) - p.getBlockX(),
            (int) Math.floor(lz + p.getZ()) - p.getBlockZ()
        };
    }

    private boolean near(double lx, double lz) {
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -1; dz <= 1; dz++) {
                if (inFootprint(lx + dx, lz + dz)) {
                    return true;
                }
            }
        }
        return false;
    }

    /** The level-deck spot under a world spot now (the inverse of {@link #carried}). */
    Location level(Location world) {
        Location p = pivot;
        if (p == null) {
            return world.clone();
        }
        double[] l =
                pose.toLocal(
                        world.getX() - p.getX(), world.getY() - p.getY(), world.getZ() - p.getZ());
        Location out = p.clone().add(l[0], l[1], l[2]);
        out.setYaw((float) (world.getYaw() - pose.yaw()));
        out.setPitch(world.getPitch());
        return out;
    }

    /** Where a spot of the level deck is now (the deck's current pose). */
    Location carried(Location level) {
        Location p = pivot;
        if (p == null) {
            return level.clone();
        }
        double[] w =
                pose.toWorld(
                        level.getX() - p.getX(), level.getY() - p.getY(), level.getZ() - p.getZ());
        Location out = p.clone().add(w[0], w[1], w[2]);
        out.setYaw((float) (level.getYaw() + pose.yaw()));
        out.setPitch(level.getPitch());
        return out;
    }

    /** World spot of a deck-local position given relative to the slot center (current pose). */
    Location world(Vec3 relCenter) {
        Location base = e.deck(relCenter);
        Location p = pivot;
        if (p == null) {
            return base;
        }
        double[] w =
                pose.toWorld(
                        base.getX() - p.getX(), base.getY() - p.getY(), base.getZ() - p.getZ());
        return p.clone().add(w[0], w[1], w[2]);
    }

    // ------------------------------------------------------------------ Removal

    /**
     * End of the fight: the blocks go back where they were built (the deck stays until the arena is
     * cleared), players on it are set down at the same spot of the level deck, and the displays and
     * colliders go away.
     */
    void remove() {
        Location p = pivot;
        if (p != null && motion != null) {
            for (Player pl : e.onlinePlayers()) {
                if (e.catfish.enabled() || !standing(pl)) {
                    continue;
                }
                Location at = BossItems.loc(pl);
                double[] local =
                        pose.toLocal(
                                at.getX() - p.getX(), at.getY() - p.getY(), at.getZ() - p.getZ());
                Location to = p.clone().add(local[0], surface + 0.05, local[2]);
                to.setYaw(at.getYaw());
                to.setPitch(at.getPitch());
                BossItems.teleport(pl, to);
            }
            for (var b : built) {
                if ((e.catfish.enabled() && b.getKey().getType() == Material.BARRIER)
                        || b.getKey().getType() == Material.WATER
                        || b.getKey().getType().isAir()) {
                    b.getKey().setBlockData(b.getValue(), false);
                }
            }
        }
        for (Piece piece : pieces) {
            piece.display().remove();
        }
        for (Floor f : floors) {
            f.shulker().remove();
            f.carrier().remove();
        }
        pieces.clear();
        floors.clear();
        riders.clear();
        built.clear();
        footprint.clear();
        blocked.clear();
        motion = null;
        pivot = null;
    }

    int entityCount() {
        return pieces.size() + floors.size() * 2;
    }

    private static long key(int x, int y, int z) {
        return ((long) (x & 0x3FFFFFF) << 38) | ((long) (y & 0xFFF) << 26) | (z & 0x3FFFFFF);
    }

    private static long column(int x, int z) {
        return ((long) x << 32) | (z & 0xFFFFFFFFL);
    }

    /** Players (spectating a camera or not) on this encounter's deck, for the camera stand-ins. */
    List<Player> aboard() {
        List<Player> out = new ArrayList<>();
        for (Player pl : Bukkit.getOnlinePlayers()) {
            if (standing(pl)) {
                out.add(pl);
            }
        }
        return out;
    }
}
