package wiki.creeper.harbor.shop.webhook;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URI;
import java.net.http.*;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.*;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.shop.pearl.*;

@Testcontainers(disabledWithoutDocker = true)
class WebPearlsIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static HikariDataSource ds;

    @BeforeAll
    static void setup() {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        ds = new HikariDataSource(cfg);
        for (String module : List.of("common", "economy", "shop"))
            Migrations.migrate(ds, module, WebPearlsIT.class.getClassLoader());
    }

    @AfterAll
    static void close() {
        if (ds != null) ds.close();
    }

    private WebPearls.Receipt run(String action, WebPearls.Request request) throws Exception {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var result = WebPearls.execute(TestPearlTx.open(c), action, request);
            c.commit();
            return result;
        }
    }

    @Test
    void offlineRefundKeepsOtherPayment() throws Exception {
        var player = UUID.randomUUID();
        var a = new WebPearls.Request(player, UUID.randomUUID(), "gr_a0000181", 1000);
        var b = new WebPearls.Request(player, UUID.randomUUID(), "gr_b0000181", 1000);
        run("grant", a);
        run("grant", b);
        run("hold", a);
        run("release", a);
        run("hold", a);
        run("refunded", a);
        run("refunded", a);
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var notices = wiki.creeper.harbor.shop.data.NoticeRepository.takeNotices(c, player);
            assertEquals(2, notices.size());
            assertEquals("WEB_REFUND", notices.getFirst().kind());
            assertEquals(a.ref(), notices.getFirst().detail());
            assertEquals("PEARLS", notices.getLast().kind());
            assertEquals(b.ref(), notices.getLast().detail());
            assertTrue(
                    wiki.creeper.harbor.shop.data.NoticeRepository.takeNotices(c, player)
                            .isEmpty());
            c.commit();
        }
    }

    @Test
    void duplicateAndConflict() throws Exception {
        var r = new WebPearls.Request(UUID.randomUUID(), UUID.randomUUID(), "payapp:1234", 5000);
        try (var pool = Executors.newFixedThreadPool(2)) {
            Callable<WebPearls.Receipt> submit = () -> run("grant", r);
            for (var f : pool.invokeAll(List.of(submit, submit)))
                assertEquals(500, f.get().balance());
        }
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        run(
                                "grant",
                                new WebPearls.Request(
                                        r.player(), UUID.randomUUID(), r.payment(), 5000)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        run(
                                "grant",
                                new WebPearls.Request(
                                        UUID.randomUUID(), r.order(), r.payment(), 5000)));
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        run(
                                "grant",
                                new WebPearls.Request(r.player(), r.order(), r.payment(), 1000)));
        assertEquals("HELD", run("hold", r).state());
        checkWallet(r.player(), r.won() / 10, 0, 0);
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            assertThrows(
                    wiki.creeper.harbor.common.ledger.LedgerException.class,
                    () ->
                            TestPearlTx.open(c)
                                    .apply(
                                            PearlLedger.Change.debit(
                                                    r.player(), 1, LedgerReason.SHOP_BUY, "test")));
            c.rollback();
        }
        assertEquals(0, run("refunded", r).balance());
        assertEquals(0, run("refunded", r).balance());
        assertEquals("REFUNDED", run("grant", r).state());
    }

    @Test
    void spentCannotBeHeld() throws Exception {
        var r = new WebPearls.Request(UUID.randomUUID(), UUID.randomUUID(), "bank:1234", 10000);
        run("grant", r);
        run("hold", r);
        run("release", r);
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            TestPearlTx.open(c)
                    .apply(PearlLedger.Change.debit(r.player(), 1, LedgerReason.SHOP_BUY, "test"));
            c.commit();
        }
        assertTrue(run("status", r).spent());
        assertThrows(IllegalArgumentException.class, () -> run("hold", r));
    }

    @Test
    void refundAttemptFencesOldResponses() throws Exception {
        var r = new WebPearls.Request(UUID.randomUUID(), UUID.randomUUID(), "gr_88888888", 1000);
        var grant = new SiteGrants.Grant("od_88888888", r);
        commit(tx -> SiteGrants.credit(tx, grant));
        var hold = new SiteRefund(grant, 1, "hold");
        assertThrows(IllegalStateException.class, () -> apply(hold));
        try (var c = ds.getConnection();
                var ps =
                        c.prepareStatement(
                                "UPDATE purchases SET detail='DELIVERED od_88888888' WHERE tx_id=?")) {
            ps.setString(1, r.ref());
            ps.executeUpdate();
        }
        assertEquals("held", apply(hold));
        assertEquals("held", apply(hold));
        var release = new SiteRefund(grant, 1, "release");
        assertEquals("released", apply(release));
        checkWallet(r.player(), 0, 100, 0);
        assertEquals("released", apply(release));
        assertThrows(IllegalStateException.class, () -> apply(hold));
        assertEquals("held", apply(new SiteRefund(grant, 2, "hold")));
        assertThrows(IllegalStateException.class, () -> apply(release));
        assertThrows(
                IllegalStateException.class, () -> apply(new SiteRefund(grant, 1, "refunded")));
        assertEquals("released", apply(new SiteRefund(grant, 2, "release")));
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            TestPearlTx.open(c)
                    .apply(
                            PearlLedger.Change.debit(
                                    r.player(), 1, LedgerReason.SHOP_BUY, "one-pearl"));
            c.commit();
        }
        var denied = new SiteRefund(grant, 3, "hold");
        assertEquals("spent", apply(denied));
        assertEquals("spent", apply(denied));
        assertEquals(99, run("status", r).remaining());
    }

    private String apply(SiteRefund job) throws Exception {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            String result = job.apply(TestPearlTx.open(c)).result();
            c.commit();
            return result;
        }
    }

    @Test
    void refundLettersFollowTransitionsAcrossAttempts() throws Exception {
        try (var c = ds.getConnection()) {
            for (int i = 0; i < 30; i++) {
                var pending = PearlDiscord.read(c);
                if (pending.isEmpty()) break;
                PearlDiscord.mark(c, pending);
            }
        }
        var obj =
                com.google.gson.JsonParser.parseString(
                                """
            {"orderId":"od_4xx5yy88","id":"gr_6644ffee","pearls":100,"status":"delivered"}
            """)
                        .getAsJsonObject();
        var player = UUID.randomUUID();
        obj.addProperty("uuid", player.toString());
        var grant = SiteGrants.Grant.parse(obj);
        commit(tx -> SiteGrants.credit(tx, grant));
        var queue = new com.google.gson.JsonObject();
        queue.add("grants", new com.google.gson.JsonArray());
        var refunds = new com.google.gson.JsonArray();
        refunds.add(obj);
        queue.add("refunds", refunds);
        var response = new com.google.gson.JsonObject();
        response.add("grant", obj);
        response.addProperty("accepted", true);
        try (var sync =
                new SiteGrants(
                        this::commit,
                        path -> path.isEmpty() ? queue : response,
                        msg -> fail(msg))) {
            sync.ack(grant);
            for (int attempt = 1; attempt <= 3; attempt++) {
                if (attempt == 2) {
                    obj.addProperty("releaseType", "admin_rejected");
                    obj.addProperty("rejectReason", "신청 정보가\n일치하지 않습니다. 100%");
                }
                if (attempt == 3) obj.addProperty("releaseType", "user_withdrawn");
                obj.addProperty("attempt", attempt);
                for (var action : List.of("hold", "release")) {
                    obj.addProperty("action", action);
                    sync.poll();
                    sync.poll();
                    boolean held = action.equals("hold");
                    checkWallet(player, held ? 100 : 0, held ? 0 : 100, 0);
                }
            }
            commit(
                    tx -> {
                        tx.apply(
                                PearlLedger.Change.debit(
                                        player, 1, LedgerReason.SHOP_BUY, "letter-test"));
                        return List.of();
                    });
            obj.addProperty("attempt", 4);
            obj.addProperty("action", "hold");
            sync.poll();
        }
        try (var c = ds.getConnection()) {
            var events = new java.util.ArrayList<PearlDiscord.Notice>();
            for (int i = 0; i < 8; i++) {
                var pending = PearlDiscord.read(c);
                if (pending.isEmpty()) break;
                assertEquals(pending, PearlDiscord.read(c));
                assertTrue(pending.size() <= 10);
                events.addAll(pending.stream().filter(n -> n.key().startsWith("r:")).toList());
                PearlDiscord.mark(c, pending);
            }
            assertEquals(
                    List.of("HOLD", "RELEASE", "HOLD", "REJECTED", "HOLD", "WITHDRAWN", "SPENT"),
                    events.stream().map(PearlDiscord.Notice::state).toList());
            assertTrue(events.get(0).title().contains("신청 접수"));
            assertTrue(events.get(0).text().contains("환불 잠금 100개"));
            assertTrue(events.get(3).title().contains("관리자 거절"));
            assertTrue(events.get(3).text().contains("신청 정보가 일치하지 않습니다. 100%"));
            assertTrue(events.get(5).title().contains("사용자 철회"));
            assertTrue(events.get(5).text().contains("환불 잠금 0개"));
            for (var n : events)
                if (!n.state().equals("REJECTED")) assertFalse(n.text().contains("신청 정보"));
            assertFalse(PearlDiscord.payload(events).contains(player.toString()));
            assertTrue(PearlDiscord.read(c).isEmpty());
        }
        try (var c = ds.getConnection();
                var ps =
                        c.prepareStatement(
                                "SELECT source,letter_body,state,gold,item_data,letter_sender FROM mailbox WHERE uuid=? ORDER BY id")) {
            ps.setString(1, player.toString());
            try (var rs = ps.executeQuery()) {
                int releases = 0;
                for (var expected :
                        List.of(
                                "pearl_receipt",
                                "pearl_hold",
                                "pearl_release",
                                "pearl_hold",
                                "pearl_release",
                                "pearl_hold",
                                "pearl_release")) {
                    assertTrue(rs.next());
                    assertEquals(expected, rs.getString(1));
                    if ("pearl_release".equals(expected)) {
                        releases++;
                        switch (releases) {
                            case 1 -> assertTrue(rs.getString(6).endsWith("진주 잠금 해제"));
                            case 2 -> {
                                assertTrue(rs.getString(6).endsWith("환불 신청 거절"));
                                assertTrue(
                                        rs.getString(2).contains("거절 사유: 신청 정보가 일치하지 않습니다. 100%"));
                                assertTrue(rs.getString(2).contains("1,000원"));
                            }
                            case 3 -> {
                                assertTrue(rs.getString(6).endsWith("환불 신청 철회"));
                                assertTrue(rs.getString(2).contains("철회했습니다"));
                            }
                        }
                    }
                    if (!rs.getString(6).endsWith("환불 신청 거절"))
                        assertFalse(rs.getString(2).contains("신청 정보"));
                    assertTrue(rs.getString(2).contains("100개"));
                    assertTrue(rs.getString(2).contains(grant.order()));
                    assertEquals("LETTER", rs.getString(3));
                    assertEquals(0, rs.getLong(4));
                    assertNull(rs.getBytes(5));
                }
                assertFalse(rs.next());
            }
        }
    }

    @Test
    void publicReasonIsOptionalAndBounded() {
        var item = new com.google.gson.JsonObject();
        item.addProperty("reason", "private");
        assertTrue(SiteGrants.rejectionReason(item).contains("운영진"));
        item.addProperty("rejectReason", "  \n ");
        assertTrue(SiteGrants.rejectionReason(item).contains("운영진"));
        item.addProperty("rejectReason", "🦪".repeat(201));
        assertEquals("🦪".repeat(199) + "…", SiteGrants.rejectionReason(item));
    }

    @Test
    void paymentMethodCompatibility() {
        var reply = new com.google.gson.JsonObject();
        for (String method : List.of("card", "phone", "naverpay", "applepay")) {
            reply.addProperty("paymentProvider", method);
            assertEquals(method, SiteGrants.paymentMethod(reply));
            reply.addProperty("paymentProvider", "payapp");
            reply.addProperty("paymentMethod", method);
            assertEquals(method, SiteGrants.paymentMethod(reply));
        }
        reply.addProperty("paymentMethod", "unknown");
        assertEquals("payapp", SiteGrants.paymentMethod(reply));
        reply.addProperty("paymentProvider", "bank");
        reply.addProperty("paymentMethod", "phone");
        assertEquals("bank", SiteGrants.paymentMethod(reply));
    }

    private void checkWallet(UUID player, long held, long available, int letters) throws Exception {
        try (var c = ds.getConnection();
                var ps =
                        c.prepareStatement(
                                "SELECT letter_body,source,state,gold,item_data FROM mailbox WHERE uuid=? AND source='pearl_refund'")) {
            var view = wiki.creeper.harbor.shop.data.ShopRepository.walletView(c, player);
            assertEquals(held, view.held());
            assertEquals(available, view.available());
            ps.setString(1, player.toString());
            try (var rs = ps.executeQuery()) {
                if (letters == 1) {
                    assertTrue(rs.next());
                    assertTrue(rs.getString(1).contains("9,900원"));
                    assertTrue(rs.getString(1).contains("990개"));
                    assertTrue(rs.getString(1).contains("od_"));
                    assertEquals("LETTER", rs.getString(3));
                    assertEquals(0, rs.getLong(4));
                    assertNull(rs.getBytes(5));
                }
                assertFalse(rs.next());
            }
        }
    }

    @Test
    void httpAuth() throws Exception {
        String secret = "x".repeat(48);
        try (var ep = new PearlEndpoint(0, secret, (action, id, body) -> "ok");
                var client = HttpClient.newHttpClient()) {
            var b =
                    HttpRequest.newBuilder(
                                    URI.create(
                                            "http://127.0.0.1:"
                                                    + ep.port()
                                                    + "/internal/pearls/balance"))
                            .POST(
                                    HttpRequest.BodyPublishers.ofString(
                                            "{\"player\":\"" + UUID.randomUUID() + "\"}"));
            assertEquals(
                    403, client.send(b.build(), HttpResponse.BodyHandlers.ofString()).statusCode());
            assertEquals(
                    200,
                    client.send(
                                    b.header("Authorization", "Bearer " + secret).build(),
                                    HttpResponse.BodyHandlers.ofString())
                            .statusCode());
        }
    }

    private List<SiteGrants.Grant> commit(SiteGrants.Work work) throws java.sql.SQLException {
        try (var c = ds.getConnection()) {
            c.setAutoCommit(false);
            var result = work.pending(TestPearlTx.open(c));
            c.commit();
            return result;
        }
    }

    @Test
    void lostAckAndCancellation() throws Exception {
        var player = UUID.randomUUID();
        var obj = new com.google.gson.JsonObject();
        obj.addProperty("uuid", player.toString().replace("-", ""));
        obj.addProperty("orderId", "od_aBcd-12_");
        obj.addProperty("id", "gr_abCdEF09");
        obj.addProperty("status", "pending");
        obj.addProperty("pearls", 501);
        var batch = new com.google.gson.JsonObject();
        var entries = new com.google.gson.JsonArray();
        entries.add(obj);
        batch.add("grants", entries);
        var alerts = new java.util.ArrayList<String>();
        try (var sync =
                new SiteGrants(
                        this::commit,
                        path -> {
                            if (!path.isEmpty()) throw new java.io.IOException();
                            return batch;
                        },
                        alerts::add)) {
            sync.poll();
        }
        var request = SiteGrants.Grant.parse(obj).request();
        assertEquals(501, run("status", request).balance());
        assertEquals(1, commit(SiteGrants::pending).size());
        entries.remove(0);
        obj.addProperty("status", "canceled");
        var result = new com.google.gson.JsonObject();
        result.add("grant", obj);
        try (var sync =
                new SiteGrants(
                        this::commit, path -> path.isEmpty() ? batch : result, alerts::add)) {
            sync.poll();
            sync.poll();
        }
        assertTrue(commit(SiteGrants::pending).isEmpty());
        assertEquals("HELD", run("status", request).state());
        try (var c = ds.getConnection();
                var ps = c.prepareStatement("SELECT count(*) FROM mailbox WHERE uuid=?")) {
            ps.setString(1, request.player().toString());
            try (var rs = ps.executeQuery()) {
                assertTrue(rs.next());
                assertEquals(0, rs.getInt(1));
            }
        }
        assertEquals(501, run("status", request).balance());
        assertTrue(alerts.stream().anyMatch(s -> s.contains("회수")));
    }

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
            named = "PEARL_NODE_SITE",
            matches = ".+")
    void realWebsite() throws Exception {
        var proc =
                new ProcessBuilder(
                                "node",
                                "../tools/pearl-api/fixture.cjs",
                                System.getenv("PEARL_NODE_SITE"))
                        .redirectError(ProcessBuilder.Redirect.INHERIT)
                        .start();
        try (var input = proc.inputReader();
                var client = HttpClient.newHttpClient()) {
            String url = "http://127.0.0.1:" + Integer.parseInt(input.readLine()) + "/api/grants";
            var alerts = new java.util.ArrayList<String>();
            SiteGrants.Transport http =
                    path -> {
                        var b =
                                HttpRequest.newBuilder(URI.create(url + path))
                                        .timeout(java.time.Duration.ofSeconds(5))
                                        .header(
                                                "Authorization",
                                                "Bearer fixture-test-credential-not-live");
                        if (!path.isEmpty()) b.POST(HttpRequest.BodyPublishers.noBody());
                        var response = client.send(b.build(), HttpResponse.BodyHandlers.ofString());
                        assertEquals(200, response.statusCode());
                        return com.google.gson.JsonParser.parseString(response.body())
                                .getAsJsonObject();
                    };
            try (var sync = new SiteGrants(this::commit, http, alerts::add)) {
                var list = http.call("").getAsJsonArray("grants");
                assertEquals(2, list.size());
                var request = SiteGrants.Grant.parse(list.get(0).getAsJsonObject()).request();
                sync.poll();
                sync.poll();
                assertEquals(List.of(), alerts);
                assertEquals(990, run("status", request).pearls());
                var bank = SiteGrants.Grant.parse(list.get(1).getAsJsonObject()).request();
                assertEquals(501, run("status", bank).pearls());
                assertEquals(1491, run("status", request).balance());
                try (var c = ds.getConnection();
                        var ps =
                                c.prepareStatement(
                                        "SELECT state,letter_body,gold,item_data FROM mailbox WHERE uuid=? AND source='pearl_receipt' ORDER BY id")) {
                    ps.setString(1, request.player().toString());
                    try (var rs = ps.executeQuery()) {
                        assertTrue(rs.next());
                        assertEquals("LETTER", rs.getString(1));
                        assertTrue(rs.getString(2).contains("9,900원"));
                        assertTrue(rs.getString(2).contains("990개"));
                        assertEquals(0, rs.getLong(3));
                        assertNull(rs.getBytes(4));
                        assertTrue(rs.next());
                        assertTrue(rs.getString(2).contains("501개"));
                        assertFalse(rs.next());
                    }
                }
                assertTrue(http.call("").getAsJsonArray("grants").isEmpty());
                if (http.call("").has("refunds")) {
                    assertTrue(http.call("/fixture-refund").get("queued").getAsBoolean());
                    sync.poll();
                    assertEquals("HELD", run("status", request).state());
                    checkWallet(request.player(), 990, 501, 0);
                    var replay = http.call("");
                    sync.poll();
                    try (var duplicate =
                            new SiteGrants(
                                    this::commit,
                                    path -> {
                                        if (path.isEmpty()) return replay;
                                        var ok = new com.google.gson.JsonObject();
                                        ok.addProperty("accepted", true);
                                        return ok;
                                    },
                                    alerts::add)) {
                        duplicate.poll();
                    }
                    checkWallet(request.player(), 0, 501, 1);
                    sync.poll();
                    assertEquals("REFUNDED", run("status", request).state());
                    assertEquals(501, run("status", bank).balance());
                    assertEquals(501, run("status", bank).remaining());
                    assertTrue(http.call("").getAsJsonArray("refunds").isEmpty());
                    assertEquals(List.of(), alerts);
                }
                assertTrue(commit(SiteGrants::pending).isEmpty());
            }
        } finally {
            proc.destroy();
        }
    }

    @Test
    void scopedSecret(@org.junit.jupiter.api.io.TempDir java.nio.file.Path dir) throws Exception {
        var file = dir.resolve("token");
        String value = "test-only-".repeat(4);
        assertEquals(value, SiteGrants.readToken("", value));
        assertThrows(
                IllegalArgumentException.class, () -> SiteGrants.readToken(file.toString(), value));
        java.nio.file.Files.writeString(file, value + "\r\n");
        assertEquals(value, SiteGrants.readToken(file.toString(), null));
        java.nio.file.Files.writeString(file, "bad\n" + value);
        assertThrows(
                IllegalArgumentException.class, () -> SiteGrants.readToken(file.toString(), value));
    }

    @Test
    void discordUsesBalancesAtEachCommit() throws Exception {
        try (var c = ds.getConnection()) {
            for (int i = 0; i < 30; i++) {
                var batch = PearlDiscord.read(c);
                if (batch.isEmpty()) break;
                PearlDiscord.mark(c, batch);
            }
            var obj =
                    com.google.gson.JsonParser.parseString(
                                    """
            {"orderId":"od_1234AbcD","id":"gr_22xx00yy","player":"Zephyr","paymentProvider":"bank","pearls":100,"status":"delivered"}
            """)
                            .getAsJsonObject();
            obj.addProperty("uuid", UUID.randomUUID().toString());
            var grant = SiteGrants.Grant.parse(obj);
            var request = grant.request();
            commit(tx -> SiteGrants.credit(tx, grant));
            assertTrue(PearlDiscord.read(c).isEmpty());
            var response = new com.google.gson.JsonObject();
            response.add("grant", obj);
            try (var sync = new SiteGrants(this::commit, path -> response, msg -> fail(msg))) {
                sync.ack(grant);
            }
            commit(
                    tx -> {
                        tx.apply(
                                PearlLedger.Change.credit(
                                        request.player(),
                                        25,
                                        LedgerReason.ADMIN_GRANT,
                                        "free",
                                        false));
                        tx.apply(
                                PearlLedger.Change.debit(
                                        request.player(), 26, LedgerReason.SHOP_BUY, "mixed"));
                        return List.of();
                    });
            var batch = PearlDiscord.read(c);
            assertEquals(3, batch.size());
            var credit = batch.getFirst().text();
            assertTrue(
                    credit.contains("Zephyr")
                            && credit.contains("계좌이체")
                            && credit.contains("우편 발송**　✅ 완료"),
                    credit);
            assertTrue(credit.contains("유료 100개 · 무료 0개"), credit);
            assertTrue(batch.get(1).text().contains("유료 100개 · 무료 25개"));
            assertTrue(batch.get(2).text().contains("유료 -1개 · 무료 -25개"));
            assertTrue(batch.get(2).text().contains("유료 99개 · 무료 0개"));
            assertTrue(PearlDiscord.payload(batch).contains("Creeper Land · 후원 시스템"));
            PearlDiscord.mark(c, batch);
            assertTrue(PearlDiscord.read(c).isEmpty());
        }
    }

    @Test
    void discordChecksCommittedChanges() throws Exception {
        try (var c = ds.getConnection()) {
            for (int i = 0; i < 10; i++) {
                var existing = PearlDiscord.read(c);
                if (existing.isEmpty()) break;
                PearlDiscord.mark(c, existing);
            }
            assertTrue(PearlDiscord.read(c).isEmpty());
        }
        var r = new WebPearls.Request(UUID.randomUUID(), UUID.randomUUID(), "payapp:998877", 5000);
        run("grant", r);
        try (var c = ds.getConnection()) {
            var first = PearlDiscord.read(c);
            assertEquals(1, first.size());
            assertEquals("🟢 후원 완료", first.getFirst().title());
            assertTrue(first.getFirst().text().contains("페이앱"));
            assertTrue(first.getFirst().text().contains("유료 500개 · 무료 0개"));
            assertFalse(first.getFirst().text().contains("우편 발송"));
            var json = PearlDiscord.payload(first);
            assertFalse(json.contains(r.player().toString()));
            assertFalse(json.contains(r.payment()));
            assertTrue(json.contains("allowed_mentions"));
            assertEquals(first, PearlDiscord.read(c));
            PearlDiscord.mark(c, first);
            assertTrue(PearlDiscord.read(c).isEmpty());
            run("hold", r);
            assertTrue(PearlDiscord.read(c).isEmpty());
            run("refunded", r);
            var refund = PearlDiscord.read(c);
            assertEquals(1, refund.size());
            assertEquals("🔴 후원 환불 완료", refund.getFirst().title());
            assertTrue(refund.getFirst().text().contains("-500개"));
            assertTrue(refund.getFirst().text().contains("사용 이력**　없음"));
            assertTrue(refund.getFirst().text().contains("총 0개"));
        }
    }
}
