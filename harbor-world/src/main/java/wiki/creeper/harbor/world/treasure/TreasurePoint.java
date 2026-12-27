package wiki.creeper.harbor.world.treasure;

import org.bukkit.HeightMap;
import org.bukkit.Location;
import org.bukkit.World;

final class TreasurePoint {
    private TreasurePoint() {}

    static boolean inReach(double squared, double radius) {
        return squared <= radius * radius + 9;
    }

    static int distance(boolean precise, double exact, double dx, double dz) {
        return (int) Math.ceil(precise ? exact : Math.max(1, Math.hypot(dx, dz)));
    }

    static String hint(double squared, double radius, double dy) {
        if (inReach(squared, radius)) return "지도 우클릭 후 가만히 있기";
        if (Math.abs(dy) < 1) return "같은 높이";
        return (dy > 0 ? "위로 " : "아래로 ") + (int) Math.ceil(Math.abs(dy)) + "블록";
    }

    // Keep submerged sites, but anchor floating or buried coordinates on loaded overworld terrain.
    static Location resolve(Location site) {
        World w = site.getWorld();
        int x = site.getBlockX(), z = site.getBlockZ();
        if (w == null
                || w.getEnvironment() != World.Environment.NORMAL
                || !w.isChunkLoaded(x >> 4, z >> 4)) return site;
        // An air bell or a reef overhang is not the seabed. Honor an accessible submerged ledge.
        var feet = site.getBlock();
        if (feet.getType() == org.bukkit.Material.WATER
                && feet.getRelative(0, 1, 0).getType() == org.bukkit.Material.WATER
                && feet.getRelative(0, -1, 0).getType().isSolid()) return site;
        int floor = w.getHighestBlockYAt(x, z, HeightMap.OCEAN_FLOOR) + 1;
        if (floor <= w.getMinHeight() || floor >= w.getMaxHeight()) return site;
        int ceiling =
                Math.max(
                        floor, w.getHighestBlockYAt(x, z, HeightMap.MOTION_BLOCKING_NO_LEAVES) + 1);
        site.setY(height(site.getY(), floor, ceiling));
        return site;
    }

    static double height(double configured, int floor, int surface) {
        if (configured > surface + 3 || configured < floor - 3) return floor;
        return configured;
    }
}
