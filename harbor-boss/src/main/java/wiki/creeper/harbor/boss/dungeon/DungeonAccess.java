package wiki.creeper.harbor.boss.dungeon;

import java.util.List;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.encounter.BossItems;

/** The shared dungeon world is not itself proof of membership in an instance. */
final class DungeonAccess {
    // BossCamera sets the marker just before switching to spectator for an arena shot.
    private static final NamespacedKey CAMERA = new NamespacedKey("harbor", "boss_camera");

    private DungeonAccess() {}

    static boolean allowed(DungeonRun run, Player player, Location at) {
        if (!run.world.equals(at.getWorld())) {
            return false;
        }
        if (run.encounter != null
                && player.getGameMode() == GameMode.SPECTATOR
                && player.getPersistentDataContainer().has(CAMERA, PersistentDataType.STRING)) {
            // Shots may look down from above the ceiling. Confine them to this arena's vicinity.
            return inside(run.current(), at, 24);
        }
        return reachable(run.rooms, run.room, run.roomCleared && !run.choosing, at);
    }

    /** Open rooms remain accessible for stragglers and unclaimed branch chests. */
    static boolean reachable(List<PlacedRoom> rooms, int current, boolean gateOpen, Location at) {
        int last = Math.min(current + (gateOpen ? 1 : 0), rooms.size() - 1);
        for (int i = 0; i <= last; i++) {
            if (inside(rooms.get(i), at, 0)) {
                return true;
            }
        }
        return false;
    }

    /** Use the full block volume including the last column of the doorway. */
    private static boolean inside(PlacedRoom room, Location at, int padding) {
        Location origin = room.origin();
        double x = at.getX() - origin.getX();
        double y = at.getY() - origin.getY();
        double z = at.getZ() - origin.getZ();
        return x >= -padding
                && x < room.size().getBlockX() + padding
                && y >= -padding
                && y < room.size().getBlockY() + padding
                && z >= -padding
                && z < room.size().getBlockZ() + padding;
    }

    static boolean participating(DungeonRun run, Player player) {
        var member = run.members.get(player.getUniqueId());
        return member != null
                && member.online
                && run.state == DungeonRun.State.RUNNING
                && !player.isDead()
                && player.getGameMode() != GameMode.SPECTATOR
                && allowed(run, player, BossItems.loc(player));
    }
}
