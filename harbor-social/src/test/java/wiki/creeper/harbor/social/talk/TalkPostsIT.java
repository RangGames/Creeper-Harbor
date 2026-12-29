package wiki.creeper.harbor.social.talk;

import static org.junit.jupiter.api.Assertions.*;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletionException;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.DatabaseConfig;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.playerlog.PlayerLogWriter;

@Testcontainers(disabledWithoutDocker = true)
class TalkPostsIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    static Database db;
    static PlayerLogWriter log;
    static TalkStore store;
    final UUID me = UUID.randomUUID(), other = UUID.randomUUID();
    final PlayerRef sender = new PlayerRef(me, "Sender");

    @BeforeAll
    static void start() {
        db =
                Database.connect(
                        new DatabaseConfig(
                                DB.getHost(),
                                DB.getMappedPort(3306),
                                DB.getDatabaseName(),
                                DB.getUsername(),
                                DB.getPassword(),
                                6,
                                "TalkIT"),
                        () -> false,
                        false);
        for (String m : List.of("common", "core", "social"))
            Migrations.migrate(db.dataSource(), m, TalkPostsIT.class.getClassLoader());
        log =
                new PlayerLogWriter(
                        db,
                        null,
                        "island",
                        () -> Balance.of(Map.of()),
                        null,
                        LoggerFactory.getLogger(TalkPostsIT.class));
        store = new TalkStore(db, log);
    }

    @AfterAll
    static void stop() {
        if (log != null) log.close();
        if (db != null) db.close();
    }

    @Test
    void eachPlayerPostHasOneChannelRowRegardlessOfAudienceSize() {
        long dm = store.dm(me, other).join();
        long open = store.open("대화방", me).join();
        long group = store.group("모임", List.of(me, other, UUID.randomUUID())).join();
        for (var room : Map.of(dm, "dm", open, "open", group, "group").entrySet()) {
            var post = store.postText(room.getKey(), sender, "돛을 올려요 🐋").join();
            assertTrue(post.members().contains(me));
            store.notice(room.getKey(), "notice").join();
            var rows = log.recent(me, "chat." + room.getValue(), 0, 10).join();
            assertEquals(1, rows.size());
            var row = rows.getFirst();
            assertEquals("island", row.server());
            assertTrue(
                    row.detail()
                            .contains("room=" + room.getKey() + " message=" + post.message().id()));
            assertTrue(row.detail().endsWith("text=돛을 올려요 🐋"));
            assertEquals(room.getKey() == dm, row.detail().contains("to=" + other));
        }
        assertEquals(3, log.recent(me, "chat", 0, 10).join().size());
        assertTrue(log.recent(other, "chat", 0, 10).join().isEmpty());
    }

    @Test
    void membershipBlockAndLogFailureAreCheckedInsideTheTransaction() throws Exception {
        long dm = store.dm(me, other).join();
        assertThrows(
                CompletionException.class,
                () -> store.postText(dm, new PlayerRef(UUID.randomUUID(), "Other"), "x").join());
        assertThrows(
                SQLException.class,
                () ->
                        db.txVoid(
                                c -> {
                                    TalkPosts.send(c, log, dm, sender, "rollback");
                                    throw new SQLException("test rollback");
                                }));
        db.txVoid(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "INSERT INTO social_block(owner,target) VALUES(?,?)")) {
                        ps.setObject(1, other);
                        ps.setObject(2, me);
                        ps.executeUpdate();
                    }
                });
        assertThrows(CompletionException.class, () -> store.postText(dm, sender, "blocked").join());
        assertTrue(store.messages(dm, me, 0, 10).join().isEmpty());
        assertTrue(log.recent(me, "chat", 0, 10).join().isEmpty());
    }

    @Test
    void throwingAndAnsweringDoesNotLogTheSameLetterTwice() {
        var bottles = new BottleStore(db, log);
        var day = LocalDate.of(2026, 1, 1);
        long id = bottles.throwBottle(me, "편지", day).join();
        assertTrue(id > 0);
        assertEquals(0L, bottles.throwBottle(me, "두 번째", day).join());
        assertTrue(bottles.claimBottle(id, other, day, Set.of()).join().isPresent());
        long room = bottles.answerBottle(id, other).join().orElseThrow();
        store.postText(room, new PlayerRef(other, "Other"), "답장").join();
        var rows = log.recent(me, "chat.bottle", 0, 10).join();
        assertEquals(1, rows.size());
        assertEquals("bottle=" + id + " text=편지", rows.getFirst().detail());
        assertEquals(1, log.recent(other, "chat.bottle", 0, 10).join().size());
    }
}
