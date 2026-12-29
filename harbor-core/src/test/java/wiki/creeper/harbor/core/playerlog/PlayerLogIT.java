package wiki.creeper.harbor.core.playerlog;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.io.TempDir;
import org.slf4j.LoggerFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;

@Testcontainers(disabledWithoutDocker = true)
class PlayerLogIT {
    @Container static final MariaDBContainer SQL = new MariaDBContainer("mariadb:11.4");
    static Database db;
    @TempDir Path dir;
    final UUID id = UUID.randomUUID();

    @BeforeAll
    static void setup() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(SQL.getJdbcUrl());
        config.setUsername(SQL.getUsername());
        config.setPassword(SQL.getPassword());
        config.addDataSourceProperty("useServerPrepStmts", "true");
        db = Database.wrap(new HikariDataSource(config));
        for (String module : java.util.List.of("common", "core"))
            Migrations.migrate(db.dataSource(), module, PlayerLogIT.class.getClassLoader());
    }

    @AfterAll
    static void shutdown() {
        if (db != null) db.close();
    }

    PlayerLogWriter writer(int limit) {
        Balance balance = Balance.of(Map.of("player_log.max_pending", Integer.toString(limit)));
        return new PlayerLogWriter(
                db,
                null,
                "play",
                () -> balance,
                null,
                LoggerFactory.getLogger(PlayerLogIT.class),
                dir);
    }

    @Test
    void rollbackRetryAndReplayAfterShutdown() throws Exception {
        var writer = writer(1100);
        db.txVoid(
                c -> {
                    try (var s = c.createStatement()) {
                        s.execute(
                                "CREATE TRIGGER reject_log BEFORE INSERT ON player_log FOR EACH ROW BEGIN IF NEW.detail='244' THEN SIGNAL SQLSTATE '45000'; END IF; END");
                    }
                });
        for (int i = 0; i < 1001; i++) writer.record(id, "chat", "chat", Integer.toString(i), null);
        try {
            assertThrows(
                    ExecutionException.class,
                    () -> writer.recent(id, null, 0, 2).get(10, TimeUnit.SECONDS));
            writer.close();
            assertEquals(0, count());
        } finally {
            db.txVoid(
                    c -> {
                        try (var s = c.createStatement()) {
                            s.execute("DROP TRIGGER reject_log");
                        }
                    });
        }
        Path file;
        try (var paths = Files.walk(dir)) {
            file = paths.filter(Files::isRegularFile).findFirst().orElseThrow();
        }
        byte[] snapshot = Files.readAllBytes(file);
        var recovered = writer(100);
        assertEquals("1000", recovered.recent(id, null, 0, 1).join().getFirst().detail());
        assertEquals(1001, count());
        assertFalse(Files.exists(file));
        Files.write(file, snapshot);
        writer(100).close();
        assertEquals(1001, count());
        assertFalse(Files.exists(file));
    }

    int count() throws Exception {
        return db.tx(
                c -> {
                    try (var ps =
                            c.prepareStatement("SELECT COUNT(*) FROM player_log WHERE uuid=?")) {
                        ps.setObject(1, id);
                        try (var rs = ps.executeQuery()) {
                            rs.next();
                            return rs.getInt(1);
                        }
                    }
                });
    }

    @Test
    void committedChatIsSearchableByChannelAndDisabledChatIsSkipped() throws Exception {
        var log = writer(100);
        var type = wiki.creeper.harbor.common.chat.ChatChannel.FLEET;
        db.txVoid(c -> log.chatInTx(c, id, type, "fleet=123", "테스트 🦈"));
        log.record(id, "chat", "chat.server", "other", null);
        assertEquals(2, log.recent(id, "chat", 0, 10).join().size());
        var fleet = log.recent(id, type.action(), 0, 10).join();
        assertEquals(1, fleet.size());
        assertEquals("fleet=123 text=테스트 🦈", fleet.getFirst().detail());
        assertEquals(
                1,
                log.find("테스트", type.action(), Instant.now().minusSeconds(30), 10).join().size());
        log.close();
        var disabled =
                new PlayerLogWriter(
                        db,
                        null,
                        "play",
                        () -> Balance.of(Map.of("player_log.chat", "false")),
                        null,
                        LoggerFactory.getLogger(PlayerLogIT.class),
                        dir);
        db.txVoid(c -> disabled.chatInTx(c, id, type, "fleet=123", "비공개"));
        disabled.record(id, "chat", "chat.server", "비공개", null);
        disabled.close();
        assertEquals(2, count());
    }

    @Test
    void concurrentBoundAndReadBarrier() throws Exception {
        var writer = writer(2000);
        try (var pool = Executors.newFixedThreadPool(8)) {
            for (int i = 0; i < 8; i++) {
                var _ =
                        pool.submit(
                                () -> {
                                    for (int j = 0; j < 1000; j++)
                                        writer.record(id, "chat", "chat", "같은 말", null);
                                });
            }
        }
        assertEquals(2000, writer.recent(id, "chat", 0, 3000).join().size());
        writer.record(id, "item", "item", "50%_!🦈", null);
        assertEquals(
                id,
                writer.find("50%_!", "item", Instant.now().minusSeconds(120), 10)
                        .join()
                        .getFirst()
                        .uuid());
        writer.close();
        assertEquals(2001, count());
    }

    @Test
    void nearOnlyMatchesLocalServerEvenWithIdenticalWorldNames() throws Exception {
        db.txVoid(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO player_log(event_id,uuid,server,category,action,world,x,y,z) VALUES (UUID(),?,?,'block','place','world',1,2,3)")) {
                        for (String server : java.util.List.of("lobby", "play")) {
                            ps.setObject(1, id);
                            ps.setString(2, server);
                            ps.executeUpdate();
                        }
                    }
                });
        var results =
                writer(10).near("world", 1, 2, 3, 0, Instant.now().minusSeconds(120), 10).join();
        assertEquals(1, results.size());
        assertEquals("play", results.getFirst().server());
        assertTrue(results.getFirst().at().isAfter(Instant.now().minusSeconds(120)));
    }

    @Test
    void legacyTimestampIsStillSearchable() throws Exception {
        Instant now = Instant.ofEpochMilli(System.currentTimeMillis());
        db.txVoid(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO player_log(uuid,server,category,action,detail,created_at) VALUES (?,'play','chat','chat','legacy',?)")) {
                        ps.setObject(1, id);
                        ps.setTimestamp(2, java.sql.Timestamp.from(now));
                        ps.executeUpdate();
                    }
                });
        var result = writer(10).find("legacy", null, now.minusSeconds(2), 10).join();
        assertEquals(now, result.getFirst().at());
    }
}
