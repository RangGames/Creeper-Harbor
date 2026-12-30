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
        for (String module : List.of("common", "shop"))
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

    @Test
    @org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable(
            named = "PEARL_PYTHON",
            matches = ".+")
    void webBridge() throws Exception {
        try (var ep =
                new PearlEndpoint(
                        0,
                        "c".repeat(44),
                        (action, player, body) -> {
                            try (var c = ds.getConnection()) {
                                c.setAutoCommit(false);
                                if ("balance".equals(action))
                                    return wiki.creeper.harbor.shop.data.ShopRepository.wallet(
                                            c, player);
                                var receipt =
                                        WebPearls.execute(
                                                TestPearlTx.open(c),
                                                action,
                                                PearlEndpoint.parse(player, body));
                                c.commit();
                                return receipt;
                            }
                        })) {
            var child =
                    new ProcessBuilder(
                                    System.getenv("PEARL_PYTHON"),
                                    "-B",
                                    "../tools/pearl-api/probe.py",
                                    String.valueOf(ep.port()))
                            .redirectErrorStream(true)
                            .start();
            assertTrue(child.waitFor(30, java.util.concurrent.TimeUnit.SECONDS));
            assertEquals(
                    0,
                    child.exitValue(),
                    new String(
                            child.getInputStream().readAllBytes(),
                            java.nio.charset.StandardCharsets.UTF_8));
        }
    }
}
