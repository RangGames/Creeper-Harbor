package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class TalkLabelTest {
    @Test
    void followsTheCurrentSpeakerAndOmitsRepeatedQuestTitles() {
        String title = "한쪽 귀가 먹먹해";
        assertEquals("다온과 대화 · 수첩 보관법 묻기", TalkLabel.format("다온", "다온에게 수첩 보관법 묻기", title));
        assertEquals(
                "석주와 대화 · 이야기 마무리하기", TalkLabel.format("석주", "석주와 이야기 마무리하기 · " + title, title));
    }

    @Test
    void keepsLocationControlsAndOtherPeople() {
        assertEquals(
                "태석과 대화 · 항구 · 웅크리고 우클릭해 신호표 해석하기",
                TalkLabel.format("태석", "항구 · 태석에게 웅크리고 우클릭해 신호표 해석하기", "신호"));
        assertEquals(
                "나루와 대화 · 우클릭해 가구 상점을 열고 루아에게 가세요.",
                TalkLabel.format("나루", "나루를 우클릭해 가구 상점을 열고 루아에게 가세요.", "광장"));
        assertEquals(
                "늪지 은둔자와 대화 · 노인의 말을 다시 듣는다", TalkLabel.format("늪지 은둔자", "노인의 말을 다시 듣는다", "노인"));
    }

    @Test
    void handlesSimpleGreetingsAndMissingText() {
        assertEquals("레오와 대화", TalkLabel.format("레오", "NPC 레오와 대화하세요.", "인사"));
        assertEquals("한결과 대화", TalkLabel.format("한결", "", "인사"));
    }

    @Test
    void noDanglingSeparatorsAfterAPlaceAndGreeting() {
        assertEquals("태석과 대화 · 조선소", TalkLabel.format("태석", "조선소 태석과 대화하기", "수리"));
    }
}
