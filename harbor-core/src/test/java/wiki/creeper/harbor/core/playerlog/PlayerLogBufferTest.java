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
import wiki.creeper.harbor.core.playerlog.PlayerLogWriter.Entry;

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
                Instant.now());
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
