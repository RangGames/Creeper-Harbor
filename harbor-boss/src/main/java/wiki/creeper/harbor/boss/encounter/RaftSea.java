package wiki.creeper.harbor.boss.encounter;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.instance.InstanceWorld;
import wiki.creeper.harbor.boss.logic.RaftCells;

/** Separate from both the main sea and raid cells. Never build a raft at a quest waypoint. */
final class RaftSea {
    static final String NAME = "harbor_raft";
    private static final NamespacedKey BACK = new NamespacedKey("harbor", "raft_return");

    private RaftSea() {}

    static boolean inside(Location at) {
        World w = at.getWorld();
        return w != null && NAME.equals(w.getName());
    }

    static Location center(World sea, int slot) {
        return new Location(sea, RaftCells.x(slot), InstanceWorld.SURFACE + 1, RaftCells.z());
    }

    static boolean allowed(@Nullable Encounter e, Location to) {
        return !inside(to)
                || (e != null
                        && !e.finished()
                        && e.catfish.enabled()
                        && e.world.equals(to.getWorld())
                        && RaftCells.contains(e.slot, to.getX(), to.getZ()));
    }

    static void remember(Player p) {
        Location a = BossItems.loc(p);
        if (inside(a)) return;
        String saved =
                p.getWorld().getUID()
                        + ";"
                        + a.getX()
                        + ";"
                        + a.getY()
                        + ";"
                        + a.getZ()
                        + ";"
                        + a.getYaw()
                        + ";"
                        + a.getPitch();
        p.getPersistentDataContainer().set(BACK, PersistentDataType.STRING, saved);
    }

    static boolean restore(Player p) {
        var data = p.getPersistentDataContainer();
        String raw = data.get(BACK, PersistentDataType.STRING);
        if (!inside(BossItems.loc(p))) {
            if (raw != null) data.remove(BACK);
            return false;
        }
        Location to = Bukkit.getWorlds().getFirst().getSpawnLocation();
        if (raw != null) {
            try {
                String[] a = raw.split(";", -1);
                World w = Bukkit.getWorld(UUID.fromString(a[0]));
                if (w != null && a.length == 6 && !NAME.equals(w.getName())) {
                    to =
                            new Location(
                                    w,
                                    Double.parseDouble(a[1]),
                                    Double.parseDouble(a[2]),
                                    Double.parseDouble(a[3]),
                                    Float.parseFloat(a[4]),
                                    Float.parseFloat(a[5]));
                }
            } catch (IllegalArgumentException ignored) {
                // A stale marker must not strand a player at sea.
            }
        }
        if (p.isInsideVehicle()) p.leaveVehicle();
        if (p.teleport(to)) data.remove(BACK);
        return true;
    }
}
