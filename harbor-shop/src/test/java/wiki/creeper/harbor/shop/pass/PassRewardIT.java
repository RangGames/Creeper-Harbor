package wiki.creeper.harbor.shop.pass;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Clock;
import java.time.DayOfWeek;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.shop.content.PassDef;
import wiki.creeper.harbor.shop.data.ShopProfile;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.TestPearlTx;

@Testcontainers(disabledWithoutDocker = true)
class PassRewardIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static final HarborId FLOAT = HarborId.parse("harbor:cosmetic/pass_s1_float_bubble");
    private static final PassDef CBT =
            new PassDef(
                    HarborId.parse("harbor:pass/cbt"),
                    1,
                    "CBT",
                    50,
                    1000,
                    new PassDef.Prices(990, 1990, 1000, 100),
                    10,
                    Map.of("quest_daily", 200, "quest_weekly", 1000),
                    List.of(
                            new PassDef.Reward(1, PassDef.Track.FREE, 0, FLOAT, 0, null),
                            new PassDef.Reward(5, PassDef.Track.FREE, 0, null, 30, null),
                            new PassDef.Reward(1, PassDef.Track.PREMIUM, 0, null, 100, null)));

    private static HikariDataSource pool() {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var db = new HikariDataSource(cfg);
        for (String module : List.of("common", "shop"))
            Migrations.migrate(db, module, PassRewardIT.class.getClassLoader());
        return db;
    }

    private static HarborTime time(String instant) {
        return new HarborTime(
                Clock.fixed(Instant.parse(instant), HarborTime.DEFAULT_ZONE),
                LocalTime.MIDNIGHT,
                DayOfWeek.MONDAY,
                LocalDate.of(2027, 5, 3));
    }

    @Test
    void rollbackDoubleClickAndRejoinAcrossWeeklyReset() throws Exception {
        UUID player = UUID.randomUUID();
        var sunday = time("2026-12-27T14:59:59.999Z");
        var monday = time("2026-12-27T15:00:00Z");
        var old = PassMissions.EMPTY.current(sunday).caught(true).caught(true);
        var next = old.current(monday);
        assertEquals(0, next.dailyFish());
        assertEquals(0, next.weeklyFish());
        var mondayFish = next.caught(true);
        assertEquals(List.of(PassMissions.Goal.FIRST), mondayFish.completedSince(next));
        var cache = new ShopProfile.Pass(1, 5000, 0, 0, Set.of(), mondayFish);
        try (var db = pool()) {
            try (var c = db.getConnection()) {
                ShopRepository.savePassExp(c, player, 1, 4999, 4, old);
                c.setAutoCommit(false);
                var before = ShopRepository.lockPass(c, player, 1);
                assertEquals(4, PassMath.level(CBT, before.exp(), 0));
                assertEquals(next, before.missions().current(monday));
                assertEquals(
                        30,
                        PassManager.claimInTx(TestPearlTx.open(c), player, CBT, cache, -1)
                                .pearls());
                c.rollback();
            }
            try (var c = db.getConnection()) {
                assertEquals(4999, ShopRepository.pass(c, player, 1).exp());
                assertTrue(ShopRepository.pass(c, player, 1).claimed().isEmpty());
                assertFalse(ShopRepository.ownsRow(c, player, FLOAT));
                assertEquals(0, ShopRepository.wallet(c, player).total());
            }
            var start = new CountDownLatch(1);
            List<Future<Long>> claims = new ArrayList<>();
            try (var executor = Executors.newVirtualThreadPerTaskExecutor()) {
                for (int i = 0; i < 8; i++) {
                    claims.add(
                            executor.submit(
                                    () -> {
                                        start.await();
                                        try (var c = db.getConnection()) {
                                            c.setAutoCommit(false);
                                            var outcome =
                                                    PassManager.claimInTx(
                                                            TestPearlTx.open(c),
                                                            player,
                                                            CBT,
                                                            cache,
                                                            -1);
                                            c.commit();
                                            return outcome.pearls();
                                        }
                                    }));
                }
                start.countDown();
                long granted = 0;
                for (var claim : claims) granted += claim.get(30, TimeUnit.SECONDS);
                assertEquals(30, granted);
            }
            try (var c = db.getConnection()) {
                ShopRepository.savePassExp(c, player, 1, 4999, 4, old);
                var row = ShopRepository.pass(c, player, 1);
                assertEquals(5000, row.exp());
                assertEquals(mondayFish, row.missions());
                assertEquals(2, row.claimed().size());
                assertEquals(0, row.premium());
                assertTrue(ShopRepository.ownsRow(c, player, FLOAT));
                var wallet = ShopRepository.wallet(c, player);
                assertEquals(30, wallet.free());
                assertEquals(0, wallet.paid());
                try (var ps =
                        c.prepareStatement(
                                "SELECT COUNT(*), SUM(delta) FROM pearl_ledger WHERE uuid = ? AND reason = 'PASS_REWARD'")) {
                    ps.setString(1, player.toString());
                    try (var rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals(1, rs.getInt(1));
                        assertEquals(30, rs.getLong(2));
                    }
                }
                assertEquals(
                        0,
                        PassManager.claimInTx(TestPearlTx.open(c), player, CBT, row, -1).pearls());
                assertTrue(ShopRepository.pass(c, player, 2).claimed().isEmpty());
            }
        }
    }
}
