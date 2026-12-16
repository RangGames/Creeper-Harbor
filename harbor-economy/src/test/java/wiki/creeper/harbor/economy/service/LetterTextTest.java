package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class LetterTextTest {
    @Test
    void wrapsKoreanAndSupplementaryCharacters() {
        String body = "가나다라마바🍉".repeat(70);
        var pages = LetterText.pages(body);
        assertTrue(pages.size() > 1);
        assertEquals(body, String.join("", pages).replace("\n", ""));
        for (String page : pages) {
            assertTrue(page.lines().count() <= 7);
            page.lines().forEach(line -> assertTrue(line.codePointCount(0, line.length()) <= 10));
        }
        assertEquals(21, LetterText.preview(body).codePoints().count());
    }

    @Test
    void limitsAndLineBreaks() {
        assertEquals("안녕\n\n항구", LetterText.normalize(" 안녕<br><br>항구 "));
        assertFalse(LetterText.valid(LetterText.normalize("<br> ")));
        assertFalse(LetterText.valid("a\n".repeat(41)));
        assertTrue(LetterText.valid("가".repeat(500)));
        assertFalse(LetterText.valid("가".repeat(501)));
    }
}
