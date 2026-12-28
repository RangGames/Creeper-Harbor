package wiki.creeper.harbor.core.inventory;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.lang.reflect.Proxy;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.InventoryLink;

final class InventoryLinksTest {
    private record Storage(UUID owner, String storageKey, SqlConsumer capture)
            implements InventoryLink {}

    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final InventorySync.Links links = new InventorySync.Links();
    private final List<String> writes = new ArrayList<>();

    private final Connection tx =
            (Connection)
                    Proxy.newProxyInstance(
                            Connection.class.getClassLoader(),
                            new Class<?>[] {Connection.class},
                            (_, method, _) -> {
                                throw new AssertionError(method);
                            });

    private Storage hold(UUID owner, String key, String value) {
        return new Storage(
                owner,
                key,
                c -> {
                    assertSame(tx, c);
                    writes.add(value);
                });
    }

    @Test
    void sameOwnerMultipleShipsAndMailFollowTheSameSnapshot() throws SQLException {
        links.capture(first, hold(first, "ship:1", "old"));
        links.capture(first, hold(first, "ship:2", "other"));
        var previous = Objects.requireNonNull(links.receipt(first, null));
        links.capture(first, hold(first, "ship:1", "latest"));
        var leaving = Objects.requireNonNull(links.receipt(first, c -> writes.add("mail")));
        links.forget(first);
        assertNull(links.receipt(first, null));
        previous.accept(tx);
        leaving.accept(tx);
        assertEquals(List.of("old", "other", "latest", "other", "mail"), writes);
    }

    @Test
    void onlyTheOwnerCanStageTheWrite() throws SQLException {
        links.capture(second, hold(first, "ship:1", "foreign"));
        assertNull(links.receipt(second, null));
        links.capture(first, hold(first, "ship:1", "owned"));
        links.capture(second, hold(second, "ship:1", "second"));
        links.forget(first);
        Objects.requireNonNull(links.receipt(second, null)).accept(tx);
        assertEquals(List.of("second"), writes);
    }

    @Test
    void aTransientReadRetriesOnceAndPersistentFailureKeepsBothCauses() {
        var reads = new AtomicInteger();
        String value =
                InventorySync.snapshot(
                        () -> {
                            if (reads.incrementAndGet() == 1)
                                throw new IllegalStateException("busy");
                            return "latest";
                        });
        assertEquals("latest", value);
        assertEquals(2, reads.get());
        var error =
                assertThrows(
                        IllegalStateException.class,
                        () ->
                                InventorySync.snapshot(
                                        () -> {
                                            throw new IllegalStateException(
                                                    "failed " + reads.incrementAndGet());
                                        }));
        assertEquals("failed 4", error.getMessage());
        assertEquals("failed 3", error.getSuppressed()[0].getMessage());
        assertEquals(4, reads.get());
    }

    @Test
    void failedCloseNeverPairsNewInventoryWithOldCargo() throws SQLException {
        links.capture(first, hold(first, "ship:1", "old"));
        var prior = Objects.requireNonNull(links.receipt(first, null));
        var broken = new AtomicBoolean(true);
        InventoryLink latest =
                new InventoryLink() {
                    @Override
                    public UUID owner() {
                        return first;
                    }

                    @Override
                    public String storageKey() {
                        return "ship:1";
                    }

                    @Override
                    public SqlConsumer capture() {
                        if (broken.get()) throw new IllegalStateException("serializer busy");
                        return c -> writes.add("latest");
                    }
                };
        assertThrows(IllegalStateException.class, () -> links.capture(first, latest));
        org.junit.jupiter.api.Assertions.assertTrue(links.pending(first, "ship:1"));
        org.junit.jupiter.api.Assertions.assertFalse(links.pending(second, "ship:1"));
        assertThrows(
                IllegalStateException.class, () -> links.receipt(first, c -> writes.add("mail")));
        prior.accept(tx);
        assertEquals(List.of("old"), writes);
        broken.set(false);
        var next = Objects.requireNonNull(links.receipt(first, c -> writes.add("mail")));
        org.junit.jupiter.api.Assertions.assertFalse(links.pending(first, "ship:1"));
        broken.set(true);
        next.accept(tx);
        assertEquals(List.of("old", "latest", "mail"), writes);
        Objects.requireNonNull(links.receipt(first, null)).accept(tx);
        assertEquals(List.of("old", "latest", "mail", "latest"), writes);
    }

    @Test
    void cargoFailureAbortsTheReceiptAndAFreshSaveCanRetry() throws SQLException {
        links.capture(
                first,
                new Storage(
                        first,
                        "ship:1",
                        _ -> {
                            throw new SQLException("rejected");
                        }));
        var save = Objects.requireNonNull(links.receipt(first, c -> writes.add("mail")));
        assertThrows(SQLException.class, () -> save.accept(tx));
        assertEquals(List.of(), writes);
        links.capture(first, hold(first, "ship:1", "retry"));
        Objects.requireNonNull(links.receipt(first, c -> writes.add("mail"))).accept(tx);
        assertEquals(List.of("retry", "mail"), writes);
    }
}
