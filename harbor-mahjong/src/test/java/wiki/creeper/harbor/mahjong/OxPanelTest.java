package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.UUID;
import java.util.stream.IntStream;
import net.kyori.adventure.text.ComponentIteratorType;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.InventoryText;

class OxPanelTest {
    @Test
    void everyQuestionKeepsItsBookAndNumber() {
        var sample =
                new OxGame.Question(
                        1173,
                        "역사 · 한국사",
                        "일제의 산미증식계획은 조선인의 식량 사정 개선이 주목적이었다.",
                        false,
                        "쌀의 일본 반출을 늘리려는 정책이었습니다.");
        var game = new OxGame(OxPanel.validate(List.of(sample, sample)));
        for (int i = 0; i < 60; i++) game.tick();
        for (int i = 1; i <= 2; i++) {
            String card =
                    PlainTextComponentSerializer.plainText()
                            .serialize(OxPanel.render(game, null, i == 1, i == 1));
            assertTrue(card.contains(String.valueOf((char) 58134)));
            assertTrue(card.contains(i + "번 문제"));
            assertTrue(card.contains(String.valueOf((char) 58013)));
            assertEquals(i != 1, card.contains(String.valueOf((char) (58013 + 116))));
            assertTrue(card.contains("주목적이었다."));
            assertTrue(game.choose(false));
            assertTrue(game.advance());
        }
        assertThrows(
                IllegalArgumentException.class,
                () ->
                        OxPanel.validate(
                                List.of(
                                        new OxGame.Question(
                                                1, "긴 문제", "가".repeat(45), true, "설명"))));
    }

    @Test
    void everyUsernameFitsEvenInTheWidestCase() {
        for (char c :
                "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz_0123456789가".toCharArray()) {
            String name = String.valueOf(c).repeat(16);
            assertTrue(InventoryText.Face.NARROW.width(name) <= 52, name);
            var face = InventoryText.nameFace(name, 52);
            assertEquals(name, InventoryText.fit(face, name, 52));
        }
        assertEquals(InventoryText.Face.COMPACT, InventoryText.nameFace("ABC_Sea", 52));
        assertTrue(InventoryText.Face.COMPACT.width("10위   ·   2800개") <= 52);
    }

    @Test
    void explanationKeepsTheShortHeaderAndEmptyPlacesHaveNoInventedScores() {
        var game = new OxGame(List.of(new OxGame.Question(1, "진짜 같은 가짜 · 특별 문제", "가", true, "해설")));
        for (int i = 0; i < 60; i++) game.tick();
        game.choose(true);
        for (int i = 0; i < 140; i++) game.tick();
        assertEquals(OxGame.Phase.EXPLANATION, game.phase());
        var serializer = PlainTextComponentSerializer.plainText();
        assertTrue(
                serializer
                        .serialize(OxPanel.render(game, null, false, true))
                        .contains("특수 · 진위 판별"));
        var ranks = List.of(new OxRecords.Rank(UUID.randomUUID(), "ABC_Sea", 1));
        var panel = OxPanel.leaders(new OxRecords.Board(new OxRecords.Stats(1, 12), ranks), false);
        String text = serializer.serialize(panel);
        assertEquals(9, text.split("기록 없음", -1).length - 1);
        assertTrue(text.contains("10위"));
        assertFalse(text.contains("0개"));
    }

    @Test
    void headsAndScoresStayInTwoColumns() {
        assertArrayEquals(
                new int[] {0, 9, 18, 27, 36, 5, 14, 23, 32, 41},
                IntStream.range(0, 10).map(OxPanel::rankSlot).toArray());
        var stats = new OxRecords.Stats(31, 111);
        var serializer = PlainTextComponentSerializer.plainText();
        assertTrue(
                serializer
                        .serialize(OxPanel.leaders(new OxRecords.Board(stats, List.of()), false))
                        .contains("아직 순위"));
        String[] names = {
            "ABC_Sea",
            "항구별빛",
            "HarborCaptain_01",
            "BlueWhale",
            "고래와바다",
            "Ocean_Adventure",
            "새벽낚시꾼",
            "Sailor_10",
            "W".repeat(16),
            "CreeperLand_2026"
        };
        var ranks =
                IntStream.range(0, 10)
                        .mapToObj(
                                i ->
                                        new OxRecords.Rank(
                                                new UUID(0, i), names[i], i == 0 ? 2800 : 100 - i))
                        .toList();
        String text =
                serializer.serialize(OxPanel.leaders(new OxRecords.Board(stats, ranks), true));
        assertTrue(text.contains("10위"));
        assertTrue(text.contains("91개"));
        assertTrue(text.contains("111P"));
        assertFalse(text.contains("…"));
        for (var rank : ranks) {
            assertTrue(text.contains(rank.name()));
            assertTrue(text.contains(rank.score() + "개"));
        }
        var board = OxPanel.leaders(new OxRecords.Board(stats, ranks), true);
        int found = 0;
        for (var child : board.iterable(ComponentIteratorType.DEPTH_FIRST)) {
            if (!(child instanceof TextComponent t) || t.font() == null) continue;
            int index = List.of(names).indexOf(t.content());
            if (index < 0) continue;
            found++;
            int y = 28 + (index % 5) * 18;
            assertTrue(t.font().value().endsWith("_" + y));
            assertTrue(InventoryText.nameFace(t.content(), 52).width(t.content()) <= 52);
        }
        assertEquals(10, found);
        assertTrue(text.contains("돌아가기"));
    }
}
