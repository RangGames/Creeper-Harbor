package wiki.creeper.harbor.core.playerlog;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.db.PlayerLogBuffer;
import wiki.creeper.harbor.common.db.PlayerLogBuffer.Entry;

class PlayerLogBufferTest {
    @TempDir Path dir;

    private static Entry row() {
        return new Entry(
                UUID.randomUUID(),
                UUID.randomUUID(),
                "chat",
                "chat",
                null,
                null,
                null,
                null,
                null,
                Instant.now(),
                null);
    }

    @Test
    void closeWaitsForOutstandingWriteAndDrainsTail() throws Exception {
        var started = new CountDownLatch(1);
        var release = new CompletableFuture<Void>();
        List<Entry> saved = new ArrayList<>();
        var buffer =
                new PlayerLogBuffer(
                        dir,
                        LoggerFactory.getLogger(PlayerLogBufferTest.class),
                        rows -> {
                            started.countDown();
                            release.join();
                            saved.addAll(rows);
                        });
        var first = row();
        var last = row();
        buffer.offer(first, 2);
        var running = CompletableFuture.runAsync(buffer::flush);
        try {
            assertTrue(started.await(5, TimeUnit.SECONDS));
            buffer.offer(last, 2);
            buffer.offer(row(), 2);
            var closing = CompletableFuture.runAsync(buffer::close);
            assertThrows(TimeoutException.class, () -> closing.get(1100, TimeUnit.MILLISECONDS));
            release.complete(null);
            closing.get(5, TimeUnit.SECONDS);
            running.join();
            buffer.offer(row(), 2);
            assertFalse(buffer.needsFlush());
            assertEquals(List.of(first, last), saved);
        } finally {
            release.complete(null);
        }
    }

    @Test
    void outageSpillsRowsAndRecoversDuringTheSameSession() throws Exception {
        List<Entry> saved = new ArrayList<>();
        var offline = new java.util.concurrent.atomic.AtomicBoolean(true);
        var buffer =
                new PlayerLogBuffer(
                        dir,
                        LoggerFactory.getLogger(PlayerLogBufferTest.class),
                        rows -> {
                            if (offline.get()) throw new java.sql.SQLException("test");
                            saved.addAll(rows);
                        });
        var first =
                wiki.creeper.harbor.common.chat.ChatChannel.PARTY.entry(
                        UUID.randomUUID(), "island", "party=test", "🐋");
        var last = row();
        assertTrue(buffer.offer(first, 1));
        assertThrows(CompletionException.class, buffer::flush);
        assertTrue(buffer.needsFlush());
        assertTrue(buffer.offer(last, 1));
        offline.set(false);
        buffer.flush();
        assertEquals(List.of(first, last), saved);
        assertFalse(buffer.needsFlush());
        try (var files = Files.list(dir)) {
            assertEquals(0, files.count());
        }
        buffer.close();
        assertFalse(buffer.offer(row(), 1));
    }

    @Test
    void damagedSnapshotStaysOnDiskAndDoesNotBlockNewLogs() throws Exception {
        var bad = Files.writeString(dir.resolve("broken.jsonl"), "{");
        List<Entry> saved = new ArrayList<>();
        var buffer =
                new PlayerLogBuffer(
                        dir, LoggerFactory.getLogger(PlayerLogBufferTest.class), saved::addAll);
        var entry = row();
        buffer.offer(entry, 1);
        buffer.flush();
        assertTrue(Files.exists(bad));
        assertEquals(List.of(entry), saved);
    }
}
