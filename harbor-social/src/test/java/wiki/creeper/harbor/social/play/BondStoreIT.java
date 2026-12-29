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
                                    || q.startsWith("CREATE TABLE social_friend_request (")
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

    @Test
    void fullCrewReplaysSameLandingWhileDiningAndChoosing() throws SQLException {
        UUID fourth = UUID.randomUUID();
        var crew = List.of(a, b, other, fourth);
        database.txVoid(
                c -> {
                    write(c, "INSERT INTO players VALUES(?,?)", fourth, "four");
                    for (UUID id : crew) select(c, id, DAY, 3);
                });
        var event = new TeamHaul(a, "농어", 24, 5000, 15000);
        for (UUID id : crew.subList(1, 4)) assertTrue(event.join(id, 100));
        assertFalse(event.join(UUID.randomUUID(), 100));
        assertTrue(event.start(a, 101));
        for (int stage = 1; stage <= 3; stage++) {
            for (UUID id : crew) {
                var result = event.move(id, event.token, stage, event.target(id), 102);
                assertEquals(
                        !id.equals(fourth)
                                ? TeamHaul.Result.READY
                                : stage == 3 ? TeamHaul.Result.LANDED : TeamHaul.Result.NEXT,
                        result);
            }
        }
        var table = new TableSeats(b, null, 9000, 3);
        var work = new ArrayList<CompletableFuture<?>>();
        for (UUID id : crew) {
            work.add(database.async(c -> haul(c, crew, event.token + "|농어", DAY, 103)));
            work.add(database.async(c -> select(c, id, DAY, 2)));
            if (!id.equals(b)) {
                assertTrue(table.begin(id, 104));
                assertFalse(table.begin(b, 104));
                table.finish(id, true);
                assertFalse(table.begin(id, 105));
                work.add(database.async(c -> credit(c, b, id, "식사", "회", DAY, 105)));
            }
        }
        CompletableFuture.allOf(work.toArray(CompletableFuture[]::new)).join();
        assertEquals(0, table.remaining());
        database.txVoid(
                c -> {
                    assertEquals(
                            6,
                            value(
                                    c,
                                    "SELECT COUNT(*) FROM social_bond_memory WHERE catch_id=?",
                                    UUID.fromString(event.token)));
                    for (UUID id : crew) {
                        assertEquals(3, pending(c, id).size());
                        for (UUID peer : crew)
                            if (!id.equals(peer))
                                assertEquals(
                                        id.equals(b) || peer.equals(b) ? 9 : 5,
                                        points(c, Pair.of(id, peer)));
                    }
                    write(c, "INSERT INTO social_block(owner,target) VALUES(?,?)", other, fourth);
                    assertTrue(haul(c, crew, UUID.randomUUID() + "|농어", DAY, 106).isEmpty());
                    assertEquals(5, points(c, Pair.of(a, other)));
                });
    }

    @Test
    void twoAnglersFinishTogetherAndCannotCarryProgressToNewPartner() throws SQLException {
        var session = new Pairing();
        session.enqueue(a, 0);
        session.enqueue(b, 0);
        assertEquals(b, session.match(a, 1, (x, y) -> true));
        database.txVoid(
                c -> {
                    select(c, a, DAY, 1);
                    select(c, b, DAY, 1);
                    for (int i = 0; i < 10; i++)
                        for (UUID id : List.of(a, b))
                            for (var fish : session.catches(id, "농어", 1000L * i + 2))
                                credit(
                                        c,
                                        fish.actor(),
                                        Objects.requireNonNull(session.partner(fish.actor())),
                                        "낚시",
                                        fish.species(),
                                        DAY,
                                        1000L * i + 2);
                    assertEquals(1, pending(c, a).size());
                    assertEquals(1, pending(c, b).size());
                    assertEquals(20, points(c, Pair.of(a, b)));
                });
        session.clear(b);
        session.enqueue(a, 12000);
        session.enqueue(other, 12000);
        assertEquals(other, session.match(a, 12001, (x, y) -> true));
        assertTrue(session.catches(other, "농어", 12002).isEmpty());
    }

    @Test
    void existingBondAppearsOnBothFriendLists() throws SQLException {
        database.txVoid(c -> credit(c, a, b, "식사", "회", DAY, 100));
        var friends = new wiki.creeper.harbor.social.friend.FriendStore(database);
        friends.handshake(b, a, 50).join();
        for (UUID id : List.of(a, b))
            assertEquals(4, friends.friends(id).join().getFirst().points());
    }
}
