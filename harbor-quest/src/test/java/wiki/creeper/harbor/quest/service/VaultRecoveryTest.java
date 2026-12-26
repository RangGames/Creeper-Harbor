package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Progress;

class VaultRecoveryTest {
    @Test
    void replayOnlyCommittedDigsAfterAcceptanceWhilePracticeIsStillOpen() {
        var id = QuestId.parse("quest/region/lesson_5_08_vault");
        var first = Progress.start(1, "once", Progress.Snapshot.NONE, 5000);
        var entry = new QuestEntry(id, 2, QuestState.ACTIVE, first);
        assertFalse(VaultRecovery.qualifies(null, 2, 6000));
        assertFalse(VaultRecovery.qualifies(entry, 3, 6000));
        assertFalse(VaultRecovery.qualifies(entry, 2, 0));
        assertFalse(VaultRecovery.qualifies(entry, 2, 4000));
        assertTrue(VaultRecovery.qualifies(entry, 2, 6000));
        assertFalse(VaultRecovery.qualifies(entry.withState(QuestState.READY), 2, 6000));
        var restored = first.withCounts(Map.of("work1", 1), 1);
        assertFalse(VaultRecovery.qualifies(entry.withProgress(restored), 2, 6000));
    }
}
