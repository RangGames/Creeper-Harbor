package wiki.creeper.harbor.common.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class WordFilterTest {

    private final WordFilter filter = WordFilter.of(List.of("Bad", "나쁜말"));

    @Test
    void masksCaseInsensitively() {
        assertEquals("a *** BOY ***", filter.mask("a bad BOY BAD"));
        assertEquals("이건 *** 이다", filter.mask("이건 나쁜말 이다"));
        assertEquals("clean", filter.mask("clean"));
    }

    @Test
    void matchesNamesIgnoringSeparators() {
        assertTrue(filter.matches("xBADx"));
        assertTrue(filter.matches("b.a d"));
        assertTrue(filter.matches("나 쁜_말"));
        assertFalse(filter.matches("good"));
        assertFalse(WordFilter.EMPTY.matches("bad"));
    }

    @Test
    void parsesPublishedList() {
        assertTrue(WordFilter.parse("[\"bad\", \"\"]").matches("bad"));
        assertEquals(WordFilter.EMPTY, WordFilter.parse(null));
        assertEquals(WordFilter.EMPTY, WordFilter.parse("[]"));
    }
}
