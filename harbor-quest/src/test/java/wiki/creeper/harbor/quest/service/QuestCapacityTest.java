package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.*;

import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.*;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;

class QuestCapacityTest {
    private final Map<QuestId, QuestDef> definitions = new HashMap<>();
    private final Map<QuestId, QuestEntry> rows = new HashMap<>();
    private static final QuestEngine.Avail OFFER = new QuestEngine.Avail(QuestState.AVAILABLE, 0);

    private void add(QuestType type, QuestState state) {
        var id = QuestId.parse("quest/" + type.key() + "/sample_" + rows.size());
        definitions.put(
                id,
                new QuestDef(
                        id,
                        "Test",
                        List.of(),
                        type,
                        0,
                        Requires.NONE,
                        null,
                        null,
                        List.of(),
                        ObjectiveMode.ALL,
                        Rewards.NONE,
                        type.defaultRepeat(),
                        null,
                        CutsceneAt.COMPLETE,
                        false,
                        true,
                        null,
                        null,
                        null,
                        false,
                        1));
        row(id, state);
    }

    private void row(QuestId id, QuestState state) {
        rows.put(
                id,
                new QuestEntry(
                        id, 1, state, Progress.start(1, "current", Progress.Snapshot.NONE, 100)));
    }

    private QuestCapacity capacity(boolean lobby) {
        return new QuestCapacity(
                new QuestData(rows, Map.of(), null),
                id -> Optional.ofNullable(definitions.get(id)),
                lobby,
                false);
    }

    @Test
    void separateLimitsAndExistingRows() {
        for (var type : QuestType.values()) {
            for (var state : QuestState.values()) if (!state.open()) add(type, state);
            add(type, QuestState.ACTIVE);
            add(type, QuestState.READY);
            assertFalse(
                    QuestCapacity.apply(OFFER, capacity(false).count(type, d -> "current"), 3)
                            .atLimit());
            add(type, QuestState.COMPLETING);
            assertTrue(
                    QuestCapacity.apply(OFFER, capacity(false).count(type, d -> "current"), 3)
                            .atLimit());
            add(type, QuestState.ACTIVE);
            int count = capacity(false).count(type, d -> "current");
            assertEquals(4, count);
            for (var state : QuestState.values()) {
                var original = new QuestEngine.Avail(state, 0);
                var actual = QuestCapacity.apply(original, count, 3);
                if (state == QuestState.AVAILABLE) assertEquals(QuestState.LOCKED, actual.state());
                else assertSame(original, actual);
            }
        }
    }

    @Test
    void finishingOrAbandoningReleasesCapacityAndNewCyclesDoNotNeedRelog() {
        for (int i = 0; i < 3; i++) add(QuestType.WEEKLY, QuestState.ACTIVE);
        var capacity = capacity(false);
        assertEquals(3, capacity.count(QuestType.WEEKLY, d -> "current"));
        assertEquals(0, capacity.count(QuestType.WEEKLY, d -> "next"));
        var keys = List.copyOf(rows.keySet());
        row(keys.get(0), QuestState.COMPLETED);
        rows.remove(keys.get(1));
        assertEquals(1, capacity(false).count(QuestType.WEEKLY, d -> "current"));
    }

    @Test
    void countsOtherServerButNotRemovedDefinitions() {
        row(QuestId.parse("quest/region/plaza_naru"), QuestState.ACTIVE);
        row(QuestId.parse("quest/region/lesson_1_01_scales"), QuestState.READY);
        row(QuestId.parse("quest/region/deleted"), QuestState.ACTIVE);
        add(QuestType.REGION, QuestState.ACTIVE);
        row(QuestId.parse("quest/region/reo_quick_menu"), QuestState.ACTIVE);
        assertEquals(2, capacity(true).count(QuestType.REGION, d -> "current"));
        assertEquals(3, capacity(false).count(QuestType.REGION, d -> "current"));
        var dock =
                new QuestCapacity(
                        new QuestData(rows, Map.of(), null),
                        id -> Optional.ofNullable(definitions.get(id)),
                        false,
                        true);
        assertEquals(4, dock.count(QuestType.REGION, d -> "current"));
    }
}
