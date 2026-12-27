package wiki.creeper.harbor.quest;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.npc.api.CutsceneResult;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.logic.Progress;
import wiki.creeper.harbor.quest.logic.QuestMachine;
import wiki.creeper.harbor.quest.logic.RefIds;

class MainQuestRewardsTest {
    @Test
    void everyStackHasItsOwnStableMailboxReferenceEvenWithLongNames() {
        for (String ref :
                List.of(
                        RefIds.reward(QuestId.parse("quest/main/ch4_fire_ship_rumor"), 1, "once"),
                        "q:" + "x".repeat(62))) {
            var seen = new HashSet<String>();
            for (int line : List.of(0, 1, 10)) {
                for (int offset : List.of(0, 1, 4, 20, 64, 128, 6399)) {
                    String key = RefIds.mail(ref, line, offset);
                    assertTrue(key.length() <= LedgerEntry.MAX_REF_LENGTH);
                    assertTrue(seen.add(key));
                    assertEquals(key, RefIds.mail(ref, line, offset));
                    assertNotEquals(ref, key);
                }
            }
        }
    }

    @Test
    void repeatedDisconnectReleasesOnlyTheReservationAndPreservesMailedAmounts() {
        var original =
                Progress.start(7, "once", new Progress.Snapshot(300, 0, 0, 40, null), 12345)
                        .withCounts(Map.of("wake", 1, "meet_bawi", 1, "report", 1), 3);
        var reservation = original.withPaid(Progress.PAID_GRANT).withMailed(0, 1).withMailed(1, 16);
        var first = Progress.fromJson(reservation.toJson()).releaseGrant();
        assertEquals(1, first.mailed(0));
        assertEquals(16, first.mailed(1));
        assertEquals(0, first.mailed(10));
        assertEquals(original.counts(), first.counts());
        assertEquals(original.snap(), first.snap());
        var second = first.withPaid(Progress.PAID_GRANT).withMailed(1, 20).releaseGrant();
        assertEquals(20, second.mailed(1));
        assertEquals(second, second.withMailed(1, 16));
        assertFalse(second.paid(Progress.PAID_GRANT));
        assertFalse(second.paid(Progress.PAID_DONE));
        assertEquals(second, Progress.fromJson(second.toJson()));
        assertEquals(0, original.mailed(0));
        assertEquals(reservation, reservation.withPaid(Progress.PAID_GRANT));
    }

    @Test
    void allFourStoryScenesKeepPrecedingObjectivesAndOnlyAdvanceOnCompletion() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        var snapshot = loader.load(Path.of("../content")).orThrow();
        assertFalse(CutsceneResult.CANCELLED.completed());
        assertFalse(CutsceneResult.BUSY.completed());
        assertTrue(CutsceneResult.FINISHED.completed());
        assertTrue(CutsceneResult.SKIPPED.completed());
        record Scene(String name, String key, String target, String recipient, QuestState after) {}
        for (var scene :
                List.of(
                        new Scene(
                                "ch0_drift", "wake", "prologue_drift", "hansol", QuestState.ACTIVE),
                        new Scene("ch5_ice_egg", "egg", "ice_egg", "seori", QuestState.READY),
                        new Scene(
                                "ch6_sunken_crown",
                                "record",
                                "last_king",
                                "morae",
                                QuestState.READY),
                        new Scene(
                                "ch7_void_whale",
                                "memory",
                                "void_memory",
                                "iseul",
                                QuestState.READY))) {
            var quest =
                    snapshot.get(QuestDef.TYPE, HarborId.parse("quest/main/" + scene.name()))
                            .orElseThrow();
            assertEquals(NpcId.parse("npc/" + scene.recipient()), quest.turnInNpc().orElseThrow());
            Progress p = Progress.start(quest.hash(), "once", Progress.Snapshot.NONE, 123);
            for (var o : quest.objectives()) {
                if (o.key().equals(scene.key())) break;
                p = QuestMachine.add(quest, p, o.key(), o.count()).progress();
            }
            var restored = Progress.fromJson(p.toJson());
            assertEquals(p, restored);
            assertEquals(0, restored.count(scene.key()));
            assertTrue(restored.paid().isEmpty());
            var current = QuestMachine.current(quest, restored).getFirst();
            assertEquals("cutscene", current.type());
            assertEquals(HarborId.parse("cutscene/" + scene.target()), current.target().id());
            var finished = QuestMachine.add(quest, restored, scene.key(), 1).progress();
            restored.counts().forEach((key, value) -> assertEquals(value, finished.count(key)));
            assertEquals(
                    scene.after(),
                    QuestMachine.afterProgress(
                            QuestState.ACTIVE, QuestMachine.ready(quest, finished)));
            assertFalse(QuestMachine.add(quest, finished, scene.key(), 1).changed());
        }
    }
}
