package wiki.creeper.harbor.core.fleet;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.lang.reflect.Proxy;
import java.nio.file.*;
import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import org.yaml.snakeyaml.Yaml;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.db.*;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.message.MessageManager;

/** Exercise the real transactions and schema from backends without World, Social or Boss. */
@Testcontainers(disabledWithoutDocker = true)
class FleetStoreIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    static Database database;
    static final Params PARAMS = new Params(250, 24, 40, 5, 20, 20);
    static final FleetDock DOCK = new FleetDock(512, 65);
    final UUID captain = UUID.randomUUID(),
            b = UUID.randomUUID(),
            c = UUID.randomUUID(),
            id = UUID.randomUUID();
    final String name = "Test" + id.toString().substring(0, 6);
    long now = System.currentTimeMillis();
    long plot;

    static void ddl(Connection conn, String module, String file, String... tables)
            throws Exception {
        String schema =
                Files.readString(
                                Path.of(
                                        "../harbor-"
                                                + module
                                                + "/src/main/resources/db/migration/"
                                                + module
                                                + "/"
                                                + file
                                                + ".sql"))
                        .replaceAll("(?m)^--.*$", "");
        try (var statement = conn.createStatement()) {
            for (String s : schema.split(";", -1)) {
                String line = s.strip();
                if (line.isEmpty()) continue;
                if (tables.length == 0
                        || Arrays.stream(tables)
                                .anyMatch(t -> line.startsWith("CREATE TABLE " + t + " ")))
                    statement.execute(line);
            }
        }
    }

    @BeforeAll
    static void start() throws Exception {
        database =
                Database.connect(
                        new DatabaseConfig(
                                DB.getHost(),
                                DB.getMappedPort(3306),
                                DB.getDatabaseName(),
                                DB.getUsername(),
                                DB.getPassword(),
                                12,
                                "FleetIT"),
                        () -> false,
                        false);
        try (var con =
                DriverManager.getConnection(DB.getJdbcUrl(), DB.getUsername(), DB.getPassword())) {
            ddl(con, "core", "V5__player_log");
            ddl(con, "core", "V8__player_log_retry");
            ddl(con, "social", "V7__fleets");
            ddl(con, "social", "V8__fleet_contracts");
            ddl(con, "season", "V1__season", "titles");
            ddl(con, "shop", "V1__shop", "cosmetics_owned");
            ddl(con, "social", "V1__social", "social_block");
            ddl(con, "world", "V1__world", "housing_member", "housing_plot");
            ddl(con, "world", "V2__housing_profile", "housing_profile");
            ddl(con, "proxy", "V2__sanctions_alts", "sanctions");
            update(con, "CREATE TABLE players(uuid UUID PRIMARY KEY,name VARCHAR(20) NOT NULL)");
        }
        Map<String, Object> yaml =
                new Yaml().load(Files.readString(Path.of("../content/messages_ko.yml")));
        Map<String, String> text = new HashMap<>();
        ((Map<?, ?>) yaml.get("fleet"))
                .forEach((k, v) -> text.put("fleet." + k, String.valueOf(v)));
        var messages =
                new MessageManager(
                        () -> Messages.of(text),
                        TagResolver::empty,
                        LoggerFactory.getLogger("FleetIT"));
        wiki.creeper.harbor.core.playerlog.PlayerLogs.install(
                new wiki.creeper.harbor.core.playerlog.PlayerLogWriter(
                        database,
                        null,
                        "play",
                        () -> wiki.creeper.harbor.common.content.type.Balance.of(Map.of()),
                        null,
                        LoggerFactory.getLogger("FleetIT")));
        Harbor.install(
                (HarborApi)
                        Proxy.newProxyInstance(
                                HarborApi.class.getClassLoader(),
                                new Class<?>[] {HarborApi.class},
                                (o, m, args) -> {
                                    if (m.getName().equals("messages")) return messages;
                                    throw new UnsupportedOperationException(m.getName());
                                }));
    }

    @AfterAll
    static void stop() {
        wiki.creeper.harbor.core.playerlog.PlayerLogs.install(null);
        Harbor.install(null);
        if (database != null) database.close();
    }

    @BeforeEach
    void setup() throws Exception {
        plot =
                database.tx(
                        conn -> {
                            for (UUID p : List.of(captain, b, c))
                                update(conn, "INSERT INTO players VALUES(?,?)", p, nick(p));
                            return found(conn, act(captain, "생성", name, "확인", null), id, DOCK);
                        });
    }

    @Test
    void duplicateAllocationCanReadWhileOtherVisitorsHoldSharedLocks() throws Exception {
        database.txVoid(
                conn -> {
                    try (var request =
                            conn.prepareStatement(
                                    "SELECT plot_id FROM housing_plot WHERE owner=? LOCK IN SHARE MODE")) {
                        request.setObject(1, id);
                        try (var row = request.executeQuery()) {
                            assertTrue(row.next());
                            assertEquals(plot, row.getLong(1));
                        }
                    }
                    var duplicate =
                            database.async(
                                    other ->
                                            PlotAllocation.create(
                                                    other, id, 32, FleetStoreIT::entry));
                    assertEquals(
                            plot, duplicate.orTimeout(10, TimeUnit.SECONDS).join().longValue());
                });
    }

    @Test
    void rejectedDuplicateFleetNameDoesNotCreateAnotherDock() throws Exception {
        UUID unused = UUID.randomUUID();
        Denied refusal =
                assertThrows(
                        Denied.class,
                        () ->
                                database.tx(
                                        conn ->
                                                found(
                                                        conn,
                                                        act(b, "생성", name, "확인", null),
                                                        unused,
                                                        DOCK)));
        assertEquals(FleetText.text("duplicate"), refusal.getMessage());
        assertEquals("0", scalar("SELECT COUNT(*) FROM housing_plot WHERE owner=?", unused));
        assertEquals("0", scalar("SELECT COUNT(*) FROM social_crew WHERE uuid=?", b));
    }

    @Test
    void stalePlotIndexRetriesTheWholeAllocation() throws Exception {
        UUID newcomer = UUID.randomUUID();
        var first = new java.util.concurrent.atomic.AtomicBoolean(true);
        long assigned =
                database.tx(
                        connection -> {
                            if (first.getAndSet(false)) {
                                // Establish a snapshot, then let another backend claim the entire
                                // next batch.
                                try (var sql = connection.createStatement();
                                        var rows =
                                                sql.executeQuery(
                                                        "SELECT MAX(plot_id) FROM housing_plot")) {
                                    assertTrue(rows.next());
                                }
                                database.txVoid(
                                        other -> {
                                            for (int i = 0; i < 16; i++)
                                                PlotAllocation.create(
                                                        other,
                                                        UUID.randomUUID(),
                                                        32,
                                                        FleetStoreIT::entry);
                                        });
                            }
                            return PlotAllocation.create(
                                    connection, newcomer, 32, FleetStoreIT::entry);
                        });
        assertTrue(assigned >= plot + 17);
        assertEquals(
                Long.toString(assigned),
                scalar("SELECT plot_id FROM housing_plot WHERE owner=?", newcomer));
    }

    private static double[] entry(long id) {
        var cell = PlotAllocation.cell(id);
        return new double[] {cell.x() * 512 + 256.5, 65, cell.z() * 512 + 268.5, 180};
    }

    String nick(UUID who) {
        return "U" + who.toString().substring(0, 8);
    }

    Action act(UUID who, String cmd, String arg, String detail, UUID target) {
        return new Action(who, cmd, arg, detail, target, 20250, now, PARAMS);
    }

    FleetFeed.Done execute(Action a) throws SQLException {
        return database.tx(
                conn -> FleetFeed.execute(conn, a, DOCK, null, nick(a.who()), Component.empty()));
    }

    FleetViews.View view(UUID who, String kind) throws SQLException {
        return database.tx(conn -> FleetViews.load(conn, act(who, kind, "", "", null)));
    }

    String scalar(String sql, Object... args) throws SQLException {
        return database.tx(conn -> one(conn, sql, args));
    }

    Action target(String action, UUID person, String detail) {
        return act(captain, action, nick(person), detail, person);
    }

    @Test
    void approveOnceAndRevokeBuildingRightsImmediately() throws Exception {
        var submitted = execute(act(b, "가입", name, "", null));
        assertEquals(List.of(captain.toString()), submitted.post().targets());
        assertEquals(List.of(name), view(b, "내신청").rows());
        assertEquals(
                List.of(nick(b)), database.tx(conn -> FleetSuggestions.load(conn, captain, "승인")));
        assertTrue(database.tx(conn -> FleetSuggestions.load(conn, c, "승인")).isEmpty());
        var stamp = view(captain, "신청").tickets().get(nick(b));
        var approved = execute(target("승인", b, stamp));
        assertTrue(approved.post().targets().contains(b.toString()));
        assertEquals(plot, approved.reply().refresh());
        assertThrows(Denied.class, () -> execute(target("승인", b, stamp)));
        assertEquals(
                "GUEST",
                scalar("SELECT role FROM housing_member WHERE plot_id=? AND uuid=?", plot, b));
        assertThrows(Denied.class, () -> execute(act(b, "직책", nick(captain), "선장", captain)));
        execute(target("직책", b, "항해사"));
        assertEquals(
                "CREW",
                scalar("SELECT role FROM housing_member WHERE plot_id=? AND uuid=?", plot, b));
        execute(act(b, "원정", "모집", "산호 군도", null));
        String ticket = view(captain, "원정대").tickets().get("trip");
        var trip = execute(act(captain, "원정", "참가", ticket, null));
        assertEquals(b, trip.reply().leader());
        execute(target("추방", b, "test"));
        assertEquals(
                "", scalar("SELECT role FROM housing_member WHERE plot_id=? AND uuid=?", plot, b));
        assertThrows(Denied.class, () -> execute(act(captain, "원정", "참가", ticket, null)));
        assertThrows(Denied.class, () -> execute(act(b, "가입", name, "", null)));
    }

    @Test
    void invitationCancellationAndReplayCannotAcceptWrongRequest() throws Exception {
        execute(target("초대", b, ""));
        String old = view(b, "초대장").tickets().get(name);
        assertThrows(Denied.class, () -> execute(target("초대", b, "")));
        assertEquals(old, view(captain, "보낸초대").tickets().get(nick(b)));
        execute(target("초대취소", b, old));
        now += 10;
        execute(target("초대", b, ""));
        assertThrows(Denied.class, () -> execute(act(b, "수락", name, old, null)));
        execute(act(b, "초대거절", name, "", null));
        assertTrue(view(b, "초대장").rows().isEmpty());
        execute(act(b, "가입", name, "", null));
        String application = view(b, "내신청").tickets().get(name);
        execute(act(b, "신청취소", name, application, null));
        assertThrows(Denied.class, () -> execute(target("승인", b, application)));
        now += 10;
        var invite = execute(target("초대", b, ""));
        assertEquals(List.of(b.toString()), invite.post().targets());
        execute(act(b, "수락", "", invite.post().ticket(), null));
        assertEquals(id, view(b, "명단").crew().id());
        assertTrue(view(captain, "보낸초대").rows().isEmpty());
        assertThrows(Denied.class, () -> execute(act(b, "수락", name, invite.post().ticket(), null)));
    }

    @Test
    void fleetChannelRequiresCurrentMembershipAndLogsOnlySuccessfulSends() throws Exception {
        assertThrows(Denied.class, () -> execute(act(b, "채팅", "가입 전", "", id)));
        execute(act(captain, "모집", "자유", "", null));
        execute(act(b, "가입", name, "", null));
        assertThrows(Denied.class, () -> execute(act(b, "채팅", "옛 선단", "", UUID.randomUUID())));
        assertTrue(view(captain, "대화").rows().isEmpty());
        var post = execute(act(b, "채팅", "돛을 올려요 🐋", "", id)).post();
        assertEquals(Set.of(captain.toString(), b.toString()), Set.copyOf(post.targets()));
        String sql =
                "SELECT detail FROM player_log WHERE uuid=? AND category='chat' AND action='chat.fleet' AND server='play'";
        assertEquals("fleet=" + id + " name=" + name + " text=돛을 올려요 🐋", scalar(sql, b));
        assertEquals("1", scalar("SELECT COUNT(*) FROM player_log WHERE uuid=?", b));
        assertEquals("0", scalar("SELECT COUNT(*) FROM player_log WHERE uuid=?", captain));
        assertThrows(
                SQLException.class,
                () ->
                        database.txVoid(
                                conn -> {
                                    FleetFeed.execute(
                                            conn,
                                            act(b, "채팅", "취소", "", id),
                                            DOCK,
                                            null,
                                            nick(b),
                                            Component.empty());
                                    throw new SQLException("abort transaction");
                                }));
        assertEquals(1, view(captain, "대화").rows().size());
        assertEquals("1", scalar("SELECT COUNT(*) FROM player_log WHERE uuid=?", b));
    }

    @Test
    void leavingDisablesBothSendingAndReadingPrivateHistory() throws Exception {
        execute(act(captain, "모집", "자유", "", null));
        execute(act(b, "가입", name, "", null));
        execute(act(captain, "채팅", "before", "", id));
        assertEquals(1, view(b, "대화").rows().size());
        execute(act(b, "탈퇴", "확인", "", null));
        assertThrows(Denied.class, () -> execute(act(b, "채팅", "left", "", id)));
        var post = execute(act(captain, "채팅", "after", "", id)).post();
        assertEquals(List.of(captain.toString()), post.targets());
        assertThrows(Denied.class, () -> view(b, "대화"));
        assertEquals("0", scalar("SELECT COUNT(*) FROM player_log WHERE uuid=?", b));
    }

    @Test
    void chatAndInvitationsHonorBlockAndMute() throws Exception {
        database.txVoid(
                conn ->
                        update(
                                conn,
                                "INSERT INTO social_block(owner,target) VALUES (?,?)",
                                b,
                                captain));
        assertThrows(Denied.class, () -> execute(target("초대", b, "")));
        execute(act(captain, "모집", "자유", "", null));
        execute(act(b, "가입", name, "", null));
        execute(act(c, "가입", name, "", null));
        var chat = execute(act(captain, "채팅", "안녕", "친구들", null));
        assertEquals(Set.of(captain.toString(), c.toString()), Set.copyOf(chat.post().targets()));
        assertTrue(view(b, "대화").rows().isEmpty());
        assertEquals(1, view(c, "대화").rows().size());
        database.txVoid(
                conn ->
                        update(
                                conn,
                                "INSERT INTO sanctions(uuid,type,reason,issued_by) VALUES(?,'MUTE','test','CONSOLE')",
                                captain));
        assertThrows(Denied.class, () -> execute(act(captain, "채팅", "안녕", "다시", null)));
        assertEquals(1, view(c, "대화").rows().size());
    }

    @Test
    void simultaneousApprovalAndAcceptanceProduceOneMembership() throws Exception {
        execute(act(b, "가입", name, "", null));
        execute(target("초대", b, ""));
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var attempts =
                    List.of(act(b, "수락", name, "", null), target("승인", b, "")).stream()
                            .map(
                                    a ->
                                            pool.submit(
                                                    () -> {
                                                        try {
                                                            execute(a);
                                                            return 1;
                                                        } catch (Denied denied) {
                                                            return 0;
                                                        }
                                                    }))
                            .toList();
            assertEquals(1, attempts.getFirst().get() + attempts.getLast().get());
        }
        assertEquals("1", scalar("SELECT COUNT(*) FROM social_crew WHERE uuid=?", b));
        assertEquals(
                "1",
                scalar("SELECT COUNT(*) FROM housing_member WHERE uuid=? AND plot_id=?", b, plot));
        assertEquals("0", scalar("SELECT COUNT(*) FROM social_fleet_request WHERE uuid=?", b));
    }

    @Test
    void failedPlotWriteRollsBackAdmissionAndPreservesTicket() throws Exception {
        execute(target("초대", b, ""));
        var accept = act(b, "수락", name, "", null);
        assertThrows(
                SQLException.class,
                () ->
                        database.tx(
                                conn ->
                                        FleetFeed.execute(
                                                conn,
                                                accept,
                                                new FleetDock(8, 65),
                                                null,
                                                nick(b),
                                                Component.empty())));
        assertEquals(List.of(name), view(b, "초대장").rows());
        assertEquals("", scalar("SELECT fleet FROM social_crew WHERE uuid=?", b));
        execute(accept);
        assertEquals("2", scalar("SELECT COUNT(*) FROM housing_member WHERE plot_id=?", plot));
    }

    @Test
    void nonMemberCanVisitAndCheerPublicDocksOnlyOncePerWeek() throws Exception {
        execute(act(captain, "공개", "켜기", "", null));
        assertEquals(id, execute(act(b, "방문", name, "", null)).reply().visit());
        assertNotNull(execute(act(b, "응원", name, "", null)).reply().text());
        assertThrows(Denied.class, () -> execute(act(b, "응원", name, "", null)));
        assertThrows(Denied.class, () -> execute(act(captain, "응원", name, "", null)));
        execute(act(captain, "공개", "끄기", "", null));
        assertThrows(Denied.class, () -> execute(act(b, "방문", name, "", null)));
        assertThrows(Denied.class, () -> execute(act(c, "응원", name, "", null)));
    }

    @Test
    void partyPrivacyRespectsBothDirectionsEvenAfterJoining() throws Exception {
        var team = List.of(captain, b, c);
        database.txVoid(
                conn ->
                        update(
                                conn,
                                "INSERT INTO social_block(owner,target) VALUES (?,?),(?,?)",
                                b,
                                captain,
                                c,
                                captain));
        assertEquals(
                List.of(captain),
                database.tx(
                        conn ->
                                wiki.creeper.harbor.core.group.GroupContact.audience(
                                        conn, captain, team)));
        assertEquals(
                List.of(b, c),
                database.tx(
                        conn ->
                                wiki.creeper.harbor.core.group.GroupContact.audience(
                                        conn, b, team)));
        boolean allowed =
                database.tx(
                        conn ->
                                wiki.creeper.harbor.core.group.GroupContact.allowed(
                                        conn, captain, b));
        assertFalse(allowed);
        var filter = wiki.creeper.harbor.common.chat.WordFilter.of(List.of("hidden"));
        var source = act(captain, "채팅", "Hi", "Hidden!", null);
        var masked = Fleet.filtered(source, filter);
        assertEquals("Hi ******!", masked.arg());
        execute(masked);
        assertTrue(view(captain, "대화").rows().getFirst().contains("Hi ******!"));
    }

    @Test
    void twoOfficersCannotSubmitStaleChangesForTheSameCrewMember() throws Exception {
        execute(act(captain, "모집", "자유", "", null));
        execute(act(b, "가입", name, "", null));
        execute(act(c, "가입", name, "", null));
        execute(target("직책", b, "부선장"));
        FleetManagement captainForm =
                database.tx(conn -> FleetManagement.load(conn, captain, c, false));
        FleetManagement deputyForm = database.tx(conn -> FleetManagement.load(conn, b, c, false));
        assertEquals(List.of("선원", "항해사", "부선장"), captainForm.grades());
        assertEquals(List.of("선원", "항해사"), deputyForm.grades());
        assertThrows(
                Denied.class,
                () -> database.tx(conn -> FleetManagement.load(conn, b, captain, false)));
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var changes =
                    List.of(captainForm, deputyForm).stream()
                            .map(
                                    form ->
                                            pool.submit(
                                                    () -> {
                                                        var a =
                                                                form.equals(captainForm)
                                                                        ? target("직책", c, "항해사")
                                                                        : act(
                                                                                b, "직책", nick(c),
                                                                                "선원", c);
                                                        barrier.await(5, TimeUnit.SECONDS);
                                                        try {
                                                            database.txVoid(
                                                                    conn -> {
                                                                        form.verify(conn, a);
                                                                        FleetFeed.execute(
                                                                                conn,
                                                                                a,
                                                                                DOCK,
                                                                                null,
                                                                                nick(a.who()),
                                                                                Component.empty());
                                                                    });
                                                            return 1;
                                                        } catch (Denied stale) {
                                                            return 0;
                                                        }
                                                    }))
                            .toList();
            assertEquals(1, changes.getFirst().get() + changes.getLast().get());
        }
        assertThrows(
                Denied.class,
                () -> database.txVoid(conn -> captainForm.verify(conn, target("추방", c, "test"))));
        assertEquals(
                "CREW",
                scalar("SELECT role FROM housing_member WHERE plot_id=? AND uuid=?", plot, c));
    }

    @Test
    void twoGuestsCannotBothTakeTheLastFleetAndDockSeat() throws Exception {
        execute(act(captain, "모집", "자유", "", null));
        int limit = FleetRules.LIMITS.getFirst();
        database.txVoid(
                conn -> {
                    for (int member = 1; member < limit - 1; member++) {
                        UUID idOfMember = UUID.randomUUID();
                        update(
                                conn,
                                "INSERT INTO players VALUES(?,?)",
                                idOfMember,
                                nick(idOfMember));
                        add(conn, id, idOfMember, 0, 20250);
                    }
                    sync(conn, id, PARAMS, DOCK);
                });
        var barrier = new CyclicBarrier(2);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            var attempts =
                    List.of(b, c).stream()
                            .map(
                                    who ->
                                            pool.submit(
                                                    () -> {
                                                        barrier.await(5, TimeUnit.SECONDS);
                                                        try {
                                                            execute(act(who, "가입", name, "", null));
                                                            return 1;
                                                        } catch (Denied full) {
                                                            return 0;
                                                        }
                                                    }))
                            .toList();
            assertEquals(1, attempts.getFirst().get() + attempts.getLast().get());
        }
        assertEquals(
                String.valueOf(limit),
                scalar("SELECT COUNT(*) FROM social_crew WHERE fleet=?", id));
        assertEquals(
                "1",
                scalar(
                        "SELECT COUNT(*) FROM housing_member WHERE plot_id=? AND uuid IN (?,?)",
                        plot,
                        b,
                        c));
    }

    @Test
    void switchingServersRemintsOnlyLiveDecisionsAndTracksNewRoles() throws Exception {
        execute(act(c, "가입", name, "", null));
        var application =
                database.tx(
                        conn ->
                                FleetRequests.pending(
                                        conn, captain, get(conn, captain, false), now));
        assertEquals("신청", application.command());
        assertEquals(nick(c), application.name());
        assertEquals(view(captain, "신청").tickets().get(nick(c)), application.ticket());
        execute(target("거절", c, application.ticket()));
        assertNull(
                database.tx(
                        conn ->
                                FleetRequests.pending(
                                        conn, captain, get(conn, captain, false), now)));
        execute(target("초대", b, ""));
        var invitation = database.tx(conn -> FleetRequests.pending(conn, b, null, now));
        assertEquals("초대장", invitation.command());
        assertEquals(1, invitation.count());
        assertEquals(name, invitation.name());
        assertNull(database.tx(conn -> FleetRequests.pending(conn, b, null, now + 24 * HOUR)));
        execute(act(b, "수락", name, invitation.ticket(), null));
        assertEquals(List.of("입고"), database.tx(conn -> FleetSuggestions.load(conn, b, "창고")));
        assertEquals(List.of("참가"), database.tx(conn -> FleetSuggestions.load(conn, b, "원정")));
        execute(target("직책", b, "항해사"));
        assertEquals(
                List.of("참가", "모집", "종료"),
                database.tx(conn -> FleetSuggestions.load(conn, b, "원정")));
        execute(act(b, "원정", "모집", "남해", null));
        var trip = view(b, "원정대").tickets();
        assertEquals(b.toString(), trip.get("leader"));
        execute(act(b, "원정", "종료", trip.get("trip"), null));
        now += 1000;
        execute(act(b, "원정", "모집", "북해", null));
        assertThrows(Denied.class, () -> execute(act(b, "원정", "종료", trip.get("trip"), null)));
        assertThrows(Denied.class, () -> execute(act(captain, "원정", "참가", trip.get("trip"), null)));
        assertEquals(b, execute(act(captain, "원정", "참가", "", null)).reply().leader());
    }

    @Test
    void sharedAquariumNeverReadsTheCaptainAsTheFleet() throws Exception {
        database.txVoid(
                conn -> {
                    assertTrue(FleetAquarium.catches(conn, captain).isEmpty());
                    assertTrue(FleetAquarium.catches(conn, id).orElseThrow().isEmpty());
                    update(
                            conn,
                            "INSERT INTO social_fleet_tank(fleet,species,label,first_owner,best_owner,cm) VALUES (?,?,?,?,?,?)",
                            id,
                            "harbor:fish/harbor_mackerel",
                            "Mackerel",
                            captain,
                            captain,
                            31.5);
                    var shared = FleetAquarium.catches(conn, id).orElseThrow();
                    assertEquals(1, shared.size());
                    assertEquals(
                            31.5,
                            shared.get(
                                            wiki.creeper.harbor.common.id.FishId.parse(
                                                    "fish/harbor_mackerel"))
                                    .size());
                    assertTrue(FleetAquarium.catches(conn, captain).isEmpty());
                    update(conn, "UPDATE social_fleet SET closed=TRUE WHERE id=?", id);
                    assertTrue(FleetAquarium.catches(conn, id).orElseThrow().isEmpty());
                });
    }

    @Test
    void sharedContractsAndWallet() throws Exception {
        database.txVoid(
                conn -> {
                    var rows = FleetContracts.board(conn, id, 20250);
                    assertEquals(10, rows.size());
                    assertEquals(3, rows.stream().filter(r -> r.period() > 0).count());
                    assertEquals(5, rows.stream().filter(r -> r.period() < 0).count());
                    assertEquals(rows, FleetContracts.board(conn, id, 20250));
                    assertFalse(FleetContracts.mature(conn, captain, now));
                    update(
                            conn,
                            "UPDATE social_crew SET joined_at=NOW()-INTERVAL 2 DAY WHERE uuid=?",
                            captain);
                    assertTrue(FleetContracts.mature(conn, captain, now));
                    for (int i = 0; i < 12; i++)
                        FleetPlay.earn(
                                conn,
                                captain,
                                "낚시",
                                1,
                                20250,
                                now,
                                PARAMS,
                                new FleetService.Catch("cod", "대구", 20, true),
                                DOCK,
                                "");
                    assertEquals(
                            10,
                            num(
                                    conn,
                                    "SELECT progress FROM social_fleet_contract WHERE fleet=? AND code='전설'",
                                    id));
                    assertEquals(
                            0,
                            num(
                                    conn,
                                    "SELECT COUNT(*) FROM social_fleet_contract WHERE fleet=? AND code='어종' AND progress>1",
                                    id));
                    assertTrue(
                            num(
                                            conn,
                                            "SELECT tokens FROM social_fleet_wallet WHERE uuid=?",
                                            captain)
                                    >= 110);
                    assertEquals(10, FleetContracts.board(conn, id, 20257).size());
                    assertEquals(
                            10,
                            num(
                                    conn,
                                    "SELECT progress FROM social_fleet_contract WHERE fleet=? AND code='전설'",
                                    id));
                    update(conn, "UPDATE social_fleet_wallet SET tokens=50 WHERE uuid=?", captain);
                });
        Action purchase = act(captain, "상점", "야광미끼", "", null);
        assertThrows(
                Denied.class, () -> database.tx(conn -> FleetRewards.buy(conn, purchase, 2, null)));
        database.txVoid(
                conn -> {
                    assertEquals(
                            50,
                            num(
                                    conn,
                                    "SELECT tokens FROM social_fleet_wallet WHERE uuid=?",
                                    captain));
                    FleetRewards.buy(conn, purchase, 2, db -> {});
                    assertEquals(
                            0,
                            num(
                                    conn,
                                    "SELECT tokens FROM social_fleet_wallet WHERE uuid=?",
                                    captain));
                    assertThrows(
                            Denied.class, () -> FleetRewards.buy(conn, purchase, 2, db -> fail()));
                });
    }

    @Test
    void sharedCreditAndWeeklyLimit() throws Exception {
        database.txVoid(
                conn -> {
                    add(conn, id, b, 0, 20250);
                    update(
                            conn,
                            "UPDATE social_crew SET joined_at=NOW()-INTERVAL 3 DAY WHERE fleet=?",
                            id);
                    var original = FleetContracts.board(conn, id, 20250);
                    update(conn, "UPDATE social_crew SET active_day=0 WHERE uuid=?", b);
                    assertEquals(original, FleetContracts.board(conn, id, 20250));
                    FleetPlay.increment(conn, id, captain, 20250, "주간성장", 1249);
                    for (int i = 0; i < 11; i++)
                        FleetPlay.earn(
                                conn,
                                i % 2 == 0 ? captain : b,
                                "낚시",
                                1,
                                20250,
                                now,
                                PARAMS,
                                new FleetService.Catch("cod", "대구", 20, true),
                                DOCK,
                                "");
                    assertEquals(501, num(conn, "SELECT xp FROM social_fleet WHERE id=?", id));
                    for (UUID member : List.of(captain, b))
                        assertTrue(
                                num(
                                                conn,
                                                "SELECT tokens FROM social_fleet_wallet WHERE uuid=?",
                                                member)
                                        >= 105);
                    assertEquals(10, FleetRewards.PERKS.size());
                    for (String command : List.of("증표", "의뢰", "혜택", "기여도")) {
                        assertFalse(
                                FleetViews.load(conn, act(captain, command, "", "", null))
                                        .rows()
                                        .isEmpty());
                    }
                });
    }

    @Test
    void souvenirsCannotBeClaimedTwice() throws Exception {
        var a = act(captain, "상점", "가로등", "", null);
        database.txVoid(
                conn -> {
                    update(
                            conn,
                            "UPDATE social_crew SET joined_at=NOW()-INTERVAL 3 DAY WHERE uuid=?",
                            captain);
                    assertThrows(Denied.class, () -> FleetRewards.buy(conn, a, 6, db -> fail()));
                    FleetRewards.buy(conn, a, 7, db -> {});
                    assertThrows(Denied.class, () -> FleetRewards.buy(conn, a, 10, db -> fail()));
                });
    }

    @Test
    void duplicateCosmeticAndTitleRollBack() throws Exception {
        database.txVoid(
                conn -> {
                    update(
                            conn,
                            "UPDATE social_crew SET joined_at=NOW()-INTERVAL 3 DAY WHERE uuid=?",
                            captain);
                    update(
                            conn,
                            "INSERT INTO social_fleet_wallet(uuid,tokens) VALUES(?,6000)",
                            captain);
                });
        for (String item : List.of("칭호", "물결")) {
            var a = act(captain, "상점", item, "", null);
            database.tx(conn -> FleetRewards.buy(conn, a, 2, null));
            assertThrows(
                    Denied.class, () -> database.tx(conn -> FleetRewards.buy(conn, a, 2, null)));
        }
        database.txVoid(
                conn -> {
                    assertEquals(
                            3000,
                            num(
                                    conn,
                                    "SELECT tokens FROM social_fleet_wallet WHERE uuid=?",
                                    captain));
                    assertEquals(1, num(conn, "SELECT COUNT(*) FROM titles WHERE uuid=?", captain));
                    assertEquals(
                            1,
                            num(
                                    conn,
                                    "SELECT COUNT(*) FROM cosmetics_owned WHERE uuid=?",
                                    captain));
                });
    }
}
