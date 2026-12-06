package wiki.creeper.harbor.core.playerlog;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.PlayerLogService;

/**
 * Core-internal access to the player log (code that has no HarborApi at hand, e.g. static DB
 * helpers).
 */
public final class PlayerLogs {

    private static volatile @Nullable PlayerLogService current;

    private PlayerLogs() {}

    public static void install(@Nullable PlayerLogService log) {
        current = log;
    }

    /** The running log, or a no-op one before Core starts / after it stops. */
    public static PlayerLogService get() {
        PlayerLogService log = current;
        return log != null ? log : PlayerLogService.NOOP;
    }
}
