package wiki.creeper.harbor.core.playerlog;

import org.bukkit.Bukkit;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.core.api.ItemService;
import wiki.creeper.harbor.core.api.PlayerLogService;
import wiki.creeper.harbor.core.content.HarborContent;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Core-internal access to the player log (code that has no HarborApi at hand, e.g. static DB
 * helpers).
 */
public final class PlayerLogs {

    private static volatile @Nullable PlayerLogService current;

    private PlayerLogs() {}

    /**
     * Startup: builds the writer, makes it reachable (here and as a Bukkit service) and starts
     * recording this server's player activity.
     */
    public static PlayerLogWriter create(
            Plugin plugin,
            Database db,
            ItemService items,
            String serverId,
            HarborContent content,
            Tasks tasks,
            Logger log) {
        PlayerLogWriter writer =
                new PlayerLogWriter(
                        db,
                        items,
                        serverId,
                        () -> content.snapshot().single(Balance.TYPE),
                        tasks,
                        log);
        install(writer);
        Bukkit.getServicesManager()
                .register(PlayerLogService.class, writer, plugin, ServicePriority.Normal);
        Bukkit.getPluginManager().registerEvents(new PlayerActivityListener(writer), plugin);
        return writer;
    }

    public static void install(@Nullable PlayerLogService log) {
        current = log;
    }

    /** The running log, or a no-op one before Core starts / after it stops. */
    public static PlayerLogService get() {
        PlayerLogService log = current;
        return log != null ? log : PlayerLogService.NOOP;
    }
}
