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
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.WorldKit;

/** Send light sources only to nearby viewers. Never edit the world or load distant chunks. */
final class RowboatLights {
    private static final HarborId ROWBOAT = HarborId.parse("ship/rowboat");
    private static final HarborId TRAWLER = HarborId.parse("ship/harbor_trawler");
    private final BlockData light = Bukkit.createBlockData("minecraft:light[level=15]");
    private Map<UUID, Set<Location>> shown = new HashMap<>();
    private Map<UUID, Set<Location>> next = new HashMap<>();
    private int tick;

    void collect(Afloat a, Location at) {
        if (tick % 3 != 0) return;
        boolean trawler = TRAWLER.equals(a.row.type());
        if (!trawler && !ROWBOAT.equals(a.row.type())) return;
        var rig = a.rig;
        if (rig == null || !rig.isValid()) return;
        var world = at.getWorld();
        if (world == null) return;
        // Lantern centres in model pixels. Use the mean position for the small chain swing.
        double port = trawler ? 8 : 4;
        double stern = trawler ? 3 : 13;
        double height = trawler ? 6.5 : 4.5;
        double angle = Math.toRadians(rig.yaw());
        double x = at.getX() + (port * Math.cos(angle) + stern * Math.sin(angle)) / 16;
        double z = at.getZ() + (port * Math.sin(angle) - stern * Math.cos(angle)) / 16;
        double y =
                WorldKit.loc(rig.root()).getY()
                        + (Double.isFinite(a.lift) ? a.lift : 0)
                        + height / 16;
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
