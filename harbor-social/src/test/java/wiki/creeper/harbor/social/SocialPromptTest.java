package wiki.creeper.harbor.social;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;

class SocialPromptTest {
    @Test
    void nicknamesMustBeSinglePlayerNames() {
        for (String name : List.of("x", "Harbor_7", "0123456789ABCDEF")) {
            assertTrue(SocialPrompt.valid(name, false));
        }
        for (String input :
                List.of("", " ", "A B", "A\nB", "0123456789ABCDEFG", "/친구", "<green>")) {
            assertFalse(SocialPrompt.valid(input, false));
        }
    }

    @Test
    void codesAcceptSixLettersAndDigitsWithoutCommandSyntax() {
        assertTrue(SocialPrompt.valid("ABC234", true));
        assertTrue(SocialPrompt.valid("abc234", true));
        for (String input : List.of("ABCDE", "ABCDE23", "AB_234", "AB 234", "/ABC23")) {
            assertFalse(SocialPrompt.valid(input, true));
        }
    }
}
