package wiki.creeper.harbor.common.db;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.util.Json;

/** One consumer. Producers never wait for SQL or disk, including during a retry. */
public final class PlayerLogBuffer {
    /** One buffered row. */
    public record Entry(
            UUID eventId,
            UUID uuid,
            String category,
            String action,
            @Nullable String detail,
            @Nullable String world,
            @Nullable Integer x,
            @Nullable Integer y,
            @Nullable Integer z,
            Instant at,
            @Nullable String server) {}

    /** Older recovery files have no origin server. Use the local server for those rows. */
    public static void write(Connection c, String serverId, List<Entry> batch) throws SQLException {
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO player_log (uuid, server, category, action, detail, world, x, y, z, created_at,event_id)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, FROM_UNIXTIME(? / 1000.0), ?) ON DUPLICATE KEY UPDATE event_id=VALUES(event_id)")) {
            for (Entry e : batch) {
                ps.setObject(1, e.uuid());
                ps.setString(2, e.server() == null ? serverId : e.server());
                ps.setString(3, e.category());
                ps.setString(4, e.action());
                ps.setString(5, e.detail());
                ps.setString(6, e.world());
                setInt(ps, 7, e.x());
                setInt(ps, 8, e.y());
                setInt(ps, 9, e.z());
                ps.setLong(10, e.at().toEpochMilli());
                ps.setObject(11, e.eventId());
                ps.addBatch();
            }
            ps.executeBatch();
        }
    }

    private static void setInt(PreparedStatement ps, int index, @Nullable Integer value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    public interface Sink {
        void write(List<Entry> rows) throws SQLException;
    }

    private static final int BATCH = 500;
    private final ArrayDeque<Entry> pending = new ArrayDeque<>();
    private final AtomicLong dropped = new AtomicLong();
    private final Path directory;
    private final Logger log;
    private final Sink sink;
    private volatile boolean recovering = true;
    private boolean closed;
    private int failures;

    public PlayerLogBuffer(Path directory, Logger log, Sink sink) {
        this.directory = directory;
        this.log = log;
        this.sink = sink;
    }

    public boolean offer(Entry row, int limit) {
        synchronized (pending) {
            if (closed) return false;
            if (pending.size() >= Math.max(1, limit)) {
                dropped.incrementAndGet();
                return false;
            }
            pending.addLast(row);
            return true;
        }
    }

    public boolean needsFlush() {
        synchronized (pending) {
            return recovering || !pending.isEmpty() || dropped.get() > 0;
        }
    }

    // Serialize queries and shutdown with the timer. Only remove committed entries.
    public synchronized void flush() {
        long lost = dropped.getAndSet(0);
        if (lost > 0) log.warn("player_log 대기열이 가득 차 {}건을 버렸습니다", lost);
        try {
            if (recovering) {
                try {
                    recover();
                    recovering = false;
                } catch (IOException ex) {
                    log.error("player_log 복구 폴더 확인 실패, 다음 저장 때 재시도합니다", ex);
                }
            }
            int left;
            synchronized (pending) {
                left = pending.size();
            }
            while (left > 0) {
                int count = Math.min(BATCH, left);
                List<Entry> batch = new ArrayList<>(count);
                synchronized (pending) {
                    var it = pending.iterator();
                    for (int i = 0; i < count; i++) batch.add(it.next());
                }
                sink.write(batch);
                synchronized (pending) {
                    for (int i = 0; i < count; i++) pending.removeFirst();
                }
                left -= count;
            }
            if (failures > 0) log.info("player_log 저장 재개 (실패 {}회)", failures);
            failures = 0;
        } catch (SQLException | RuntimeException ex) {
            if (++failures == 1 || failures % 20 == 0) {
                log.warn(
                        "player_log 저장 실패 {}회, 재시도 예정 ({})",
                        failures,
                        ex instanceof SQLException sql
                                ? "SQL " + sql.getSQLState() + "/" + sql.getErrorCode()
                                : ex.getClass().getSimpleName());
            }
            // Keep admitting new rows during an outage. Never hold the producer lock for disk I/O.
            saveRemaining();
            throw new CompletionException(ex);
        }
    }

    public void close() {
        synchronized (pending) {
            closed = true;
        }
        try {
            flush();
        } catch (CompletionException failure) {
            saveRemaining();
        }
    }

    // Retain event IDs across failed batches, ambiguous commits and restarts.
    private synchronized void saveRemaining() {
        List<Entry> snapshot;
        synchronized (pending) {
            if (pending.isEmpty()) return;
            snapshot = List.copyOf(pending);
        }
        try {
            Files.createDirectories(directory);
            String id = System.currentTimeMillis() + "-" + UUID.randomUUID();
            Path temp = Files.createTempFile(directory, id, ".tmp");
            try (var writer = Files.newBufferedWriter(temp)) {
                for (Entry row : snapshot) {
                    writer.write(Json.GSON.toJson(row));
                    writer.newLine();
                }
            }
            Files.move(temp, directory.resolve(id + ".jsonl"), StandardCopyOption.ATOMIC_MOVE);
            recovering = true;
            synchronized (pending) {
                for (int i = 0; i < snapshot.size(); i++) pending.removeFirst();
            }
            if (failures <= 1 || failures % 20 == 0)
                log.warn("player_log 미전송 {}건을 재시도용으로 보관했습니다", snapshot.size());
        } catch (IOException | RuntimeException ex) {
            log.error("player_log 미전송 {}건 보관 실패", snapshot.size(), ex);
        }
    }

    private void recover() throws IOException, SQLException {
        if (Files.notExists(directory)) return;
        try (var paths = Files.list(directory)) {
            for (Path file : paths.filter(p -> p.toString().endsWith(".jsonl")).sorted().toList()) {
                try {
                    replay(file);
                } catch (IOException | com.google.gson.JsonParseException ex) {
                    log.error("player_log 복구 파일 처리 실패, 원본 유지 ({})", file.getFileName());
                }
            }
        }
    }

    private void replay(Path file) throws IOException, SQLException {
        List<Entry> rows = new ArrayList<>(BATCH);
        int count = 0;
        try (var reader = Files.newBufferedReader(file)) {
            String line;
            while ((line = reader.readLine()) != null) {
                Entry row = Json.GSON.fromJson(line, Entry.class);
                if (row == null || row.eventId() == null)
                    throw new IOException("Invalid log snapshot");
                rows.add(row);
                count++;
                if (rows.size() == BATCH) {
                    sink.write(rows);
                    rows.clear();
                }
            }
            if (!rows.isEmpty()) sink.write(rows);
        }
        Files.delete(file);
        log.info("player_log 미전송 {}건 복구 완료", count);
    }
}
