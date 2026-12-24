package wiki.creeper.harbor.core.api.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class FriendPostTest {
    @Test
    void requiresExplicitPositiveQuota() {
        assertEquals(0, FriendPost.dailyLimit(Balance.of(Map.of())));
        for (String raw : new String[] {"0", "-1", "invalid"}) {
            assertEquals(
                    0, FriendPost.dailyLimit(Balance.of(Map.of("social.mail.daily_limit", raw))));
        }
        assertEquals(5, FriendPost.dailyLimit(Balance.of(Map.of("social.mail.daily_limit", "5"))));
    }

    @Test
    void disabledMailDoesNotTouchTheDatabase() throws SQLException {
        for (int limit : new int[] {0, -1}) {
            assertTrue(
                    FriendPost.deliver(
                                    null,
                                    UUID.randomUUID(),
                                    "Captain",
                                    "Sailor",
                                    "hi",
                                    1,
                                    LocalDate.of(2026, 1, 1),
                                    limit)
                            .isEmpty());
        }
    }
}
