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
            String result = job.apply(TestPearlTx.open(c));
            c.commit();
            return result;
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
                    sync.poll();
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
            assertEquals(2, first.size());
            assertTrue(first.stream().anyMatch(n -> n.title().equals("후원 완료")));
            assertTrue(first.stream().anyMatch(n -> n.title().equals("후원 진주 지급")));
            var json = PearlDiscord.payload(first);
            assertFalse(json.contains(r.player().toString()));
            assertFalse(json.contains(r.payment()));
            assertTrue(json.contains("allowed_mentions"));
            assertEquals(first, PearlDiscord.read(c));
            PearlDiscord.mark(c, first);
            assertTrue(PearlDiscord.read(c).isEmpty());
            run("hold", r);
            assertTrue(PearlDiscord.read(c).stream().anyMatch(n -> n.title().contains("보류")));
            run("refunded", r);
            assertTrue(PearlDiscord.read(c).stream().anyMatch(n -> n.title().contains("환불 완료")));
        }
    }
}
