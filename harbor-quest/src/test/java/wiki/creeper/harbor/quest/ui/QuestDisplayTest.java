package wiki.creeper.harbor.quest.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.MenuLore;
import wiki.creeper.harbor.core.message.MessageManager;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.service.QuestGuidance;

class QuestDisplayTest {
    private static ContentSnapshot data;
    private static MessageService messages;

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        data = loader.load(Path.of("../content")).orThrow();
        messages =
                new MessageManager(
                        () -> data.single(Messages.TYPE),
                        TagResolver::empty,
                        LoggerFactory.getLogger(QuestDisplayTest.class));
    }

    private static QuestDef quest(String id) {
        return data.get(QuestDef.TYPE, HarborId.parse("quest/" + id)).orElseThrow();
    }

    private static String text(List<Component> lines) {
        return lines.stream()
                .map(PlainTextComponentSerializer.plainText()::serialize)
                .collect(Collectors.joining("\n"));
    }

    private static QuestDisplay show(QuestDef def, QuestState state, Map<String, Integer> counts) {
        var snap = new Progress.Snapshot(10500, 2, 0, 300, null);
        var progress =
                state.open()
                        ? Optional.of(Progress.start(1, "", snap, 1).withCounts(counts, 0))
                        : Optional.<Progress>empty();
        var list = QuestChecklist.of(def, state, progress, counts);
        return new QuestDisplay(
                messages,
                data,
                def,
                list,
                o -> o.text() != null ? o.text() : "물고기 잡기",
                n -> Component.text("석주"),
                QuestRewards.list(
                        messages,
                        data,
                        def,
                        progress,
                        snap,
                        def.rewards().items(),
                        n -> Component.text("석주")),
                1,
                true,
                state.open());
    }

    @Test
    void pageTurnsStayInTheirColumnAndNeverPointToAnAcceptButton() {
        var previous = new QuestReader.Action(Component.text("이전"), () -> {});
        var next = new QuestReader.Action(Component.text("다음"), () -> {});
        var accept = new QuestReader.Action(Component.text("수락"), () -> {});
        var leave = new QuestReader.Action(Component.text("닫기"), () -> {});
        var actions = List.of(accept, leave);
        assertEquals(actions, QuestReader.buttons(actions, 0, 1, previous, next));
        assertEquals(
                List.of(leave, next, accept), QuestReader.buttons(actions, 0, 3, previous, next));
        assertEquals(
                List.of(previous, next, accept, leave),
                QuestReader.buttons(actions, 1, 3, previous, next));
        assertEquals(
                List.of(previous, leave, accept),
                QuestReader.buttons(actions, 2, 3, previous, next));
    }

    @Test
    void missingStockIsNotAReportEvenWhenStoredReady() {
        var def = quest("daily/deliver_rockfish");
        var card = show(def, QuestState.READY, Map.of("rockfish", 1));
        assertEquals(QuestState.ACTIVE, card.state());
        assertFalse(card.list().canReportHere(def));
        assertEquals(3, card.list().focus().orElseThrow().remaining());
        var tooltip = text(card.lore());
        assertTrue(tooltip.contains("3마리 부족"), tooltip);
        assertFalse(tooltip.contains("보고 가능"));
        String details = text(card.conditions());
        assertTrue(details.contains("잠금을 풀어"));
        assertTrue(tooltip.contains("다 모으면"));
        assertFalse(tooltip.contains("보고하세요"));
        assertTrue(
                text(show(def, QuestState.AVAILABLE, Map.of("rockfish", 4)).conditions())
                        .contains("준비 완료"));
        var full = show(def, QuestState.READY, Map.of("rockfish", 8));
        assertEquals(QuestState.READY, full.state());
        assertTrue(text(full.lore()).contains("석주"));
        assertFalse(full.list().canReportHere(def));
        assertEquals(4, full.list().steps().getFirst().value());
    }

    @Test
    void parallelStepsExplainQuantityFishingAndFee() {
        var def = quest("job/second_advance");
        var card = show(def, QuestState.ACTIVE, Map.of("uncommon", 7));
        assertEquals(3, card.list().steps().stream().filter(QuestChecklist.Step::current).count());
        var detail = text(card.conditions());
        assertTrue(detail.contains("순서에 상관없이"), detail);
        assertTrue(detail.contains("3마리 남음"));
        assertTrue(detail.contains("낚싯대"));
        assertTrue(detail.contains("뇌우"));
        assertTrue(detail.contains("날씨가 고정된"));
        var weekly = text(show(quest("weekly/big_bass"), QuestState.ACTIVE, Map.of()).conditions());
        assertTrue(weekly.contains("뇌우"));
        assertFalse(weekly.contains("날씨가 고정된"));
        assertTrue(detail.contains("15,000G"));
        assertTrue(detail.contains("10,500G"));
        assertFalse(detail.contains("평판"));
        assertFalse(detail.contains("<"), detail);
        assertFalse(detail.contains("…"), detail);
        assertTrue(card.lore().size() <= 14);
        assertTrue(QuestReader.paginate(card.conditions()).size() > 1);
    }

    @Test
    void futureStepsDoNotCountUntilReachedAndCompletedDoesNotUseLiveStock() {
        var def = quest("main/ch0_drift");
        var steps = def.objectives();
        assertTrue(steps.size() > 1);
        var last = steps.getLast();
        var card = show(def, QuestState.ACTIVE, Map.of());
        var list =
                QuestChecklist.of(
                        def,
                        QuestState.ACTIVE,
                        Optional.of(Progress.start(1, "", Progress.Snapshot.NONE, 1)),
                        Map.of(last.key(), last.count()));
        assertEquals(0, list.done());
        assertEquals(steps.getFirst(), list.focus().orElseThrow().objective());
        assertTrue(text(card.conditions()).contains("차례로"));
        var archive = show(quest("daily/deliver_rockfish"), QuestState.COMPLETED, Map.of());
        assertEquals(1, archive.list().done());
        assertTrue(archive.list().focus().isEmpty());
        assertFalse(text(archive.conditions()).contains("부족"));
    }

    @Test
    void firstLookAndInstantRewardAreDifferentFromTurnIn() {
        var def = quest("daily/catch_mackerel");
        var display = show(def, QuestState.AVAILABLE, Map.of());
        assertTrue(QuestChecklist.automatic(def));
        assertTrue(text(display.conditions()).contains("바로 완료"));
        assertFalse(text(display.lore()).contains("추적 중"));
        assertFalse(text(display.lore()).contains("보유"));
        assertFalse(QuestChecklist.automatic(quest("daily/deliver_rockfish")));
        assertTrue(
                QuestGuidance.tips(messages, data, def, def.objectives().getFirst()).size() >= 2);
    }

    @Test
    void dialogHeadingUsesQuestTypeAndPreservesTitle() {
        for (var def : List.of(quest("main/ch0_drift"), quest("daily/catch_mackerel"))) {
            var title = Component.text(def.name());
            var heading = QuestDialogs.heading(def, title);
            assertEquals((def.main() ? "\ue354 " : "\ue355 ") + def.name(), text(List.of(heading)));
            assertEquals(
                    net.kyori.adventure.key.Key.key("harbor:status"),
                    heading.children().getFirst().font());
            assertEquals(title, heading.children().getLast());
        }
    }

    @Test
    void objectiveGapsStayInsideThePage() {
        var line = MenuLore.tidy(List.of(Component.text("목표"))).getFirst();
        var gap = Component.empty();
        var longStep = Component.text("설명\n".repeat(QuestReader.ROWS - 2) + "끝");
        assertEquals(
                List.of(List.of(line, gap, line)),
                QuestReader.paginate(List.of(line, gap, line, gap)));
        var pages = QuestReader.paginate(List.of(line, gap, longStep, gap));
        assertEquals(2, pages.size());
        assertEquals(List.of(line), pages.getFirst());
        assertEquals(QuestReader.ROWS - 1, pages.getLast().size());
        var card = show(quest("job/second_advance"), QuestState.ACTIVE, Map.of());
        assertEquals(3, card.conditions().stream().filter(gap::equals).count());
        var first = MenuLore.tidy(List.of(card.conditions().get(1)));
        assertTrue(first.size() > 1);
        assertTrue(text(first).startsWith("▶"), () -> text(first));
        for (var row : first) checkHighlight(row, NamedTextColor.GRAY);
    }

    private static void checkHighlight(Component part, TextColor parent) {
        if (part.font() != null) return;
        var color = part.color() == null ? parent : part.color();
        if (part instanceof TextComponent t && !t.content().isBlank()) {
            assertEquals(
                    t.content().strip().equals("▶") ? 0x7DE5D4 : 0xFFFFFF,
                    color.value(),
                    t.content());
        }
        for (var child : part.children()) checkHighlight(child, color);
    }

    @Test
    void longDiaryEvenWithNoSpacesPreservesEveryGlyphAndMouseButton() {
        var story =
                ClickHints.decorate(
                        Component.text(
                                "부두에서 우클릭한 뒤\n" + "가🌊마".repeat(160) + " 마지막 문장까지.",
                                NamedTextColor.AQUA));
        var pages = QuestReader.paginate(List.of(story, Component.text("두 번째 문단")));
        assertTrue(pages.size() >= 3);
        assertTrue(pages.stream().allMatch(p -> !p.isEmpty() && p.size() <= QuestReader.ROWS));
        var joined = text(pages.stream().flatMap(List::stream).toList()).replaceAll("\\s+", "");
        assertEquals(text(List.of(story)).replaceAll("\\s+", "") + "두번째문단", joined);
        assertTrue(joined.contains("\ueba1"));
        assertTrue(
                pages.stream()
                        .flatMap(List::stream)
                        .allMatch(l -> MenuLore.tidy(List.of(l)).size() == 1));
    }
}
