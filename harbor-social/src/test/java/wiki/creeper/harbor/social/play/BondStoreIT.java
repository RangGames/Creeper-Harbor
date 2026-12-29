package wiki.creeper.harbor.social.play;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.social.play.BondLedger.*;

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.*;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.DatabaseConfig;
import wiki.creeper.harbor.social.Pair;

@Testcontainers(disabledWithoutDocker = true)
class BondStoreIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    static Database database;
    static final int DAY = 20250;
    final UUID a = UUID.randomUUID(), b = UUID.randomUUID(), other = UUID.randomUUID();

    @BeforeAll
    static void open() throws Exception {
        database =
                Database.connect(
                        new DatabaseConfig(
                                DB.getHost(),
                                DB.getMappedPort(3306),
                                DB.getDatabaseName(),
                                DB.getUsername(),
                                DB.getPassword(),
                                8,
                                "BondIT"),
                        () -> false,
                        false);
        try (var c =
                        DriverManager.getConnection(
                                DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                var p = c.createStatement()) {
            p.execute("CREATE TABLE players(uuid UUID PRIMARY KEY,name VARCHAR(20) NOT NULL)");
            for (String file :
                    List.of(
                            "src/main/resources/db/migration/social/V1__social.sql",
                            "../harbor-season/src/main/resources/db/migration/season/V1__season.sql",
                            "src/main/resources/db/migration/social/V9__companions.sql")) {
                for (String sql :
                        Files.readString(Path.of(file))
                                .replaceAll("(?m)^--.*$", "")
                                .split(";", -1)) {
                    String q = sql.strip();
                    if (!q.isEmpty()
                            && (file.contains("V9__")
                                    || q.startsWith("CREATE TABLE social_friend (")
                                    || q.startsWith("CREATE TABLE social_block (")
                                    || q.startsWith("CREATE TABLE titles ("))) p.execute(q);
                }
            }
        }
    }

    @AfterAll
    static void close() {
        database.close();
    }

    @BeforeEach
    void players() throws SQLException {
        database.txVoid(
                c -> {
                    for (UUID player : List.of(a, b, other))
                        write(
                                c,
                                "INSERT INTO players VALUES(?,?)",
                                player,
                                player.toString().substring(0, 7));
                });
    }

    @Test
    void chooseTwoAcrossConcurrentSessions() {
        List<CompletableFuture<Outcome>> tasks = new ArrayList<>();
        for (int i = 1; i <= 5; i++) {
            int slot = i;
            tasks.add(database.async(c -> select(c, a, DAY, slot)));
        }
        CompletableFuture.allOf(tasks.toArray(CompletableFuture[]::new)).join();
        assertEquals(
                2,
                tasks.stream()
                        .filter(t -> t.join().lines().getFirst().key().equals("selected"))
                        .count());
    }

    @Test
    void priorCreditLateSelectionAndMailRetry() throws SQLException {
        database.txVoid(
                c -> {
                    credit(c, a, b, "식사", "회", DAY, 100);
                    assertEquals(1, select(c, a, DAY, 2).prizes().size());
                    assertTrue(select(c, a, DAY, 2).prizes().isEmpty());
                    assertTrue(select(c, a, DAY + 1, 2).prizes().isEmpty());
                    assertEquals(
                            1,
                            value(
                                    c,
                                    "SELECT progress FROM social_companion_quest WHERE uuid=? AND day_id=? AND chosen",
                                    a,
                                    DAY));
                    assertEquals(
                            0,
                            value(
                                    c,
                                    "SELECT progress FROM social_companion_quest WHERE uuid=? AND day_id=? AND chosen",
                                    a,
                                    DAY + 1));
                });
        var item = database.tx(c -> pending(c, a)).getFirst();
        assertThrows(
                SQLException.class,
                () ->
                        database.tx(
                                c ->
                                        deliver(
                                                c,
                                                item,
                                                tx -> {
                                                    throw new SQLException("Mail unavailable");
                                                })));
        database.txVoid(
                c -> {
                    assertTrue(deliver(c, item, tx -> {}));
                    assertFalse(deliver(c, item, tx -> fail()));
                    assertTrue(pending(c, a).isEmpty());
                });
    }

    @Test
    void hostOnlyPaidOnceAndEqualOpportunityForAllParticipants() throws SQLException {
        String detail = UUID.randomUUID() + "|농어";
        database.txVoid(
                c -> {
                    credit(c, a, b, "협동낚시", detail, DAY, 100);
                    credit(c, a, other, "협동낚시", detail, DAY, 100);
                    credit(c, b, a, "협동낚시", detail, DAY, 100);
                    for (UUID player : List.of(a, b, other))
                        assertEquals(1, pending(c, player).size());
                    for (int i = 0; i < 5; i++)
                        credit(c, a, b, "협동낚시", UUID.randomUUID() + "|농어", DAY, 101 + i);
                    assertEquals(3, pending(c, a).size());
                    assertEquals(3, pending(c, b).size());
                    assertEquals(
                            2,
                            value(
                                    c,
                                    "SELECT COUNT(*) FROM social_bond_memory WHERE catch_id=?",
                                    UUID.fromString(detail.substring(0, 36))));
                });
    }

    @Test
    void blocksOptOutAndMilestones() throws SQLException {
        Pair pair = Pair.of(a, b);
        database.txVoid(
                c -> {
                    write(c, "INSERT INTO social_block(owner,target) VALUES(?,?)", b, a);
                    credit(c, a, b, "식사", "회", DAY, 100);
                    assertEquals(0, points(c, pair));
                    write(c, "DELETE FROM social_block WHERE owner=?", b);
                    write(c, "INSERT INTO social_companion_optout VALUES(?)", b);
                    credit(c, a, b, "식사", "회", DAY, 100);
                    assertEquals(0, points(c, pair));
                    write(c, "DELETE FROM social_companion_optout WHERE uuid=?", b);
                    write(
                            c,
                            "INSERT INTO social_friend(a,b,points) VALUES(?,?,299)",
                            pair.a(),
                            pair.b());
                    for (int i = 0; i < 30; i++) credit(c, a, b, "낚시", "농어", DAY, 100 + i);
                    assertEquals(319, points(c, pair));
                    assertEquals(5, level(points(c, pair)));
                    assertEquals(1, pending(c, b).size());
                    assertEquals(1, value(c, "SELECT COUNT(*) FROM titles WHERE uuid=?", a));
                    credit(c, b, a, "낚시", "농어", DAY + 1, 300);
                    assertEquals(320, points(c, pair));
                });
    }
}
