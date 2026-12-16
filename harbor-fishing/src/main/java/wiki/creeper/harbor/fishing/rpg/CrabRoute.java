package wiki.creeper.harbor.fishing.rpg;

import java.util.Comparator;
import java.util.HashSet;
import java.util.PriorityQueue;
import java.util.Set;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;

/** Short, bounded ground search for an attack position, never loading chunks. */
final class CrabRoute {
    private CrabRoute() {}

    private record Cell(int x, int y, int z) {}

    private record Node(Location point, Location first, int steps, double cost) {}

    private static final int[][] DIRECTIONS = {{1, 0}, {-1, 0}, {0, 1}, {0, -1}};
    private static final int BUDGET = 80;

    static @Nullable Location next(
            World world, Location center, Location at, Location goal, boolean home) {
        double distance = at.distance(goal);
        int slices = Math.max(1, (int) Math.ceil(distance / .45));
        Location cursor = at.clone();
        for (int i = 1; i <= slices; i++) {
            cursor.setX(at.getX() + (goal.getX() - at.getX()) * i / slices);
            cursor.setZ(at.getZ() + (goal.getZ() - at.getZ()) * i / slices);
            if (!passable(world, center, cursor)) break;
            if (arrived(world, cursor, goal, home)) return goal;
        }
        var queue = new PriorityQueue<Node>(Comparator.comparingDouble(Node::cost));
        Set<Cell> seen = new HashSet<>();
        queue.add(new Node(at, at, 0, distance));
        while (!queue.isEmpty() && seen.size() < BUDGET) {
            Node node = queue.remove();
            Location point = node.point();
            if (!seen.add(new Cell(point.getBlockX(), point.getBlockY(), point.getBlockZ())))
                continue;
            if (node.steps() > 0 && arrived(world, point, goal, home)) return node.first();
            for (int[] d : DIRECTIONS) {
                Location to =
                        new Location(
                                world,
                                point.getBlockX() + .5 + d[0],
                                point.getY(),
                                point.getBlockZ() + .5 + d[1]);
                if (!passable(world, center, to)) continue;
                if (seen.contains(new Cell(to.getBlockX(), to.getBlockY(), to.getBlockZ())))
                    continue;
                int steps = node.steps() + 1;
                queue.add(
                        new Node(
                                to,
                                steps == 1 ? to : node.first(),
                                steps,
                                steps + 1.25 * to.distance(goal)));
            }
        }
        return null;
    }

    private static boolean passable(World w, Location center, Location at) {
        return CrabMotion.ground(w, at)
                && CrabMotion.withinLeash(center.distanceSquared(at))
                && w.getWorldBorder().isInside(at);
    }

    private static boolean arrived(World w, Location at, Location goal, boolean home) {
        if (home) return at.distanceSquared(goal) <= .64;
        if (at.distanceSquared(goal) > CrabMotion.REACH_SQUARED) return false;
        Location eye = at.clone().add(0, .35, 0);
        Vector ray = goal.toVector().add(new Vector(0, 1.4, 0)).subtract(eye.toVector());
        return ray.lengthSquared() < .001
                || w.rayTraceBlocks(eye, ray, ray.length(), FluidCollisionMode.NEVER, true) == null;
    }
}
