package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.service.AuctionHouse.Row;
import wiki.creeper.harbor.economy.service.AuctionLister.Candidate;

/** Real migrations, ledger, auction transaction callbacks and mail, with one DB per test run. */
@Testcontainers(disabledWithoutDocker = true)
class AuctionTransactionsIT {
    @Container
    static final MariaDBContainer DB =
            new MariaDBContainer(System.getProperty("harbor.test.mariadb", "mariadb:11.4"));

    private static final LedgerWriter LEDGER =
            new LedgerWriter(Map.of(Currency.GOLD, new SeasonBalanceStore(new SeasonId(1))));
    private static final long START = 100_000;
    private static final byte[] ITEM = {18, 0, -1, 23};
    private static final Candidate BAIT =
            new Candidate("harbor:item/bait/test", "지렁이", "bait", Grade.COMMON, 100, null, false);
    private static final EconomyBalance.FraudRules RULES =
            new EconomyBalance.FraudRules(60, 7, 3, 40, 5, 30, .6, 20, 30, 30, 70, 24, true, .8, 2);
    private static final FraudMath.Signals OK = new FraudMath.Signals(false, 0, 1, false);
    private static Database db;

    @BeforeAll
    static void setup() {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        cfg.setMaximumPoolSize(16);
        cfg.addDataSourceProperty("useServerPrepStmts", "true");
        cfg.addDataSourceProperty("cachePrepStmts", "true");
        db = Database.wrap(new HikariDataSource(cfg));
        for (String module : List.of("common", "core", "economy")) {
            Migrations.migrate(
                    db.dataSource(), module, AuctionTransactionsIT.class.getClassLoader());
        }
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    private static UUID player(long gold) {
        UUID id = UUID.randomUUID();
        assertTrue(
                LEDGER.post(
                                db,
                                new LedgerEntry(
                                        id, Currency.GOLD, gold, LedgerReason.ADMIN_GRANT, "setup"))
                        .isOk());
        return id;
    }

    private static void bind(java.sql.PreparedStatement ps, Object... args) throws SQLException {
        for (int i = 0; i < args.length; i++) {
            Object value = args[i];
            ps.setObject(i + 1, value instanceof UUID ? value.toString() : value);
        }
    }

    private static String value(String sql, Object... args) throws SQLException {
        return db.tx(
                c -> {
                    try (var ps = c.prepareStatement(sql)) {
                        bind(ps, args);
                        try (var rs = ps.executeQuery()) {
                            assertTrue(rs.next(), sql);
                            return rs.getString(1);
                        }
                    }
                });
    }

    private static void update(String sql, Object... args) throws SQLException {
        db.txVoid(
                c -> {
                    try (var ps = c.prepareStatement(sql)) {
                        bind(ps, args);
                        assertEquals(1, ps.executeUpdate(), sql);
                    }
                });
    }

    private static long balance(UUID id) throws SQLException {
        return Long.parseLong(
                value("SELECT gold FROM player_season WHERE uuid = ? AND season = 1", id));
    }

    private static Candidate unique(UUID seller, boolean gear) throws SQLException {
        UUID uid = UUID.randomUUID();
        String id = gear ? "harbor:item/gear/test" : "harbor:fish/test";
        if (gear) {
            update(
                    "INSERT INTO fish_ledger (item_uuid, item_id, catcher, season) VALUES (?, ?, ?, 1)",
                    uid,
                    id,
                    seller);
        } else {
            update(
                    "INSERT INTO fish_ledger (item_uuid, fish_id, size, quality, catcher, season) VALUES (?, ?, 50, 5, ?, 1)",
                    uid,
                    id,
                    seller);
        }
        return new Candidate(
                id, gear ? "장비" : "물고기", gear ? "gear" : "fish", Grade.LEGENDARY, 6000, uid, false);
    }

    private static String state(Candidate item) throws SQLException {
        return value("SELECT state FROM fish_ledger WHERE item_uuid = ?", item.uid());
    }

    private static AuctionPosting attempt(
            UUID seller,
            Candidate item,
            int amount,
            long price,
            double listRate,
            double saleRate,
            int slots) {
        return new AuctionPosting(
                seller,
                "TestSeller",
                1,
                item,
                amount,
                ITEM,
                "",
                price,
                AuctionMath.listFee(price, listRate),
                saleRate,
                slots,
                "TEST",
                48);
    }

    private static LedgerError submit(AuctionPosting attempt) {
        return Tx.error(LEDGER.postAll(db, attempt.entries(), attempt));
    }

    private static Row list(
            UUID seller, Candidate item, int amount, long price, double listRate, double saleRate)
            throws SQLException {
        AuctionPosting post = attempt(seller, item, amount, price, listRate, saleRate, 5);
        assertNull(submit(post));
        assertTrue(post.listingId() > 0);
        return db.tx(c -> AuctionListings.active(c, post.listingId(), false).orElseThrow());
    }

    private static LedgerError buy(Row row, UUID buyer) {
        AuctionPurchase purchase = new AuctionPurchase(row, buyer, 1, RULES, OK);
        return Tx.error(LEDGER.postAll(db, purchase.entries(), purchase));
    }

    private static boolean cancel(Row row, UUID seller) throws SQLException {
        return db.tx(
                c ->
                        AuctionReturns.returnToSeller(c, row.id(), seller, "CANCELLED", 1, false)
                                .isPresent());
    }

    @FunctionalInterface
    private interface Action {
        boolean run(int index) throws Exception;
    }

    private static int race(int count, Action action) throws Exception {
        CountDownLatch ready = new CountDownLatch(count);
        CountDownLatch go = new CountDownLatch(1);
        try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
            List<Future<Boolean>> futures = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                int index = i;
                futures.add(
                        pool.submit(
                                () -> {
                                    ready.countDown();
                                    assertTrue(go.await(20, TimeUnit.SECONDS));
                                    return action.run(index);
                                }));
            }
            assertTrue(ready.await(20, TimeUnit.SECONDS));
            go.countDown();
            int winner = -1;
            for (int i = 0; i < count; i++) {
                if (futures.get(i).get(30, TimeUnit.SECONDS)) {
                    assertEquals(-1, winner, "multiple commits for a single offer");
                    winner = i;
                }
            }
            assertNotEquals(-1, winner, "no successful transaction");
            return winner;
        }
    }

    @Test
    void anOldNoticeCannotCancelAnotherItemAccountOrDay() throws SQLException {
        var id = UUID.randomUUID();
        var day = java.time.LocalDate.of(2026, 12, 1);
        var row = new WantedBoard.Notice("산호 조각", 63, 4);
        db.txVoid(
                c -> {
                    WantedBoard.save(c, id, day, "항구 고등어", 4);
                    assertFalse(WantedBoard.remove(c, id, day, row));
                    WantedBoard.save(c, id, day, row.item(), 5);
                    assertFalse(WantedBoard.remove(c, id, day, row));
                    WantedBoard.save(c, id, day, row.item(), 4);
                    assertFalse(WantedBoard.remove(c, UUID.randomUUID(), day, row));
                    assertFalse(WantedBoard.remove(c, id, day.plusDays(1), row));
                    assertTrue(WantedBoard.remove(c, id, day, row));
                });
    }

    @Test
    void concurrentBuyersReceiveOneUniqueItemAndOneNetPayout() throws Exception {
        UUID seller = player(START);
        Candidate fish = unique(seller, false);
        Row row = list(seller, fish, 1, 10_000, .01, .05);
        assertEquals(
                java.time.Duration.ofDays(2),
                java.time.Duration.between(row.createdAt(), row.expiresAt()));
        assertEquals(START - 100, balance(seller));
        assertEquals("IN_AUCTION", state(fish));
        List<UUID> buyers = new ArrayList<>();
        for (int i = 0; i < 16; i++) buyers.add(player(START));
        int winner =
                race(
                        buyers.size(),
                        i -> {
                            LedgerError error = buy(row, buyers.get(i));
                            if (error != null)
                                assertTrue(
                                        error == LedgerError.REJECTED
                                                || error == LedgerError.DUPLICATE,
                                        error.name());
                            return error == null;
                        });
        assertEquals("SOLD", value("SELECT state FROM auction_listing WHERE id=?", row.id()));
        assertEquals(
                buyers.get(winner).toString(),
                value(
                        "SELECT buyer FROM auction_sale WHERE listing_id=? AND seller=? AND fee=500 AND price=10000",
                        row.id(),
                        seller));
        for (int i = 0; i < buyers.size(); i++)
            assertEquals(i == winner ? START - 10_000 : START, balance(buyers.get(i)));
        assertEquals(START + 9400, balance(seller));
        String ref = AuctionHouse.ref(row.id());
        assertEquals("3", value("SELECT COUNT(*) FROM ledger WHERE ref_id=?", ref));
        assertEquals("-500", value("SELECT SUM(delta) FROM ledger WHERE ref_id=?", ref));
        assertEquals("1", value("SELECT COUNT(*) FROM mailbox WHERE ref_id=?", ref));
        assertEquals(
                "1200FF17",
                value(
                        "SELECT HEX(item_data) FROM mailbox WHERE uuid=? AND source=? AND ref_id=? AND state='UNCLAIMED'",
                        buyers.get(winner),
                        MailManager.SOURCE_AUCTION_WON,
                        ref));
        assertEquals("ACTIVE", state(fish));
        assertFalse(cancel(row, seller));
        assertNotNull(buy(row, buyers.get(winner)));
        assertEquals(START + 9400, balance(seller));
        assertEquals("1", value("SELECT COUNT(*) FROM mailbox WHERE ref_id=?", ref));
    }

    @Test
    void publicHistoryOnlyIncludesMatchingSoldStacks() throws Exception {
        UUID seller = player(START);
        Candidate item =
                new Candidate(
                        "harbor:item/bait/trades", "bait", "bait", Grade.COMMON, 100, null, false);
        var ids = java.util.Set.of(item.itemId());
        Row active = list(seller, item, 2, 500, 0, 0);
        Row sold = list(seller, item, 3, 1000, 0, .05);
        assertNull(buy(sold, player(START)));
        var result = db.tx(c -> AuctionTradeQuery.read(c, active.id(), 7, ids)).orElseThrow();
        assertEquals(1, result.sales().size());
        assertEquals(1000L, result.sales().getFirst().price());
        assertEquals(3, result.series().getFirst().volume());
        assertEquals(33333L, result.series().getFirst().minUnitCents());
        assertTrue(db.tx(c -> AuctionTradeQuery.read(c, sold.id(), 7, ids)).isEmpty());
        assertTrue(
                db.tx(c -> AuctionTradeQuery.read(c, active.id(), 7, java.util.Set.of()))
                        .isEmpty());
        update("UPDATE auction_listing SET trade_variant='other' WHERE id=?", sold.id());
        assertTrue(
                db.tx(c -> AuctionTradeQuery.read(c, active.id(), 30, ids))
                        .orElseThrow()
                        .sales()
                        .isEmpty());
    }

    @Test
    void listingAndSaleFeesUseTheWholeStackAndOriginalSellerRate() throws Exception {
        checkFees(10_000, .005, .04, 50, 400);
        checkFees(10_001, .01, .03, 101, 300);
        checkFees(19, 0, .05, 0, 0);
        checkFees(101, .005, .04, 1, 4);
    }

    @Test
    void passFeesAndSlotsRespectExistingModifiers() throws SQLException {
        var free = AuctionPass.apply(0, 7, .005, .03);
        var premium = AuctionPass.apply(1, 7, .005, .03);
        var plus = AuctionPass.apply(2, 7, .005, .03);
        assertEquals(7, free.slots());
        assertEquals(10, premium.slots());
        assertEquals(12, plus.slots());
        checkFees(10000, free.listingRate(), free.saleRate(), 50, 300);
        checkFees(10000, premium.listingRate(), premium.saleRate(), 0, 150);
        checkFees(10000, plus.listingRate(), plus.saleRate(), 0, 0);
        var standard = AuctionPass.apply(1, 5, .01, .05);
        checkFees(10000, standard.listingRate(), standard.saleRate(), 0, 250);
    }

    @Test
    void onlyCurrentPassHoldersRotateInTheirCategory() throws SQLException {
        db.txVoid(
                c -> {
                    try (var stmt = c.createStatement()) {
                        stmt.execute(
                                "CREATE TABLE season_pass(uuid UUID NOT NULL, season INT NOT NULL, premium TINYINT NOT NULL, PRIMARY KEY(uuid,season))");
                    }
                });
        UUID a = player(START), b = player(START), old = player(START);
        update("INSERT INTO season_pass VALUES (?,1,2)", a);
        update("INSERT INTO season_pass VALUES (?,1,1)", b);
        update("INSERT INTO season_pass VALUES (?,2,2)", old);
        var one = list(a, BAIT, 1, 100, 0, 0);
        var two = list(a, BAIT, 1, 100, 0, 0);
        var third = list(b, BAIT, 1, 100, 0, 0);
        list(old, BAIT, 1, 100, 0, 0);
        String filter =
                " FROM auction_listing WHERE state='ACTIVE' AND expires_at>CURRENT_TIMESTAMP(3) AND category=?";
        var picks = db.tx(c -> AuctionPass.select(c, 1, filter, List.of("bait"), 0));
        assertEquals(List.of(two.id(), third.id()), List.copyOf(picks.keySet()));
        assertEquals(List.of(2, 1), List.copyOf(picks.values()));
        assertEquals(
                List.of(one.id(), third.id()),
                List.copyOf(
                        db.tx(c -> AuctionPass.select(c, 1, filter, List.of("bait"), 1)).keySet()));
        assertTrue(db.tx(c -> AuctionPass.select(c, 1, filter, List.of("fish"), 1)).isEmpty());
        assertEquals(
                Long.toString(two.id()),
                value(
                        "SELECT id"
                                + filter
                                + " ORDER BY "
                                + AuctionPass.order(picks)
                                + " id DESC LIMIT 1",
                        "bait"));
        assertTrue(cancel(two, a));
        assertEquals(
                List.of(one.id(), third.id()),
                List.copyOf(
                        db.tx(c -> AuctionPass.select(c, 1, filter, List.of("bait"), 0)).keySet()));
    }

    @Test
    void rotationIsCappedAndStable() {
        var rows = new ArrayList<AuctionPass.Candidate>();
        for (int i = 0; i < 10; i++)
            rows.add(new AuctionPass.Candidate(i, "seller" + i, i < 5 ? 1 : 2));
        var picks = AuctionPass.rotate(rows, 0);
        assertEquals(List.of(5L, 6L, 7L, 0L, 1L, 2L), List.copyOf(picks.keySet()));
        assertEquals(
                List.of(8L, 9L, 5L, 3L, 4L, 0L), List.copyOf(AuctionPass.rotate(rows, 1).keySet()));
        assertEquals("", AuctionPass.order(Map.of()));
    }

    private static void checkFees(
            long price, double listingRate, double saleRate, long listingFee, long saleFee)
            throws SQLException {
        UUID seller = player(START), buyer = player(START);
        Row row = list(seller, BAIT, 10, price, listingRate, saleRate);
        assertEquals(START - listingFee, balance(seller));
        assertEquals(10, row.amount());
        assertEquals(1000, row.refPrice());
        assertEquals(saleRate, row.saleFeeRate());
        assertEquals(
                Long.toString(listingFee),
                value("SELECT fee FROM auction_listing WHERE id=?", row.id()));
        assertNull(buy(row, buyer));
        assertEquals(START - price, balance(buyer));
        assertEquals(START + price - listingFee - saleFee, balance(seller));
        assertEquals(
                Long.toString(saleFee),
                value("SELECT fee FROM auction_sale WHERE listing_id=?", row.id()));
        assertEquals(
                saleFee == 0 ? "0" : "1",
                value("SELECT COUNT(*) FROM ledger WHERE uuid=? AND reason='AUCTION_FEE'", seller));
        assertEquals(
                listingFee == 0 ? "0" : "1",
                value(
                        "SELECT COUNT(*) FROM ledger WHERE uuid=? AND reason='AUCTION_LIST_FEE'",
                        seller));
        assertEquals(1, db.tx(c -> AuctionListings.history(c, seller, true, 10)).size());
        assertEquals(1, db.tx(c -> AuctionListings.history(c, buyer, false, 10)).size());
    }

    @Test
    void oneBuyerClickingRepeatedlyIsDebitedOnlyOnce() throws Exception {
        UUID seller = player(START), buyer = player(START);
        Row row = list(seller, BAIT, 1, 200, .01, .05);
        race(8, i -> buy(row, buyer) == null);
        assertEquals(START - 200, balance(buyer));
        assertEquals(START + 188, balance(seller));
        assertEquals("1", value("SELECT COUNT(*) FROM mailbox WHERE uuid=?", buyer));
    }

    @Test
    void freeAndPaidListingsShareOneSlotLock() throws Exception {
        for (int scenario = 0; scenario < 3; scenario++) {
            UUID seller = player(START);
            List<AuctionPosting> posts = new ArrayList<>();
            for (int i = 0; i < 12; i++)
                posts.add(
                        attempt(
                                seller,
                                BAIT,
                                1,
                                200,
                                scenario == 0 || (scenario == 1 && i % 2 == 0) ? 0 : .01,
                                .05,
                                1));
            int winner =
                    race(
                            posts.size(),
                            i -> {
                                LedgerError error = submit(posts.get(i));
                                if (error != null) assertEquals("slots", posts.get(i).reason());
                                return error == null;
                            });
            assertEquals(1, db.tx(c -> AuctionListings.activeCount(c, seller)).intValue());
            assertEquals(START - (posts.get(winner).entries().isEmpty() ? 0 : 2), balance(seller));
        }
    }

    private static void checkRolledBack(Row row, UUID buyer) throws SQLException {
        assertEquals(START - 100, balance(row.seller()));
        assertEquals(START, balance(buyer));
        assertEquals("ACTIVE", value("SELECT state FROM auction_listing WHERE id=?", row.id()));
        assertEquals("0", value("SELECT COUNT(*) FROM auction_sale WHERE listing_id=?", row.id()));
        assertEquals(
                "0",
                value("SELECT COUNT(*) FROM ledger WHERE ref_id=?", AuctionHouse.ref(row.id())));
    }

    @Test
    void cancellationAndSaleAreMutuallyExclusive() throws Exception {
        UUID seller = player(START), buyer = player(START);
        Candidate gear = unique(seller, true);
        Row row = list(seller, gear, 1, 10_000, .01, .05);
        assertFalse(cancel(row, buyer));
        int winner = race(2, i -> i == 0 ? cancel(row, seller) : buy(row, buyer) == null);
        assertEquals("ACTIVE", state(gear));
        assertEquals(
                winner == 0 ? "CANCELLED" : "SOLD",
                value("SELECT state FROM auction_listing WHERE id=?", row.id()));
        assertEquals(winner == 0 ? START - 100 : START + 9400, balance(seller));
        assertEquals(winner == 0 ? START : START - 10_000, balance(buyer));
        assertEquals("1", value("SELECT COUNT(*) FROM mailbox WHERE uuid IN (?,?)", buyer, seller));
        assertEquals(
                "1200FF17",
                value(
                        "SELECT HEX(item_data) FROM mailbox WHERE uuid=?",
                        winner == 0 ? seller : buyer));
        assertFalse(cancel(row, seller));
        assertNotNull(buy(row, buyer));
    }

    @Test
    void onlyExpiredListingsAreReturnedOnceAndExpiredRowsDoNotUseSlots() throws Exception {
        UUID seller = player(START), buyer = player(START);
        Candidate fish = unique(seller, false);
        Row row = list(seller, fish, 1, 10_000, .01, .05);
        assertTrue(
                db.tx(c -> AuctionReturns.returnToSeller(c, row.id(), null, "EXPIRED", 1, true))
                        .isEmpty());
        update(
                "UPDATE auction_listing SET expires_at=CURRENT_TIMESTAMP(3)-INTERVAL 1 SECOND WHERE id=?",
                row.id());
        assertNull(submit(attempt(seller, BAIT, 1, 100, 0, .05, 1)));
        assertEquals(LedgerError.REJECTED, buy(row, buyer));
        race(
                4,
                i ->
                        db.tx(
                                        c ->
                                                AuctionReturns.returnToSeller(
                                                        c, row.id(), null, "EXPIRED", 1, true))
                                .isPresent());
        assertEquals("EXPIRED", value("SELECT state FROM auction_listing WHERE id=?", row.id()));
        assertEquals(START - 100, balance(seller));
        assertEquals(START, balance(buyer));
        assertEquals("ACTIVE", state(fish));
        assertEquals(
                "1",
                value(
                        "SELECT COUNT(*) FROM mailbox WHERE uuid=? AND source='auction_return'",
                        seller));
        assertFalse(cancel(row, seller));
    }

    @Test
    void uniqueItemsCannotBeDuplicatedOrReturnedAgainstAnInvalidLedger() throws SQLException {
        UUID seller = player(START), buyer = player(START);
        Candidate fish = unique(seller, false);
        Candidate other =
                new Candidate(
                        "harbor:fish/other", "다른 어종", "fish", Grade.RARE, 6000, fish.uid(), false);
        for (AuctionPosting invalid :
                List.of(
                        attempt(seller, fish, 2, 10_000, .01, .05, 5),
                        attempt(seller, other, 1, 10_000, .01, .05, 5))) {
            assertEquals(LedgerError.REJECTED, submit(invalid));
        }
        assertEquals(START, balance(seller));
        Row row = list(seller, fish, 1, 10_000, .01, .05);
        assertEquals(LedgerError.REJECTED, submit(attempt(seller, fish, 1, 10_000, .01, .05, 5)));
        update("UPDATE fish_ledger SET state='SOLD' WHERE item_uuid=?", fish.uid());
        assertThrows(SQLException.class, () -> cancel(row, seller));
        AuctionPurchase purchase = new AuctionPurchase(row, buyer, 1, RULES, OK);
        assertThrows(
                SQLException.class,
                () -> db.tx(c -> LEDGER.applyAll(c, purchase.entries(), purchase)));
        checkRolledBack(row, buyer);
        assertEquals("SOLD", state(fish));
        assertEquals("0", value("SELECT COUNT(*) FROM mailbox WHERE uuid IN (?,?)", buyer, seller));
    }

    private static boolean insertMail(UUID id, String source, String ref) throws SQLException {
        return db.tx(c -> MailManager.insert(c, id, 1, "item", ITEM, 0, source, ref, false, null));
    }

    @Test
    void existingMailNeverCountsAsANewDelivery() throws SQLException {
        UUID seller = player(START), buyer = player(START);
        Candidate fish = unique(seller, false);
        Row row = list(seller, fish, 1, 10_000, .01, .05);
        String ref = AuctionHouse.ref(row.id());
        assertTrue(insertMail(buyer, MailManager.SOURCE_AUCTION_WON, ref));
        assertFalse(insertMail(buyer, MailManager.SOURCE_AUCTION_WON, ref));
        AuctionPurchase purchase = new AuctionPurchase(row, buyer, 1, RULES, OK);
        assertThrows(
                SQLException.class,
                () -> db.tx(c -> LEDGER.applyAll(c, purchase.entries(), purchase)));
        assertTrue(insertMail(seller, MailManager.SOURCE_AUCTION_RETURN, ref + ":return"));
        assertThrows(SQLException.class, () -> cancel(row, seller));
        checkRolledBack(row, buyer);
        assertEquals("IN_AUCTION", state(fish));
        assertEquals("2", value("SELECT COUNT(*) FROM mailbox WHERE uuid IN (?,?)", buyer, seller));
    }

    @Test
    void insufficientGoldSelfPurchasesAndStaleOffersAreRejected() throws SQLException {
        UUID seller = player(START), buyer = player(START), poor = player(1);
        assertEquals(
                LedgerError.INSUFFICIENT_FUNDS, submit(attempt(poor, BAIT, 10, 1000, .01, .05, 5)));
        assertEquals("0", value("SELECT COUNT(*) FROM auction_listing WHERE seller=?", poor));
        Row row = list(seller, BAIT, 10, 10_000, .01, .05);
        assertEquals(LedgerError.INSUFFICIENT_FUNDS, buy(row, poor));
        assertEquals(1, balance(poor));
        assertEquals(LedgerError.REJECTED, buy(row, seller));
        update("UPDATE auction_listing SET price=9999 WHERE id=?", row.id());
        assertEquals(LedgerError.REJECTED, buy(row, buyer));
        update("UPDATE auction_listing SET price=10000,item_data=X'12FF' WHERE id=?", row.id());
        assertEquals(LedgerError.REJECTED, buy(row, buyer));
        checkRolledBack(row, buyer);
    }

    @Test
    void heldProceedsAreNetOnlyAndHistoryTracksRelease() throws SQLException {
        UUID seller = player(START), buyer = player(START);
        Row row = list(seller, BAIT, 10, 10_000, .01, .05);
        String ref = AuctionHouse.ref(row.id());
        long before = Instant.now().plusSeconds(86400).toEpochMilli();
        AuctionPurchase purchase =
                new AuctionPurchase(
                        row, buyer, 1, RULES, new FraudMath.Signals(true, 0, 10, false));
        assertTrue(LEDGER.postAll(db, purchase.entries(), purchase).isOk());
        long until =
                Long.parseLong(
                        value(
                                "SELECT CAST(UNIX_TIMESTAMP(hold_until)*1000 AS SIGNED) FROM mailbox WHERE uuid=? AND ref_id=?",
                                seller,
                                ref));
        assertTrue(until >= before && until <= Instant.now().plusSeconds(86400).toEpochMilli());
        assertEquals(START - 100, balance(seller));
        assertEquals(START - 10_000, balance(buyer));
        assertEquals(
                "9500",
                value(
                        "SELECT gold FROM mailbox WHERE uuid=? AND ref_id=? AND state='HELD' AND hold_until IS NOT NULL",
                        seller,
                        ref));
        assertEquals("1", value("SELECT COUNT(*) FROM trade_flag WHERE ref_id=? AND held=1", ref));
        assertEquals("1", value("SELECT COUNT(*) FROM ledger WHERE ref_id=?", ref));
        assertTrue(db.tx(c -> AuctionListings.history(c, seller, true, 10)).getFirst().held());
        update(
                "UPDATE mailbox SET state='UNCLAIMED',hold_until=NULL WHERE uuid=? AND ref_id=? AND state='HELD'",
                seller,
                ref);
        assertFalse(db.tx(c -> AuctionListings.history(c, seller, true, 10)).getFirst().held());
        assertEquals(
                "1",
                value("SELECT COUNT(*) FROM auction_sale WHERE listing_id=? AND held=1", row.id()));
    }

    @Test
    void referencePricesAndGradeSortUseActiveOffersAndCompletedSales() throws SQLException {
        UUID seller = player(START), buyer = player(START);
        Candidate sample =
                new Candidate(
                        "harbor:item/sample", "시세 시험", "material", Grade.COMMON, 100, null, false);
        var empty = db.tx(c -> AuctionListings.priceInfo(c, sample.itemId(), 7));
        assertTrue(empty.lowestUnit().isEmpty());
        assertTrue(empty.averageUnit().isEmpty());
        assertNull(buy(list(seller, sample, 2, 201, .01, .05), buyer));
        assertNull(buy(list(seller, sample, 3, 600, .01, .05), buyer));
        assertTrue(cancel(list(seller, sample, 1, 50, .01, .05), seller));
        list(seller, sample, 5, 501, .01, .05);
        Row fish = list(seller, unique(seller, false), 1, 10_000, .01, .05);
        var info = db.tx(c -> AuctionListings.priceInfo(c, sample.itemId(), 7));
        assertEquals(100, info.lowestUnit().orElseThrow());
        assertEquals(150, info.averageUnit().orElseThrow());
        assertEquals(2, info.sold());
        assertEquals(
                Long.toString(fish.id()),
                value(
                        "SELECT id FROM auction_listing WHERE seller=? AND state='ACTIVE' ORDER BY "
                                + AuctionSort.GRADE.orderBy()
                                + " LIMIT 1",
                        seller));
    }

    @Test
    void thirdHighPriceTradeIsHeldEvenIfBothSidesPreparedBeforeTheSecondSale() throws SQLException {
        UUID a = player(START), b = player(START);
        assertNull(buy(list(a, BAIT, 1, 100, .01, .05), b));
        Row ab = list(a, BAIT, 1, 500, .01, .05);
        Row ba = list(b, BAIT, 1, 500, .01, .05);
        var signals = db.tx(c -> FraudMonitor.signals(c, a, b, 500, 100, false, RULES));
        AuctionPurchase first = new AuctionPurchase(ab, b, 1, RULES, signals);
        AuctionPurchase second = new AuctionPurchase(ba, a, 1, RULES, signals);
        assertTrue(LEDGER.postAll(db, first.entries(), first).isOk());
        assertEquals(LedgerError.REJECTED, Tx.error(LEDGER.postAll(db, second.entries(), second)));
        AuctionPurchase revised = second.revision();
        assertNotNull(revised);
        assertTrue(revised.verdict().hold());
        assertTrue(LEDGER.postAll(db, revised.entries(), revised).isOk());
        assertEquals(
                "475",
                value(
                        "SELECT gold FROM mailbox WHERE uuid=? AND state='HELD' AND ref_id=?",
                        b,
                        AuctionHouse.ref(ba.id())));
        assertEquals(START - 100 - 500 - 5, balance(b));
        assertEquals(START + 95 - 1 - 5 + 475 - 500, balance(a));
    }
}
