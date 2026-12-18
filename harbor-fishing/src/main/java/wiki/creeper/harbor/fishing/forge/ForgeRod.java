package wiki.creeper.harbor.fishing.forge;

import java.util.Map;
import java.util.Set;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.common.content.type.Balance;

public final class ForgeRod {
    private static final NamespacedKey LEVEL = new NamespacedKey("harbor", "forge_level");
    private static final NamespacedKey SOCKET = new NamespacedKey("harbor", "forge_socket");
    private static final NamespacedKey SEASON = new NamespacedKey("harbor", "forge_cycle");
    private static final Set<String> SEA =
            Set.of("harbor", "coral_isles", "frost_fjord", "ash_trench", "void_sea");

    private ForgeRod() {}

    private static int read(ItemStack rod, NamespacedKey key) {
        return rod.getPersistentDataContainer().getOrDefault(key, PersistentDataType.INTEGER, 0);
    }

    public static int level(ItemStack rod) {
        return Math.clamp(read(rod, LEVEL), 0, 10);
    }

    public static int socket(ItemStack rod, int cycle) {
        return read(rod, SEASON) == cycle ? read(rod, SOCKET) : 0;
    }

    static void set(ItemStack rod, int level, int socket, int cycle) {
        rod.editPersistentDataContainer(
                p -> {
                    p.set(LEVEL, PersistentDataType.INTEGER, level);
                    if (socket == 0) {
                        p.remove(SOCKET);
                        p.remove(SEASON);
                    } else {
                        p.set(SOCKET, PersistentDataType.INTEGER, socket);
                        p.set(SEASON, PersistentDataType.INTEGER, cycle);
                    }
                });
        ForgeGlow.sync(rod);
    }

    public static void stats(int level, Map<String, Double> stats, Balance b) {
        if (level < 1) return;
        int distance =
                (level >= 1 ? 1 : 0)
                        + (level >= 3 ? 1 : 0)
                        + (level >= 6 ? 1 : 0)
                        + (level >= 8 ? 1 : 0)
                        + (level >= 10 ? 1 : 0);
        stats.merge("cast_distance", distance * b.number("forge.distance", .02), Double::sum);
        int wait =
                (level >= 2 ? 1 : 0)
                        + (level >= 4 ? 1 : 0)
                        + (level >= 7 ? 1 : 0)
                        + (level >= 9 ? 1 : 0)
                        + (level >= 10 ? 1 : 0);
        if (wait > 0) stats.merge("bite_wait", wait * b.number("forge.wait", -.01), Double::sum);
        if (level >= 5) stats.merge("line_strength", b.number("forge.line", 1), Double::sum);
    }

    public static double seaBonus(int gem, String region, Balance b) {
        return Math.abs(gem) == 10 && SEA.contains(region) ? b.number("forge.sea", .02) : 0;
    }
}
