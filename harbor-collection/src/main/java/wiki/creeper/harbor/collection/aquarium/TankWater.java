package wiki.creeper.harbor.collection.aquarium;

import java.util.ArrayList;
import java.util.List;
import org.bukkit.Material;
import wiki.creeper.harbor.collection.content.Box;
import wiki.creeper.harbor.collection.content.Point;

/**
 * A small immutable collision map. Test the whole interpolated segment, including the fish's body.
 */
final class TankWater {
    @FunctionalInterface
    interface Cell {
        boolean water(int x, int y, int z);
    }

    private final Box bounds;
    private final List<Point> obstacles = new ArrayList<>();

    TankWater(Box bounds, Cell cell) {
        this.bounds = bounds;
        for (int x = (int) Math.floor(bounds.minX()); x <= bounds.maxX(); x++)
            for (int y = (int) Math.floor(bounds.minY()); y <= bounds.maxY(); y++)
                for (int z = (int) Math.floor(bounds.minZ()); z <= bounds.maxZ(); z++)
                    if (!cell.water(x, y, z)) obstacles.add(new Point(x, y, z));
    }

    static boolean swimmable(Material block) {
        return block == Material.WATER || block == Material.BUBBLE_COLUMN;
    }

    boolean clear(Point from, Point to, double radius) {
        if (!inside(from, radius) || !inside(to, radius)) return false;
        for (Point block : obstacles) {
            // Intersect the segment with the voxel expanded by the clearance on each side.
            double start = 0;
            double end = 1;
            for (int axis = 0; axis < 3; axis++) {
                double offset = coord(from, axis) - coord(block, axis);
                double delta = coord(to, axis) - coord(from, axis);
                if (Math.abs(delta) < 1e-9) {
                    if (offset <= -radius || offset >= 1 + radius) {
                        end = -1;
                        break;
                    }
                } else {
                    double a = (-radius - offset) / delta;
                    double b = (1 + radius - offset) / delta;
                    start = Math.max(start, Math.min(a, b));
                    end = Math.min(end, Math.max(a, b));
                    if (start > end) break;
                }
            }
            if (start <= end) return false;
        }
        return true;
    }

    private boolean inside(Point p, double margin) {
        return p.x() >= bounds.minX() + margin
                && p.x() <= bounds.maxX() + 1 - margin
                && p.y() >= bounds.minY() + margin
                && p.y() <= bounds.maxY() + 1 - margin
                && p.z() >= bounds.minZ() + margin
                && p.z() <= bounds.maxZ() + 1 - margin;
    }

    private static double coord(Point p, int axis) {
        return axis == 0 ? p.x() : axis == 1 ? p.y() : p.z();
    }
}
