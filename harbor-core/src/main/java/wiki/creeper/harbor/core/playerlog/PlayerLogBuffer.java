package wiki.creeper.harbor.core.playerlog;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import java.util.concurrent.atomic.AtomicLong;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.playerlog.PlayerLogWriter.Entry;

/** One consumer. Producers never wait for SQL or disk, including during a retry. */
final class PlayerLogBuffer {
    interface Sink {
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

    PlayerLogBuffer(Path directory, Logger log, Sink sink) {
        this.directory = directory;
        this.log = log;
        this.sink = sink;
    }

    void offer(Entry row, int limit) {
        synchronized (pending) {
            if (closed) return;
            if (pending.size() >= Math.max(1, limit)) {
                dropped.incrementAndGet();
                return;
            }
            pending.addLast(row);
        }
    }

    boolean needsFlush() {
        synchronized (pending) {
            return recovering || !pending.isEmpty() || dropped.get() > 0;
        }
    }

    // Serialize queries and shutdown with the timer. Only remove committed entries.
    synchronized void flush() {
        long lost = dropped.getAndSet(0);
        if (lost > 0) log.warn("player_log 대기열이 가득 차 {}건을 버렸습니다", lost);
        try {
            if (recovering) {
                try {
                    recover();
                } catch (IOException ex) {
                    log.error("player_log 복구 폴더 확인 실패, 다음 기동 때 재시도합니다", ex);
                }
                recovering = false;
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
            throw new CompletionException(ex);
        }
    }

    void close() {
        synchronized (pending) {
            closed = true;
        }
        try {
            flush();
        } catch (CompletionException failure) {
            saveRemaining();
        }
    }

    // On an outage at shutdown, keep separate snapshots across consecutive failed restarts.
    private synchronized void saveRemaining() {
        if (pending.isEmpty()) return;
        try {
            Files.createDirectories(directory);
            String id = System.currentTimeMillis() + "-" + UUID.randomUUID();
            Path temp = directory.resolve(id + ".tmp");
            try (var writer = Files.newBufferedWriter(temp)) {
                for (Entry row : pending) {
                    writer.write(Json.GSON.toJson(row));
                    writer.newLine();
                }
            }
            Files.move(temp, directory.resolve(id + ".jsonl"), StandardCopyOption.ATOMIC_MOVE);
            log.warn("player_log 미전송 {}건을 재시작 복구용으로 보관했습니다", pending.size());
            pending.clear();
        } catch (IOException | RuntimeException ex) {
            log.error("player_log 미전송 {}건 보관 실패", pending.size(), ex);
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
