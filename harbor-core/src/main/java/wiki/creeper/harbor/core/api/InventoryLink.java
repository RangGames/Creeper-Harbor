package wiki.creeper.harbor.core.api;

import java.util.UUID;
import wiki.creeper.harbor.common.db.SqlConsumer;

/**
 * A private inventory holder whose contents must commit with its owner's inventory (proposed). Core
 * captures it on the main thread, both while open and on close. The latest snapshot per storage key
 * is retained until logout so replacing an inventory save cannot drop the other side.
 */
public interface InventoryLink {
    UUID owner();

    /** Unique within the player's session, including the module namespace. */
    String storageKey();

    /**
     * Capture on the main thread. A failed capture can be retried, even after the window closed.
     * Return an idempotent SQL write over immutable data, with no references to Bukkit objects.
     */
    SqlConsumer capture();
}
