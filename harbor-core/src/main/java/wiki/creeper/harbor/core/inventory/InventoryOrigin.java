package wiki.creeper.harbor.core.inventory;

import wiki.creeper.harbor.common.config.ServerRole;

/** Authoritative source when a session opens. Only a fresh lobby can precede Main. */
enum InventoryOrigin {
    SHARED,
    LOCAL,
    WAIT_FOR_MAIN;

    static InventoryOrigin select(
            ServerRole role, boolean hasSnapshot, boolean playedHere, boolean priorPlaytime) {
        if (hasSnapshot) return SHARED;
        if (role == ServerRole.MAIN
                || (role == ServerRole.LOBBY && !playedHere && !priorPlaytime)) {
            return LOCAL;
        }
        return WAIT_FOR_MAIN;
    }
}
