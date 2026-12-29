package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.world.housing.ProfileRepository.Submission.*;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.*;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.api.DisplayAnchor;
import wiki.creeper.harbor.world.api.PlotDisplays;
import wiki.creeper.harbor.world.api.VisitPolicy;
import wiki.creeper.harbor.world.content.WorldBalance;

/** Exercise the owner fence, visit history and pending removals against the deployed schema. */
@Testcontainers(disabledWithoutDocker = true)
class PlotMaintenanceIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private final UUID owner = UUID.randomUUID();
    private final UUID visitor = UUID.randomUUID();
    private final LocalDate today = LocalDate.of(2026, 1, 1);

    private static Connection connect() throws SQLException {
        return DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword());
    }

    @BeforeAll
    static void schema() throws Exception {
        try (var c = connect();
                var sql = c.createStatement()) {
            for (String file :
                    List.of(
                            "V1__world",
                            "V2__housing_profile",
                            "V3__housing_guestbook",
                            "V4__catch_gallery",
                            "V7__pending_tank_cleanup")) {
                var text =
                        Files.readString(
                                Path.of("src/main/resources/db/migration/world", file + ".sql"));
                for (var ddl : text.replaceAll("(?m)^--.*$", "").split(";", -1)) {
                    String statement = ddl.strip();
                    if (statement.startsWith("CREATE TABLE housing_")
                            || statement.startsWith("ALTER TABLE housing_")) sql.execute(statement);
                }
            }
            sql.execute("CREATE TABLE players(uuid UUID PRIMARY KEY, name VARCHAR(16) NOT NULL)");
            sql.execute(
                    "CREATE TABLE housing_display(plot_id BIGINT PRIMARY KEY, owner UUID NOT NULL)");
        }
    }

    private long create(Connection c, UUID user) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO players VALUES (?,?)")) {
            ps.setObject(1, user);
            ps.setString(2, user.toString().substring(0, 8));
            ps.executeUpdate();
        }
        return HousingRepository.create(c, user, 32, i -> new double[] {0.5, 65, 0.5, 180});
    }

    private long settled(Connection c) throws SQLException {
        long id = create(c, owner);
        try (var ps =
                c.prepareStatement("UPDATE housing_plot SET theme='cherry' WHERE plot_id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
        return id;
    }

    private static void clear(Connection c, long id) throws SQLException {
        try (var ps = c.prepareStatement("DELETE FROM housing_display WHERE plot_id=?")) {
            ps.setLong(1, id);
            ps.executeUpdate();
        }
    }

    private long display(Connection c) throws SQLException {
        long id = settled(c);
        HousingRepository.addAnchor(
                c,
                new DisplayAnchor(
                        id,
                        0,
                        HarborId.parse("decor/glass_tank"),
                        "harbor_islands",
                        Math.toIntExact(id),
                        65,
                        4,
                        "SOUTH"));
        try (var ps = c.prepareStatement("INSERT INTO housing_display VALUES (?,?)")) {
            ps.setLong(1, id);
            ps.setObject(2, owner);
            ps.executeUpdate();
        }
        return id;
    }

    private static void verify(Connection c, long id, boolean visible, boolean pending)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT d.owner IS NOT NULL, p.pending_tanks IS NOT NULL FROM housing_plot p LEFT JOIN housing_display d USING(plot_id) WHERE p.plot_id=?")) {
            ps.setLong(1, id);
            try (var rows = ps.executeQuery()) {
                assertTrue(rows.next());
                assertEquals(visible, rows.getBoolean(1));
                assertEquals(pending, rows.getBoolean(2));
            }
        }
    }

    private List<Long> matches(Connection c, ProfileRepository.Sort sort, String text)
            throws SQLException {
        var balance = new WorldBalance(Balance.of(Map.of()));
        return ProfileRepository.browse(c, sort, 1, today, visitor, balance, text).stream()
                .map(ProfileRepository.BrowseRow::plotId)
                .toList();
    }

    @Test
    void exhibitVisitsAndWithdrawalsCheckCurrentAccessAndDisplayedStory() throws Exception {
        try (var c = connect()) {
            long plot = settled(c);
            var first = new GalleryRecords.Exhibit("fish/mackerel", 38.5, 3, "Morning");
            var second = new GalleryRecords.Exhibit("fish/mackerel", 38.5, 3, "morning");
            assertTrue(GalleryRecords.publish(c, owner, first));
            var stop = GalleryRecords.tour(c, visitor, today, false).getFirst();
            assertEquals(plot, stop.plotId());
            assertEquals(owner, stop.ownerId());
            assertEquals(first, stop.entry());
            assertFalse(stop.visited());
            ProfileRepository.visit(c, plot, visitor, today);
            assertTrue(GalleryRecords.tour(c, visitor, today, false).getFirst().visited());
            ProfileRepository.ban(c, plot, visitor, true);
            assertTrue(GalleryRecords.tour(c, visitor, today, false).isEmpty());
            ProfileRepository.ban(c, plot, visitor, false);
            HousingRepository.updatePolicy(c, plot, VisitPolicy.PRIVATE);
            assertTrue(GalleryRecords.tour(c, visitor, today, false).isEmpty());
            assertTrue(GalleryRecords.publish(c, owner, second));
            assertFalse(GalleryRecords.withdraw(c, owner, first));
            assertEquals(second, GalleryRecords.tour(c, owner, today, true).getFirst().entry());
            assertTrue(GalleryRecords.withdraw(c, owner, second));
            assertTrue(GalleryRecords.tour(c, owner, today, true).isEmpty());
        }
    }

    @Test
    void searchFiltersBeforeLimitAndTreatsWildcardsLiterally() throws Exception {
        try (var c = connect()) {
            long plot = settled(c);
            ProfileRepository.saveText(c, plot, "달빛 정원", "hiddenword");
            try (var p = c.prepareStatement("UPDATE players SET name='Wave_Fox' WHERE uuid=?")) {
                p.setObject(1, owner);
                p.executeUpdate();
            }
            long other = create(c, UUID.randomUUID());
            try (var stmt = c.createStatement()) {
                stmt.executeUpdate(
                        "UPDATE housing_plot SET theme='cherry', likes=999 WHERE plot_id=" + other);
            }
            var sort = ProfileRepository.Sort.LIKES;
            assertEquals(List.of(plot), matches(c, sort, "빛정"));
            assertEquals(List.of(plot), matches(c, sort, "  wave_fo  "));
            assertTrue(matches(c, sort, "wave%fox").isEmpty());
            assertTrue(matches(c, sort, "hiddenword").isEmpty());
            for (var tab : ProfileRepository.Sort.values()) {
                if (tab != ProfileRepository.Sort.TEAM
                        && tab != ProfileRepository.Sort.RECENT
                        && tab != ProfileRepository.Sort.LIKED)
                    assertEquals(List.of(plot), matches(c, tab, "달빛"));
            }
        }
    }

    @Test
    void personalSearchRechecksMembershipPolicyAndBans() throws Exception {
        try (var c = connect()) {
            long plot = settled(c);
            ProfileRepository.saveText(c, plot, "푸른 만", "");
            HousingRepository.member(c, plot, visitor, true);
            HousingRepository.like(c, plot, visitor, today);
            ProfileRepository.visit(c, plot, visitor, today);
            HousingRepository.updatePolicy(
                    c, plot, wiki.creeper.harbor.world.api.VisitPolicy.MEMBERS);
            assertTrue(matches(c, ProfileRepository.Sort.LIKES, "푸른").isEmpty());
            for (var tab :
                    List.of(
                            ProfileRepository.Sort.TEAM,
                            ProfileRepository.Sort.RECENT,
                            ProfileRepository.Sort.LIKED))
                assertEquals(List.of(plot), matches(c, tab, "푸른"));
            ProfileRepository.ban(c, plot, visitor, true);
            for (var tab : ProfileRepository.Sort.values())
                assertTrue(matches(c, tab, "푸른").isEmpty());
            ProfileRepository.ban(c, plot, visitor, false);
            HousingRepository.updatePolicy(
                    c, plot, wiki.creeper.harbor.world.api.VisitPolicy.PRIVATE);
            for (var tab : ProfileRepository.Sort.values())
                assertTrue(matches(c, tab, "푸른").isEmpty());
        }
    }

    @Test
    void defaultThemeCannotBeListedEvenWithHistoryOrMembership() throws Exception {
        try (var c = connect()) {
            long plot = create(c, owner);
            HousingRepository.member(c, plot, visitor, true);
            HousingRepository.like(c, plot, visitor, today);
            ProfileRepository.visit(c, plot, visitor, today);
            var balance = new WorldBalance(Balance.of(Map.of()));
            for (var sort : ProfileRepository.Sort.values()) {
                assertFalse(
                        ProfileRepository.browse(c, sort, 50, today, visitor, balance).stream()
                                .anyMatch(row -> row.plotId() == plot));
            }
            assertEquals(
                    CLOSED,
                    ProfileRepository.submit(
                            c, plot, owner, visitor, "Guest", "Hello", today, false));
        }
    }

    @Test
    void guestbookRechecksBansAndKeepsTheDailyLimitAfterDeletion() throws Exception {
        try (var c = connect()) {
            long id = settled(c);
            ProfileRepository.ban(c, id, visitor, true);
            assertEquals(
                    CLOSED,
                    ProfileRepository.submit(
                            c, id, owner, visitor, "Guest", "Hello", today, false));
            ProfileRepository.ban(c, id, visitor, false);
            assertEquals(
                    WRITTEN,
                    ProfileRepository.submit(
                            c, id, owner, visitor, "Guest", "Hello", today, false));
            ProfileRepository.deleteEntry(
                    c, id, ProfileRepository.guestbook(c, id, 1).getFirst().id());
            assertTrue(ProfileRepository.guestbook(c, id, 1).isEmpty());
            assertEquals(
                    DUPLICATE,
                    ProfileRepository.submit(
                            c, id, owner, visitor, "Guest", "Again", today, false));
            assertEquals(
                    WRITTEN,
                    ProfileRepository.submit(
                            c, id, owner, visitor, "Guest", "Next", today.plusDays(1), false));
        }
    }

    @Test
    void transferRejectsAnExistingOwnerAndOnlyRetiresTheExhibitOnSuccess() throws Exception {
        try (var c = connect()) {
            c.setAutoCommit(false);
            long id = display(c);
            UUID occupied = UUID.randomUUID();
            create(c, occupied);
            assertTrue(PlotAdmin.run(c, owner, occupied, PlotMaintenanceIT::clear).isEmpty());
            verify(c, id, true, false);
            assertEquals(
                    id, PlotAdmin.run(c, owner, visitor, PlotMaintenanceIT::clear).orElseThrow());
            verify(c, id, false, false);
            assertThrows(SQLException.class, () -> PlotDisplays.requireSlot(c, id, owner, 0));
            PlotDisplays.requireSlot(c, id, visitor, 0);
            assertEquals(1, HousingRepository.anchors(c, id).size());
            c.commit();
        }
    }

    @Test
    void resetIsAtomicAndLeavesTheHostAnIdempotentCleanupJob() throws Exception {
        try (var c = connect()) {
            c.setAutoCommit(false);
            long id = display(c);
            ProfileRepository.visit(c, id, visitor, today);
            c.commit();
            assertEquals(id, PlotAdmin.run(c, owner, null, PlotMaintenanceIT::clear).orElseThrow());
            c.rollback();
            verify(c, id, true, false);
            PlotDisplays.requireSlot(c, id, owner, 0);
            assertEquals(id, PlotAdmin.run(c, owner, null, PlotMaintenanceIT::clear).orElseThrow());
            verify(c, id, false, true);
            assertEquals(id, PlotAdmin.run(c, owner, null, PlotMaintenanceIT::clear).orElseThrow());
            verify(c, id, false, true);
            assertTrue(HousingRepository.anchors(c, id).isEmpty());
            assertThrows(SQLException.class, () -> PlotDisplays.requireSlot(c, id, owner, 0));
            assertEquals(1, ProfileRepository.visit(c, id, visitor, today));
            c.commit();
        }
    }
}
