package wiki.creeper.harbor.world.ship;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.data.BlockData;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.world.WorldKit;

/** Send light sources only to nearby viewers. Never edit the world or load distant chunks. */
final class RowboatLights {
    private final BlockData light = Bukkit.createBlockData("minecraft:light[level=15]");
    private Map<UUID, Set<Location>> shown = new HashMap<>();
    private Map<UUID, Set<Location>> next = new HashMap<>();
    private int tick;

    void collect(Afloat a, Location at) {
        if (tick % 3 != 0) return;
        var rig = a.rig;
        if (rig == null || !rig.isValid()) return;
        double angle = Math.toRadians(rig.yaw());
        double base = WorldKit.loc(rig.root()).getY() + (Double.isFinite(a.lift) ? a.lift : 0);
        switch (a.row.type().name()) {
            case "rowboat" -> lamp(a, at, base, angle, 4, 13, 4.5);
            case "harbor_trawler" -> lamp(a, at, base, angle, 8, 3, 6.5);
            case "starlight" -> {
                lamp(a, at, base, angle, 18, 3, 11.5);
                lamp(a, at, base, angle, 3, 3, 11.5);
                lamp(a, at, base, angle, -18, 3, 11.5);
            }
            case "icebreaker" -> {
                lamp(a, at, base, angle, 16, 7, 17.5);
                lamp(a, at, base, angle, -16, 7, 17.5);
            }
            case "ocean_explorer" -> {
                lamp(a, at, base, angle, 19, 23, 11.5);
                lamp(a, at, base, angle, -19, 23, 11.5);
            }
            default -> {}
        }
    }

    private void lamp(
            Afloat a,
            Location at,
            double base,
            double angle,
            double port,
            double stern,
            double height) {
        var world = at.getWorld();
        if (world == null) return;
        double x = at.getX() + (port * Math.cos(angle) + stern * Math.sin(angle)) / 16;
        double z = at.getZ() + (port * Math.sin(angle) - stern * Math.cos(angle)) / 16;
        double y = base + height / 16;
        Location cell = new Location(world, Math.floor(x), Math.floor(y), Math.floor(z));
        if (!world.isChunkLoaded(cell.getBlockX() >> 4, cell.getBlockZ() >> 4)
                || cell.getY() < world.getMinHeight()
                || cell.getY() >= world.getMaxHeight()
                || !cell.getBlock().getType().isAir()) return;
        for (Player p : a.boat.getTrackedBy()) {
            if (p.getWorld().equals(world) && WorldKit.loc(p).distanceSquared(cell) <= 32 * 32)
                next.computeIfAbsent(p.getUniqueId(), ignored -> new HashSet<>()).add(cell);
        }
    }

    void endTick() {
        if (tick++ % 3 == 0) flush();
    }

    void clear() {
        next.clear();
        flush();
    }

    private void flush() {
        shown.forEach(
                (uuid, cells) -> {
                    Player p = Bukkit.getPlayer(uuid);
                    if (p == null) return;
                    var keep = next.getOrDefault(uuid, Set.of());
                    for (Location cell : cells) {
                        if (!keep.contains(cell)
                                && cell.isWorldLoaded()
                                && p.getWorld().equals(cell.getWorld())
                                && p.getWorld()
                                        .isChunkLoaded(
                                                cell.getBlockX() >> 4, cell.getBlockZ() >> 4)) {
                            p.sendBlockChange(cell, cell.getBlock().getBlockData());
                        }
                    }
                });
        next.forEach(
                (uuid, cells) -> {
                    Player p = Bukkit.getPlayer(uuid);
                    if (p == null) return;
                    var old = shown.getOrDefault(uuid, Set.of());
                    for (Location cell : cells) {
                        if (!old.contains(cell) || tick % 60 == 1) p.sendBlockChange(cell, light);
                    }
                });
        var previous = shown;
        shown = next;
        next = previous;
        next.clear();
    }
}
