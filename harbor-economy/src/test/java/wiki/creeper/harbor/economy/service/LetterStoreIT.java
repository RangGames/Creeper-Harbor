package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.sql.*;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import org.testcontainers.mariadb.MariaDBContainer;
import wiki.creeper.harbor.common.db.Migrations;

@Testcontainers(disabledWithoutDocker = true)
class LetterStoreIT {
    @Container static final MariaDBContainer DB = new MariaDBContainer("mariadb:11.4");

    @Test
    void lettersAndGiftsAreIndependent() throws SQLException {
        HikariConfig cfg = new HikariConfig();
        cfg.setJdbcUrl(DB.getJdbcUrl());
        cfg.setUsername(DB.getUsername());
        cfg.setPassword(DB.getPassword());
        try (var ds = new HikariDataSource(cfg)) {
            Migrations.migrate(ds, "common", getClass().getClassLoader());
            Migrations.migrate(ds, "economy", getClass().getClassLoader());
            UUID a = UUID.randomUUID(), b = UUID.randomUUID();
            try (var c = ds.getConnection();
                    var st = c.createStatement()) {
                LetterStore.deliver(c, a, 1, "letter", null, 0, "관리자", "안녕", 0);
                LetterStore.deliver(c, a, 1, "gold", null, 100, "관리자", "보상", 7);
                LetterStore.deliver(c, b, 1, "item", new byte[] {1}, 0, "관리자", "이벤트", 0);
                LetterStore.deliver(c, a, 1, "item", new byte[] {2}, 0, "관리자", "기한", 1);
                assertEquals(0, LetterStore.markRead(c, b, 1));
                assertEquals(1, LetterStore.markRead(c, a, 1));
                assertEquals(0, LetterStore.markRead(c, a, 1));
                assertEquals(2, LetterStore.markRead(c, a, 0));
                assertEquals(1, LetterStore.markRead(c, b, 0));
                try (var rs = st.executeQuery("SELECT id,expires_at FROM mailbox ORDER BY id")) {
                    assertTrue(rs.next());
                    assertNull(rs.getTimestamp(2));
                    assertTrue(rs.next());
                    assertNotNull(rs.getTimestamp(2));
                }
                st.executeUpdate("UPDATE mailbox SET expires_at=CURRENT_TIMESTAMP(3) WHERE id=4");
                try (var ps = c.prepareStatement(LetterStore.CLAIM)) {
                    ps.setString(2, a.toString());
                    for (int id : new int[] {1, 3, 4}) {
                        ps.setLong(1, id);
                        assertEquals(0, ps.executeUpdate());
                    }
                    ps.setLong(1, 2);
                    assertEquals(1, ps.executeUpdate());
                    assertEquals(0, ps.executeUpdate());
                    ps.setLong(1, 3);
                    ps.setString(2, b.toString());
                    assertEquals(1, ps.executeUpdate());
                }
                checkFriendPost(c, a, b);
            }
        }
    }

    private static void checkFriendPost(Connection c, UUID a, UUID b) throws SQLException {
        var day = java.time.LocalDate.of(2026, 12, 17);
        try (var st = c.createStatement()) {
            st.execute("CREATE TEMPORARY TABLE social_friend(a UUID,b UUID,PRIMARY KEY(a,b))");
            st.execute(
                    "CREATE TEMPORARY TABLE social_block(owner UUID,target UUID,PRIMARY KEY(owner,target))");
            st.execute("INSERT INTO players(uuid,name) VALUES ('" + b + "','Sailor')");
            assertTrue(FriendPost.deliver(c, a, "Captain", "Sailor", "hi", 1, day, 1).isEmpty());
            st.execute("INSERT INTO social_friend VALUES ('" + b + "','" + a + "')");
            FriendPost.accept(c, b, false);
            assertTrue(FriendPost.deliver(c, a, "Captain", "Sailor", "hi", 1, day, 1).isEmpty());
            FriendPost.accept(c, b, true);
            st.execute("INSERT INTO social_block VALUES ('" + b + "','" + a + "')");
            assertTrue(FriendPost.deliver(c, a, "Captain", "Sailor", "hi", 1, day, 1).isEmpty());
            st.execute("DELETE FROM social_block");
            assertEquals(
                    b,
                    FriendPost.deliver(c, a, "Captain", "Sailor", "hi", 1, day, 1).orElseThrow());
            assertTrue(FriendPost.deliver(c, a, "Captain", "Sailor", "again", 1, day, 1).isEmpty());
            assertEquals(
                    b,
                    FriendPost.deliver(c, a, "Captain", "Sailor", "tomorrow", 1, day.plusDays(1), 1)
                            .orElseThrow());
            try (var rs =
                    st.executeQuery(
                            "SELECT COUNT(*) FROM mailbox WHERE source='friend' AND state='LETTER' AND gold=0 AND item_data IS NULL")) {
                assertTrue(rs.next());
                assertEquals(2, rs.getInt(1));
            }
        }
    }
}
