package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class QuestLinesTest {
    @Test
    void joinsLoreWrapsButNeverSpeaksTheHeading() {
        var desc = List.of("잔잔한 만 · 신발 한 짝 1/10", "네가 떠밀려 온 날 신발 하나 잃어버렸지? 초롱이가", "갯벌에서 뭘 건졌대.");
        String spoken = "네가 떠밀려 온 날 신발 하나 잃어버렸지? 초롱이가 갯벌에서 뭘 건졌대.";
        assertEquals(List.of(spoken), QuestLines.taleSpeech(desc, ""));
        assertEquals(List.of("어제는 고마웠어.", spoken), QuestLines.taleSpeech(desc, "어제는 고마웠어."));
    }

    @Test
    void narratorIsSeparateFromSpokenTextAndLetterQuotes() {
        assertEquals(
                "(한솔이 손을 내민다.) “자, 이걸 받게.” (편지가 젖어 있다.)",
                QuestLines.printed("한솔이 손을 내민다. \"자, 이걸 받게.\" 편지가 젖어 있다."));
        assertEquals("“둘.” (다시 귀를 댄다.) “이번엔 셋.”", QuestLines.printed("“둘.” 다시 귀를 댄다. “이번엔 셋.”"));
        assertEquals("(부두에서 낚아 보자.)", QuestLines.printed("부두에서 낚아 보자."));
    }

    @Test
    void standaloneDiscoveryHasNoSpeaker() {
        var line = QuestLines.aside(Component.text("작은 손자국이 보인다.", NamedTextColor.AQUA));
        assertEquals("(작은 손자국이 보인다.)", PlainTextComponentSerializer.plainText().serialize(line));
    }

    @Test
    void pagesPreserveTextAndPreferPauses() {
        String a = "배마다 네 상자씩, 배는 셋.";
        String b = "그런데 내린 건 열한 상자라… 덕수가 갖고 있는 인수증엔 몇 개라고 적혔는지 좀 봐 줘.";
        var pages = QuestLines.pages(a + " " + b);
        assertFalse(pages.isEmpty());
        assertTrue(pages.getFirst().endsWith("…"));
        assertTrue(pages.stream().allMatch(p -> p.length() <= 46));
        assertEquals(a + " " + b, String.join(" ", pages));
        assertEquals(a + " " + b, String.join(" ", QuestLines.wrap(a + " " + b)));
    }

    @Test
    void aPoliteEndingDoesNotTakeAnEntirePage() {
        String line = "왕관 안쪽의 문장을 베꼈어요. 석주 씨한테 어디서부터 읽어야 하는지 여쭤봐 주실래요?";
        var pages = QuestLines.pages(line);
        assertEquals(2, pages.size());
        assertEquals(line, String.join(" ", pages));
        assertTrue(pages.getLast().length() >= 12);
    }

    @Test
    void hardBreakDoesNotEatTheNextLetterOrHalfAnEmoji() {
        String text = "말".repeat(45) + "🌊".repeat(155) + "끝";
        var pages = QuestLines.pages(text);
        assertEquals(text, String.join("", pages));
        assertTrue(pages.stream().allMatch(p -> p.codePointCount(0, p.length()) <= 46));
        assertEquals(List.of("처음", "마지막"), QuestLines.pages("처음\n마지막"));
    }
}
