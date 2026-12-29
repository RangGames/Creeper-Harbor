package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;

class QuestExchangeTest {
    private static final NpcId GIVER = NpcId.parse("npc/bawi");
    private static final NpcId RECIPIENT = NpcId.parse("npc/hansol");
    private static final String KEY = "quest_exchange.quest.main.ch1_harbor_rebuild.";
    private static ContentSnapshot content;

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        content = loader.load(Path.of("../content")).orThrow();
    }

    private static QuestExchange exchange(String id, Map<String, String> lines) {
        var def = content.get(QuestDef.TYPE, HarborId.parse(id)).orElseThrow();
        return new QuestExchange(def, Messages.of(lines));
    }

    private static QuestExchange rebuild(Map<String, String> lines) {
        return exchange("quest/main/ch1_harbor_rebuild", lines);
    }

    @Test
    void usesEstablishedIntroductionBeforeFallbackAndKeepsDescriptionWhenMissing() {
        var lines =
                Map.of(
                        "quest_voice.quest.main.ch1_harbor_rebuild",
                        "도시락이 세 개야.",
                        KEY + "voice",
                        "지붕을 봐.");
        assertEquals(Optional.of("도시락이 세 개야."), rebuild(lines).voice());
        assertEquals(Optional.of("지붕을 봐."), rebuild(Map.of(KEY + "voice", "지붕을 봐.")).voice());
        assertTrue(rebuild(Map.of()).voice().isEmpty());
    }

    @Test
    void onlyTheGiverAnswersAndOnlyTheRecipientCloses() {
        var lines =
                rebuild(
                        Map.of(
                                KEY + "ask", "지붕에서요?",
                                KEY + "answer", "벌써 줄을 내렸어.",
                                KEY + "hint", "전어는 따로 빼 둬.",
                                KEY + "ending", "저기 도시락이 올라가네."));
        var question = lines.question(GIVER).orElseThrow();
        assertEquals(Component.text("지붕에서요?"), question.label());
        assertEquals(List.of(Component.text("벌써 줄을 내렸어.")), question.answer());
        assertEquals(List.of(Component.text("전어는 따로 빼 둬.")), lines.hint(GIVER).orElseThrow());
        assertTrue(lines.question(RECIPIENT).isEmpty());
        assertTrue(lines.hint(RECIPIENT).isEmpty());
        assertEquals(
                new QuestExchange.Closing(RECIPIENT, Component.text("저기 도시락이 올라가네.")),
                lines.ending().orElseThrow());
    }

    @Test
    void incompletePairsNeverOfferAnUnansweredQuestion() {
        assertTrue(rebuild(Map.of(KEY + "ask", "왜요?")).question(GIVER).isEmpty());
        assertTrue(rebuild(Map.of(KEY + "answer", "잠깐만.")).question(GIVER).isEmpty());
        var lines = rebuild(Map.of(KEY + "ask", "왜요?", KEY + "answer", "  ", KEY + "hint", ""));
        assertTrue(lines.question(GIVER).isEmpty());
        assertTrue(lines.hint(GIVER).isEmpty());
        assertTrue(lines.ending().isEmpty());
    }

    @Test
    void usesTheActualTurnInRuleEvenWhenNoExplicitEndNpcIsConfigured() {
        var whale =
                exchange(
                        "quest/main/ch7_void_whale",
                        Map.of("quest_exchange.quest.main.ch7_void_whale.ending", "다녀오셨군요."));
        assertEquals(NpcId.parse("npc/iseul"), whale.ending().orElseThrow().npc());
        var automatic =
                exchange(
                        "quest/daily/catch_mackerel",
                        Map.of("quest_exchange.quest.daily.catch_mackerel.ending", "고마워."));
        assertTrue(automatic.ending().isEmpty());
    }

    @Test
    void readingDoesNotGuessLegacyAnswersOrRevealOtherBranches() {
        var def = content.get(QuestDef.TYPE, HarborId.parse("quest/main/ch0_drift")).orElseThrow();
        var step = def.objective("meet_bawi").orElseThrow();
        var key = QuestScenes.key(def, step);
        var lines =
                Messages.of(
                        Map.of(
                                key + ".line",
                                "질문",
                                key + ".a",
                                "첫 답",
                                key + ".b",
                                "둘째 답",
                                key + ".reply_a",
                                "첫 반응",
                                key + ".reply_b",
                                "둘째 반응"));
        var original =
                wiki.creeper.harbor.quest.logic.Progress.start(
                                1, "", wiki.creeper.harbor.quest.logic.Progress.Snapshot.NONE, 1)
                        .withCounts(Map.of(step.key(), 1), 2);
        assertTrue(TaleStories.recalled(lines, def, original, step).isEmpty());
        var answered = wiki.creeper.harbor.quest.logic.TaleMemory.record(original, step.key(), 2);
        assertEquals(
                List.of("질문", "둘째 답", "둘째 반응"), TaleStories.recalled(lines, def, answered, step));
        assertTrue(TaleStories.recalled(Messages.of(Map.of()), def, answered, step).isEmpty());
    }
}
