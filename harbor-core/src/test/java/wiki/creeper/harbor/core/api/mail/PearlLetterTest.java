package wiki.creeper.harbor.core.api.mail;

import static org.junit.jupiter.api.Assertions.*;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

class PearlLetterTest {
    private static String plain(Component c) {
        StringBuilder b = new StringBuilder(c instanceof TextComponent t ? t.content() : "");
        for (var child : c.children()) b.append(plain(child));
        return b.toString();
    }

    @Test
    void existingReceipts() {
        assertEquals("a b c", LetterText.preview("a\r\nb\rc"));
        assertEquals("a\nb\nc", LetterText.pages("a\r\nb\rc").getFirst());
        for (String source :
                new String[] {"pearl_hold", "pearl_receipt", "pearl_refund", "pearl_release"}) {
            String body = "감사합니다!\r\n결제 금액 1,000,000원\r\n잠긴 진주 100,000개는\r\n주문 번호 od_Pqmbr0r6";
            var pages = PearlLetter.render(source, "크리퍼 랜드 · 환불 신청 접수", body, "26.12.30 12:55");
            assertEquals(1, pages.size());
            String page = plain(pages.getFirst());
            assertFalse(page.contains("\r"));
            assertTrue(page.contains("1,000,000원"));
            assertTrue(page.contains("100,000개"));
            assertTrue(page.contains("od_Pqmbr0r6"));
            assertTrue(PearlLetter.render("friend", "크리퍼 랜드 · 환불 신청 접수", body, "").isEmpty());
        }
    }

    @Test
    void fullReason() {
        var pages =
                PearlLetter.render(
                        "pearl_release",
                        "크리퍼 랜드 · 환불 신청 거절",
                        "거절 사유: "
                                + "가".repeat(199)
                                + "끝\r\n결제 금액 1,000원\r\n잠금이 해제되어 진주 100개를\r\n주문 번호 od_12345678",
                        "date");
        assertEquals(4, pages.size());
        assertTrue(plain(pages.getLast()).endsWith("끝"));
    }
}
