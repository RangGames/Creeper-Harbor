package wiki.creeper.harbor.world.chart;

import java.util.BitSet;
import org.jspecify.annotations.Nullable;

/** Horizontal course geometry. Never queries the world or loads chunks. */
record Course(double x, double z, int cell) {
    /** Only the selected route may reveal an unvisited destination. */
    static @Nullable Course visibleTarget(
            boolean visited, @Nullable Course preview, @Nullable Course active) {
        return active != null ? active : visited ? preview : null;
    }

    double distance(double fromX, double fromZ) {
        return Math.hypot(x - fromX, z - fromZ);
    }

    String arrow(double fromX, double fromZ, float yaw) {
        double relative = Math.toDegrees(Math.atan2(fromX - x, z - fromZ)) - yaw;
        return switch (Math.floorMod(Math.round(relative / 45), 8)) {
            case 0 -> "↑";
            case 1 -> "↗";
            case 2 -> "→";
            case 3 -> "↘";
            case 4 -> "↓";
            case 5 -> "↙";
            case 6 -> "←";
            default -> "↖";
        };
    }

    /** Search nearby rows first. Stop once even the nearest edge of a row is too far. */
    static @Nullable Course nearest(
            ChartMask mask,
            @Nullable ChartTerrain terrain,
            @Nullable ChartBits chart,
            BitSet skipped,
            double x,
            double z) {
        if (mask.total() == 0) return null;
        int row = Math.clamp((int) Math.floor(z / 16) - mask.originZ(), 0, mask.depth() - 1);
        double best = Double.POSITIVE_INFINITY;
        Course result = null;
        boolean surveyed = terrain != null && terrain.matches(mask);
        for (int i = 0; i < 2 * mask.depth(); i++) {
            int dz = row + (i % 2 == 0 ? i / 2 : -(i + 1) / 2);
            if (dz < 0 || dz >= mask.depth()) continue;
            double cz = (mask.originZ() + dz) * 16.0 + 8;
            if (Math.abs(cz - z) > best + 16) break;
            for (int dx = 0; dx < mask.width(); dx++) {
                int cell = dz * mask.width() + dx;
                if (!mask.navigable(cell)
                        || skipped.get(cell)
                        || (chart != null && chart.has(cell))) continue;
                double cx = (mask.originX() + dx) * 16.0 + 8;
                double distance = Math.hypot(cx - x, cz - z);
                if (distance >= best) continue;
                if (surveyed
                        && terrain != null
                        && terrain.kind(pixel(dx, mask.width()), pixel(dz, mask.depth()))
                                == ChartTerrain.LAND) continue;
                best = distance;
                result = new Course(cx, cz, cell);
            }
        }
        return result;
    }

    private static int pixel(int cell, int span) {
        return (int) ((cell + 0.5) * ChartTerrain.SIZE / span);
    }
}
