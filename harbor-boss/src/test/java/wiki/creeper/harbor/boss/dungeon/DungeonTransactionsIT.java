package wiki.creeper.harbor.boss.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.lang.reflect.Proxy;
import java.sql.SQLException;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.data.PendingReward;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;
import wiki.creeper.harbor.season.api.SeasonClock;
import wiki.creeper.harbor.season.limit.WeeklyLimitManager;

/** Exercise real SQL, including MariaDB's affected-row semantics and concurrent terminal writes. */
@Testcontainers(disabledWithoutDocker = true)
class DungeonTransactionsIT {
    @Container static final MariaDBContainer MARIA = new MariaDBContainer("mariadb:11.4");
    private static final String KEY = "dungeon:sunken_palace:day:20813";
    private static final String PALACE = "sunken_palace";
    private static final DungeonRepository.ReturnPoint HOME =
            new DungeonRepository.ReturnPoint("harbor_main", -3150.5, 29, 450.5, 90, 5);
    private static final SeasonId SEASON = new SeasonId(1);
    private static final SeasonBalanceStore STORE = new SeasonBalanceStore(SEASON);
    private static final LedgerWriter WRITER = new LedgerWriter(Map.of(Currency.GOLD, STORE));
    private static Database db;

    @BeforeAll
    static void open() {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(MARIA.getJdbcUrl());
        config.setUsername(MARIA.getUsername());
        config.setPassword(MARIA.getPassword());
        db = Database.wrap(new HikariDataSource(config));
        for (String module : List.of("common", "core", "season", "boss"))
            Migrations.migrate(
                    db.dataSource(), module, DungeonTransactionsIT.class.getClassLoader());
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    private static WeeklyLimitManager limits(int week) {
        SeasonClock clock =
                (SeasonClock)
                        Proxy.newProxyInstance(
                                SeasonClock.class.getClassLoader(),
                                new Class<?>[] {SeasonClock.class},
                                (_, method, _) ->
                                        switch (method.getName()) {
                                            case "current" -> SEASON;
                                            case "week" -> week;
                                            default -> throw new AssertionError(method);
                                        });
        // Only the synchronous SQL overload is used.
        return new WeeklyLimitManager(db, clock, null);
    }

    private static int uses(UUID uuid, int week) throws SQLException {
        return db.tx(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT count FROM weekly_counter WHERE uuid=? AND season=1 AND week=? AND `key`=?")) {
                        ps.setString(1, uuid.toString());
                        ps.setInt(2, week);
                        ps.setString(3, KEY);
                        try (var rs = ps.executeQuery()) {
                            return rs.next() ? rs.getInt(1) : 0;
                        }
                    }
                });
    }

    private static UUID enter(String server, List<UUID> players) throws SQLException {
        UUID run = UUID.randomUUID();
        db.txVoid(
                c -> {
                    assertTrue(DungeonEntry.consume(c, limits(2), players, KEY, 2, 2).isEmpty());
                    var members =
                            players.stream()
                                    .map(p -> new DungeonRepository.Member(p, KEY, 2, HOME))
                                    .toList();
                    DungeonRepository.insertRun(
                            c,
                            run,
                            PALACE,
                            1,
                            server,
                            0,
                            players.getFirst(),
                            members,
                            Instant.now());
                });
        return run;
    }

    @Test
    void exhaustedMemberRollsBackWholeParty() throws SQLException {
        UUID available = UUID.randomUUID(), exhausted = UUID.randomUUID();
        db.txVoid(
                c -> {
                    assertTrue(limits(2).tryConsume(c, exhausted, KEY, 2));
                    assertTrue(limits(2).tryConsume(c, exhausted, KEY, 2));
                    assertEquals(
                            List.of(exhausted),
                            DungeonEntry.consume(
                                    c, limits(2), List.of(available, exhausted), KEY, 2, 2));
                });
        assertEquals(0, uses(available, 2));
        assertEquals(2, uses(exhausted, 2));
    }

    @Test
    void twoAbortsRestoreOnlyThisRunAndWeek() throws SQLException {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        db.txVoid(
                c -> {
                    assertTrue(limits(2).tryConsume(c, a, KEY, 2));
                    assertTrue(limits(3).tryConsume(c, a, KEY, 2));
                });
        UUID run = enter("aborts", List.of(a, b));
        var first = db.async(c -> DungeonRepository.endRun(c, run, "ABORTED", 0));
        var second = db.async(c -> DungeonRepository.endRun(c, run, "ABORTED", 0));
        assertTrue(first.join() ^ second.join());
        assertEquals(1, uses(a, 2));
        assertEquals(0, uses(b, 2));
        assertEquals(1, uses(a, 3));
        assertEquals(HOME, db.tx(c -> DungeonRepository.lastReturn(c, b, "aborts").orElseThrow()));
        assertTrue(db.tx(c -> DungeonRepository.lastReturn(c, b, "other")).isEmpty());
    }

    @Test
    void restartRecoversOnlyLocalUnfinishedRunsOnce() throws SQLException {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        var run = enter("restart", List.of(a));
        var other = enter("active", List.of(b));
        var restored = db.tx(c -> DungeonRepository.abortRunning(c, "restart"));
        assertEquals(1, restored.size());
        assertEquals(run, restored.getFirst().run());
        assertEquals(HOME, restored.getFirst().members().getFirst().back());
        assertTrue(db.tx(c -> DungeonRepository.abortRunning(c, "restart")).isEmpty());
        assertEquals(0, uses(a, 2));
        assertEquals(1, uses(b, 2));
        boolean done = db.tx(c -> DungeonRepository.endRun(c, other, "FAILED", 0));
        assertTrue(done);
        assertEquals(1, uses(b, 2));
    }

    private static DungeonPayout.Prize prize(UUID run, UUID player) {
        var item = new PendingReward.Entry("item", "item/material/pearl", 2, null);
        String kind = DungeonRewards.KIND;
        return new DungeonPayout.Prize(
                new PendingReward(
                        PendingReward.idFor(run, player, kind), run, player, kind, List.of(item)),
                750);
    }

    private static boolean hasClear(UUID player) throws SQLException {
        return db.tx(
                c -> {
                    try (var ps =
                            c.prepareStatement(
                                    "SELECT value FROM player_flags WHERE uuid = ? AND season = 0 AND flag = ?")) {
                        ps.setString(1, player.toString());
                        ps.setString(2, "dungeon_clear/" + PALACE);
                        try (var rows = ps.executeQuery()) {
                            return rows.next() && "1".equals(rows.getString(1));
                        }
                    }
                });
    }

    private static Result<List<Long>, LedgerError> pay(DungeonPayout payout) {
        return WRITER.postAll(db, payout.ledger(), payout::commit);
    }

    @Test
    void anotherRunCanCommitWithTheSamePermanentClearFlag() throws SQLException {
        UUID player = UUID.randomUUID();
        for (int i = 1; i <= 2; i++) {
            UUID run = enter("repeat", List.of(player));
            var payout = new DungeonPayout(run, PALACE, 1, 1000, List.of(prize(run, player)));
            assertEquals(Result.ok(List.of(750L * i)), pay(payout));
            assertTrue(hasClear(player));
        }
        assertEquals(2, uses(player, 2));
        assertEquals(2, db.tx(c -> BossRepository.undelivered(c, player)).size());
    }

    @Test
    void invalidSecondMemberRollsBackAndRetryCannotDuplicateRewards() throws SQLException {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        UUID run = enter("payout", List.of(a, b));
        var invalid =
                new DungeonPayout(
                        run,
                        PALACE,
                        1,
                        12345,
                        List.of(prize(run, a), prize(run, UUID.randomUUID())));
        assertEquals(Result.err(LedgerError.REJECTED), pay(invalid));
        assertFalse(hasClear(a));
        assertTrue(db.tx(c -> BossRepository.undelivered(c, a)).isEmpty());
        assertFalse(db.tx(c -> STORE.allBalances(c, Currency.GOLD)).containsKey(a));
        var valid = new DungeonPayout(run, PALACE, 1, 12345, List.of(prize(run, a), prize(run, b)));
        var first = CompletableFuture.supplyAsync(() -> pay(valid));
        var second = CompletableFuture.supplyAsync(() -> pay(valid));
        var attempts = List.of(first.join(), second.join());
        assertTrue(attempts.contains(Result.ok(List.of(750L, 750L))));
        assertTrue(attempts.contains(Result.err(LedgerError.DUPLICATE)));
        boolean aborted = db.tx(c -> DungeonRepository.endRun(c, run, "ABORTED", 0));
        assertFalse(aborted);
        for (UUID player : List.of(a, b)) {
            assertTrue(hasClear(player));
            assertEquals(1, uses(player, 2));
            assertEquals(
                    List.of(prize(run, player).pending()),
                    db.tx(c -> BossRepository.undelivered(c, player)));
            assertEquals(750L, db.tx(c -> STORE.allBalances(c, Currency.GOLD)).get(player));
            var best =
                    db.tx(c -> DungeonRepository.top(c, PALACE, 1, 10)).stream()
                            .filter(r -> r.uuid().equals(player))
                            .findFirst()
                            .orElseThrow();
            assertEquals(1, best.clears());
            assertEquals(12345, best.bestMs());
        }
    }
}
