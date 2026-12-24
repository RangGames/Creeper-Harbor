package wiki.creeper.harbor.core.api;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerWriter;

/** Snapshot module rules on main, then run the edit under an exclusive offline session. */
public interface OfflineAdmin {
    @Nullable Edit prepare(String[] args);

    interface Edit {
        String run(Connection c, UUID target, int season, LedgerWriter ledger) throws SQLException;
    }
}
