package wiki.creeper.harbor.boss.data;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class DungeonRepositoryTest {
    private static final UUID RUN = new UUID(1, 2);
    private static final UUID PLAYER = new UUID(3, 4);

    @Test
    void onlyTheWinningAbortRestoresTheOriginalMemberCounters() throws SQLException {
        var trace = new Trace();
        var c = trace.connection();
        assertTrue(DungeonRepository.endRun(c, RUN, "ABORTED", 25));
        assertFalse(DungeonRepository.endRun(c, RUN, "ABORTED", 27));
        assertEquals(3, trace.sql.size());
        assertTrue(trace.sql.getFirst().contains("AND state = 'RUNNING'"));
        assertEquals(Map.of(1, "ABORTED", 2, 25L, 3, RUN.toString()), trace.parameters.getFirst());
        String refund = trace.sql.get(1);
        assertTrue(refund.startsWith("UPDATE weekly_counter"));
        assertTrue(refund.contains("w.uuid = m.uuid AND w.season = m.season"));
        assertTrue(refund.contains("w.week = m.entry_week AND w.`key` = m.entry_key"));
        assertTrue(refund.contains("w.count = w.count - 1 WHERE m.run_id = ?"));
        assertTrue(refund.contains("m.entry_key <> '' AND m.rewarded = FALSE AND w.count > 0"));
        assertEquals(Map.of(1, RUN.toString()), trace.parameters.get(1));
        assertEquals(trace.sql.getFirst(), trace.sql.getLast());
    }

    @Test
    void refundFailureEscapesToTheTransactionOwnerForRollback() {
        var trace = new Trace();
        trace.rejectRefund = true;
        assertThrows(
                SQLException.class,
                () -> DungeonRepository.endRun(trace.connection(), RUN, "ABORTED", 0));
    }

    @Test
    void clearDoesNotRefundAndOnlyAnUnpaidMemberOfThatClearCanClaim() throws SQLException {
        var trace = new Trace();
        var c = trace.connection();
        assertTrue(DungeonRepository.endRun(c, RUN, "CLEARED", 113));
        assertFalse(DungeonRepository.endRun(c, RUN, "ABORTED", 0));
        assertEquals(2, trace.sql.size());
        assertTrue(DungeonRepository.markRewarded(c, RUN, PLAYER));
        assertFalse(DungeonRepository.markRewarded(c, RUN, PLAYER));
        String sql = trace.sql.getLast();
        assertTrue(sql.contains("JOIN dungeon_run r ON r.run_id = m.run_id"));
        assertTrue(sql.contains("m.rewarded = FALSE AND r.state = 'CLEARED'"));
        assertEquals(Map.of(1, RUN.toString(), 2, PLAYER.toString()), trace.parameters.getLast());
    }

    @Test
    void gameplayDefeatDoesNotRefund() throws SQLException {
        var trace = new Trace();
        assertTrue(DungeonRepository.endRun(trace.connection(), RUN, "FAILED", 140));
        assertEquals(1, trace.sql.size());
    }

    /**
     * Trace calls on a single connection and emulate the affected-row counts for duplicate writes.
     */
    private static final class Trace {
        private final List<String> sql = new ArrayList<>();
        private final List<Map<Integer, Object>> parameters = new ArrayList<>();
        private boolean closed;
        private boolean rewarded;
        private boolean rejectRefund;

        Connection connection() {
            return (Connection)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "prepareStatement" -> statement((String) args[0]);
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        method.getName());
                                    });
        }

        private PreparedStatement statement(String query) {
            Map<Integer, Object> bound = new HashMap<>();
            sql.add(query);
            parameters.add(bound);
            return (PreparedStatement)
                    Proxy.newProxyInstance(
                            getClass().getClassLoader(),
                            new Class<?>[] {PreparedStatement.class},
                            (proxy, method, args) ->
                                    switch (method.getName()) {
                                        case "setString", "setLong" -> {
                                            bound.put((Integer) args[0], args[1]);
                                            yield null;
                                        }
                                        case "executeUpdate" -> update(query);
                                        case "close" -> null;
                                        default ->
                                                throw new UnsupportedOperationException(
                                                        method.getName());
                                    });
        }

        private int update(String query) throws SQLException {
            if (query.startsWith("UPDATE dungeon_run")) {
                if (closed) return 0;
                closed = true;
            } else if (query.startsWith("UPDATE dungeon_member")) {
                if (rewarded) return 0;
                rewarded = true;
            } else if (query.startsWith("UPDATE weekly_counter")) {
                if (rejectRefund) throw new SQLException("refund unavailable");
            } else {
                throw new AssertionError(query);
            }
            return 1;
        }
    }
}
