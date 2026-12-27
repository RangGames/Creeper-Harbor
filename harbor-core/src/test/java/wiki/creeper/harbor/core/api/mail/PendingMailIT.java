package wiki.creeper.harbor.core.api.mail;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.Migrations;

@Testcontainers(disabledWithoutDocker = true)
class PendingMailIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");
    private static Database db;

    @BeforeAll
    static void setup() throws Exception {
        var cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        var pool = new HikariDataSource(cfg);
        db = Database.wrap(pool);
        var loader = PendingMailIT.class.getClassLoader();
        for (var module : List.of("common", "core")) {
            Migrations.migrate(pool, module, loader);
        }
        // Economy owns the mailbox schema and is not a runtime dependency of this module.
        URL resources = Path.of("..", "harbor-economy", "src", "main", "resources").toUri().toURL();
        try (var schema = new URLClassLoader(new URL[] {resources}, loader)) {
            Migrations.migrate(
                    pool,
                    "economy",
                    loader.getResource("db/migration/economy/V1__economy.sql") == null
                            ? schema
                            : loader);
        }
    }

    @AfterAll
    static void close() {
        if (db != null) db.close();
    }

    @Test
    void lookupRequiresTheFullRecipientKeyAndALiveUnclaimedItem() throws SQLException {
        UUID owner = UUID.randomUUID();
        String source = "treasure", ref = "salvage:" + UUID.randomUUID();
        db.txVoid(
                c -> {
                    var data = new byte[] {1, 2, 3};
                    MailManager.insert(c, owner, 1, "item", null, 0, source, ref, false, null);
                    MailManager.insert(c, owner, 1, "item", null, 0, source, "held", true, null);
                    MailManager.insert(c, owner, 1, "gold", null, 25, source, "gold", false, null);
                    assertTrue(MailManager.pendingItem(c, owner, source, ref).isEmpty());
                    // Attach opaque test bytes separately. The real insert logs a description
                    // using the Paper server's item codec when bytes are already present.
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET item_data=? WHERE uuid=? AND kind='item'")) {
                        ps.setBytes(1, data);
                        ps.setString(2, owner.toString());
                        assertEquals(2, ps.executeUpdate());
                    }
                    assertTrue(
                            MailManager.pendingItem(c, UUID.randomUUID(), source, ref).isEmpty());
                    assertTrue(MailManager.pendingItem(c, owner, "auction_won", ref).isEmpty());
                    for (var other : List.of("held", "absent", "gold")) {
                        assertTrue(MailManager.pendingItem(c, owner, source, other).isEmpty());
                    }
                    var mail = MailManager.pendingItem(c, owner, source, ref).orElseThrow();
                    assertArrayEquals(
                            data,
                            java.util.Base64.getDecoder()
                                    .decode(java.util.Objects.requireNonNull(mail.itemData())));
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET expires_at=NOW()-INTERVAL 1 DAY WHERE id=?")) {
                        ps.setLong(1, mail.id());
                        ps.executeUpdate();
                    }
                    assertTrue(MailManager.pendingItem(c, owner, source, ref).isEmpty());
                    try (var ps =
                            c.prepareStatement(
                                    "UPDATE mailbox SET expires_at=NULL,state='CLAIMED' WHERE id=?")) {
                        ps.setLong(1, mail.id());
                        ps.executeUpdate();
                    }
                    assertTrue(MailManager.pendingItem(c, owner, source, ref).isEmpty());
                });
    }
}
