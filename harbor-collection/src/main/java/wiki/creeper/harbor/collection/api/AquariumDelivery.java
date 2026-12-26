package wiki.creeper.harbor.collection.api;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Joins a collection request and its aquarium donation in the caller's transaction. */
public interface AquariumDelivery {
    /**
     * Main thread. Snapshot the delivery before starting SQL. The caller retains custody and
     * returns the items if preparation or the transaction fails.
     */
    Batch prepareDelivery(Player player, List<ItemStack> removed);

    @FunctionalInterface
    interface Batch {
        /**
         * Database worker. Includes the unique item transitions. Only invoke the result on the main
         * thread after the caller commits, never on rollback.
         */
        Runnable record(Connection connection) throws SQLException;
    }
}
