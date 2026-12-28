package wiki.creeper.harbor.collection.api;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import wiki.creeper.harbor.common.id.HarborId;

/** Called on the DB worker in the same transaction as a successful theme change. */
@FunctionalInterface
public interface AquariumThemeUse {
    boolean activate(Connection connection, UUID player, HarborId cosmetic) throws SQLException;
}
