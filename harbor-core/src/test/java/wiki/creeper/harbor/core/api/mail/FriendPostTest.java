package wiki.creeper.harbor.core.api.mail;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.PlayerRef;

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
    void commandAndDialogShareTheSameNormalizedBodyRules() {
        int max = FriendPost.maxLength(Balance.of(Map.of("social.bottle.max_length", "3")));
        String normalized = LetterText.normalize("  안<br>녕  ");
        assertEquals("안\n녕", normalized);
        assertTrue(FriendPost.valid(normalized, max));
        assertTrue(FriendPost.valid("안녕🎣", max));
        assertFalse(FriendPost.valid("  ", max));
        assertFalse(FriendPost.valid("안녕해요", max));
        assertFalse(FriendPost.valid("§a조", max));
        assertFalse(FriendPost.valid("x\n".repeat(41) + "x", 500));
        assertFalse(FriendPost.valid("x".repeat(501), 600));
        assertTrue(FriendPost.valid("<gold>그대로", 50));
    }

    @Test
    void manualLookupUsesTheSameFriendsAndQuotaAsThePicker() {
        var friend = new PlayerRef(UUID.randomUUID(), "First_Mate");
        var contacts = new FriendPost.Contacts(List.of(friend), false, 4);
        assertEquals(friend, contacts.named("first_mate").orElseThrow());
        assertTrue(contacts.named("Stranger").isEmpty());
        assertTrue(contacts.named("First_Mate /우편함").isEmpty());
        assertEquals(2, contacts.remaining(6));
        assertEquals(0, contacts.remaining(4));
        assertEquals(0, contacts.remaining(1));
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
