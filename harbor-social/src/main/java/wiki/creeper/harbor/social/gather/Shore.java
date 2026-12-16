package wiki.creeper.harbor.social.gather;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Tag;
import org.bukkit.block.Block;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.pack.FurnishingPack;
import wiki.creeper.harbor.social.gather.GatherRules.Kind;

/** One player's nearby sites and client-only mud. Never loads chunks to restore an overlay. */
final class Shore {
    // Real mud is shorter than sand. Keep client prediction on a full cube.
    private static final BlockData OVERLAY =
            Bukkit.createBlockData("minecraft:note_block[" + FurnishingPack.TIDAL_MUD + "]");
    private final Set<Block> mud = new HashSet<>();
    private final Map<Block, Kind> spots = new HashMap<>();
    private @Nullable Location center;
    private boolean wet;
    private boolean low;
    private long refresh;

    static String key(Block b, Kind kind) {
        return (kind == Kind.FLAT ? "t" : "g")
                + b.getWorld().getUID()
                + ":"
                + b.getX()
                + ":"
                + b.getY()
                + ":"
                + b.getZ();
    }

    static boolean sand(Material m) {
        return m == Material.SAND || m == Material.SANDSTONE;
    }

    private static boolean floor(Material m) {
        return sand(m)
                || m == Material.GRAVEL
                || m == Material.STONE
                || m == Material.CLAY
                || m == Material.DIRT;
    }

    private static @Nullable Kind classify(Block b, boolean dive, boolean harbor, int level) {
        Material m = b.getType();
        int y = b.getY();
        if (harbor
                && y >= level
                && y <= level + 2
                && sand(m)
                && b.getRelative(0, 1, 0).getType().isAir()) return Kind.FLAT;
        if (dive) {
            if (m == Material.SEAGRASS
                    || m == Material.TALL_SEAGRASS
                    || m == Material.KELP
                    || m == Material.KELP_PLANT) return Kind.DIVE;
            if (floor(m) && b.getRelative(0, 1, 0).getType() == Material.WATER) return Kind.DIVE;
        } else {
            if (m == Material.SHORT_GRASS
                    || m == Material.TALL_GRASS
                    || m == Material.FERN
                    || (m == Material.GRASS_BLOCK && b.getRelative(0, 1, 0).getType().isAir()))
                return Kind.GRASS;
            if (Tag.LEAVES.isTagged(m) && b.getRelative(0, 1, 0).getType().isAir())
                return Kind.LEAF;
        }
        return null;
    }

    private static boolean loaded(Player p, Block b) {
        return p.getWorld().equals(b.getWorld())
                && b.getWorld().isChunkLoaded(b.getX() >> 4, b.getZ() >> 4);
    }

    private void restore(Player p, Set<Block> keep) {
        for (Block b : mud)
            if (!keep.contains(b) && loaded(p, b))
                p.sendBlockChange(b.getLocation(), b.getBlockData());
        mud.clear();
        mud.addAll(keep);
    }

    void clear(Player p) {
        restore(p, Set.of());
        spots.clear();
        center = null;
    }

    @Nullable Kind at(Player p, Block b, boolean harbor, int level) {
        Kind kind = spots.get(b);
        return kind != null && kind == classify(b, p.isUnderWater(), harbor, level) ? kind : null;
    }

    boolean show(
            Player p,
            Activity activity,
            boolean harbor,
            int level,
            Tide tide,
            long now,
            int radius) {
        Location loc = java.util.Objects.requireNonNull(p.getLocation());
        Location prev = center;
        boolean dive = p.isUnderWater();
        if (prev == null
                || !java.util.Objects.equals(prev.getWorld(), loc.getWorld())
                || prev.distanceSquared(loc) >= 4
                || wet != dive
                || low != tide.open()
                || now >= refresh) {
            center = loc;
            wet = dive;
            low = tide.open();
            boolean resend = now >= refresh;
            if (resend) refresh = now + 10000;
            spots.clear();
            Set<Block> next = new HashSet<>();
            var world = p.getWorld();
            for (int x = loc.getBlockX() - radius; x <= loc.getBlockX() + radius; x++) {
                for (int z = loc.getBlockZ() - radius; z <= loc.getBlockZ() + radius; z++) {
                    if (!world.isChunkLoaded(x >> 4, z >> 4)) continue;
                    for (int y = Math.max(world.getMinHeight(), loc.getBlockY() - 4);
                            y <= Math.min(world.getMaxHeight() - 2, loc.getBlockY() + 3);
                            y++) {
                        Block b = world.getBlockAt(x, y, z);
                        Kind kind = classify(b, dive, harbor, level);
                        if (kind == null) continue;
                        if (kind == Kind.FLAT) {
                            next.add(b);
                            if (!low) continue;
                            if (resend || !mud.contains(b))
                                p.sendBlockChange(b.getLocation(), OVERLAY);
                        }
                        int spacing =
                                switch (kind) {
                                    case FLAT -> 4;
                                    case DIVE -> floor(b.getType()) ? 12 : 2;
                                    case GRASS -> b.getType() == Material.GRASS_BLOCK ? 9 : 2;
                                    case LEAF -> 6;
                                };
                        if (GatherRules.site(x, y, z, spacing)) spots.put(b, kind);
                    }
                }
            }
            restore(p, low ? next : Set.of());
            beach = !next.isEmpty();
        }
        for (var e : spots.entrySet()) {
            var b = e.getKey();
            if (!loaded(p, b) || !activity.ready(key(b, e.getValue()), now)) continue;
            boolean flat = e.getValue() == Kind.FLAT;
            Location at = b.getLocation().add(.5, b.getType().isSolid() ? 1.08 : .5, .5);
            p.spawnParticle(
                    flat ? Particle.BUBBLE_POP : Particle.END_ROD,
                    at,
                    flat ? 5 : 2,
                    .12,
                    .08,
                    .12,
                    .005);
        }
        return beach;
    }

    private boolean beach;
}
