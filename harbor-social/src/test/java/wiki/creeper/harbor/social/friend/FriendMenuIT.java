package wiki.creeper.harbor.social.friend;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.DatabaseConfig;
import wiki.creeper.harbor.social.pop.PopStore;

@Testcontainers(disabledWithoutDocker = true)
class FriendMenuIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static Database database;

    private final UUID sender = UUID.randomUUID();
    private final UUID viewer = UUID.randomUUID();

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
                                4,
                                "SocialMenuIT"),
                        () -> false,
                        false);
        try (var connection =
                        java.sql.DriverManager.getConnection(
                                DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
                var statement = connection.createStatement()) {
            statement.execute(
                    "CREATE TABLE players(uuid UUID PRIMARY KEY, name VARCHAR(20) NOT NULL)");
            for (String file : List.of("V1__social.sql", "V9__companions.sql")) {
                var sql = Files.readString(Path.of("src/main/resources/db/migration/social", file));
                for (String fragment : sql.replaceAll("(?m)^--.*$", "").split(";", -1)) {
                    var q = fragment.strip();
                    if (q.startsWith("CREATE TABLE social_friend_request (")
                            || q.startsWith("CREATE TABLE social_friend (")
                            || q.startsWith("CREATE TABLE social_block (")
                            || q.startsWith("CREATE TABLE social_profile (")
                            || q.startsWith("CREATE TABLE social_bond (")
                            || q.startsWith("CREATE TABLE social_fan (")) statement.execute(q);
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
                    try (var ps = c.prepareStatement("INSERT INTO players VALUES (?,?)")) {
                        for (var id : List.of(sender, viewer)) {
                            ps.setObject(1, id);
                            ps.setString(2, id.toString().substring(0, 7));
                            ps.executeUpdate();
                        }
                    }
                });
    }

    @Test
    void incomingActionsCannotConsumeAReplacementRequest() throws SQLException {
        var friends = new FriendStore(database);
        assertEquals(FriendStore.RequestResult.SENT, friends.request(sender, viewer, 10).join());
        var old = friends.incoming(viewer).join().getFirst();
        assertEquals(sender, old.player().uuid());
        // Advance the stored timestamp deterministically, even on a fast database.
        database.txVoid(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE social_friend_request SET created_at=created_at + INTERVAL 1 SECOND"
                                            + " WHERE sender=? AND target=?")) {
                        ps.setObject(1, sender);
                        ps.setObject(2, viewer);
                        assertEquals(1, ps.executeUpdate());
                    }
                });
        assertEquals(
                FriendStore.AcceptResult.NO_REQUEST,
                friends.accept(viewer, sender, 10, old.createdAt()).join());
        assertFalse(friends.deny(viewer, sender, old.createdAt()).join());
        var fresh = friends.incoming(viewer).join().getFirst();
        assertNotEquals(old.createdAt(), fresh.createdAt());
        assertEquals(
                FriendStore.AcceptResult.OK,
                friends.accept(viewer, sender, 10, fresh.createdAt()).join());
        assertTrue(friends.incoming(viewer).join().isEmpty());
        assertTrue(friends.friendIds(viewer).join().contains(sender));
    }

    @Test
    void removeAndUnblockRequireTheDisplayedRelationship() {
        var friends = new FriendStore(database);
        assertEquals(
                FriendStore.RequestResult.BECAME_FRIENDS,
                friends.handshake(viewer, sender, 10).join());
        var friend = friends.friends(viewer).join().getFirst();
        assertFalse(friends.remove(viewer, sender, friend.since().minusSeconds(1)).join());
        assertTrue(friends.remove(viewer, sender, friend.since()).join());
        assertFalse(friends.block(viewer, sender).join());
        var block = friends.blocked(viewer).join().getFirst();
        assertFalse(friends.unblock(viewer, sender, block.createdAt().minusSeconds(1)).join());
        assertTrue(friends.blockedEither(sender, viewer).join());
        assertTrue(friends.unblock(viewer, sender, block.createdAt()).join());
        assertFalse(friends.blockedEither(sender, viewer).join());
    }

    @Test
    void lookingUpACodeDoesNotSendOrAcceptARequest() {
        var friends = new FriendStore(database);
        String code = friends.code(sender).join().toLowerCase(Locale.ROOT);
        var recipient = friends.byCode(code).join().orElseThrow();
        assertEquals(sender, recipient.uuid());
        assertTrue(friends.incoming(sender).join().isEmpty());
        assertTrue(friends.friendIds(viewer).join().isEmpty());
        assertEquals(
                FriendStore.RequestResult.SENT,
                friends.request(viewer, recipient.uuid(), 10).join());
        assertTrue(friends.deny(sender, viewer).join());
    }

    @Test
    void replayingAFanConfirmationDoesNotToggleOrDoubleCount() throws SQLException {
        var pop = new PopStore(database);
        assertTrue(pop.setFan(viewer, sender, true).join());
        assertFalse(pop.setFan(viewer, sender, true).join());
        assertTrue(pop.isFan(viewer, sender).join());
        assertEquals(1, fanCount());
        assertTrue(pop.setFan(viewer, sender, false).join());
        assertFalse(pop.setFan(viewer, sender, false).join());
        assertFalse(pop.isFan(viewer, sender).join());
        assertEquals(0, fanCount());
        assertTrue(pop.toggleFan(viewer, sender).join());
        assertFalse(pop.toggleFan(viewer, sender).join());
        assertEquals(0, fanCount());
    }

    private int fanCount() throws SQLException {
        return database.tx(
                c -> {
                    try (var ps =
                            c.prepareStatement("SELECT fans FROM social_profile WHERE uuid=?")) {
                        ps.setObject(1, sender);
                        try (var rows = ps.executeQuery()) {
                            assertTrue(rows.next());
                            return rows.getInt(1);
                        }
                    }
                });
    }
}
