package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.npc.api.QuestMarker;
import wiki.creeper.harbor.quest.content.QuestContent;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.logic.Progress;

class TalkMarkerTest {
    @Test
    void speakerFollowsEachPlayersStepAndClearsForCrafting() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        QuestContent.register(loader);
        var quest =
                loader.load(Path.of("../content"))
                        .orThrow()
                        .get(QuestDef.TYPE, HarborId.parse("quest/main/ch4_missing_cargo"))
                        .orElseThrow();
        var first = Progress.start(0, "once", Progress.Snapshot.NONE, 0);
        var second = first.withCounts(Map.of("receipt", 1), 1);
        var craft = second.withCounts(Map.of("receipt", 1, "answer", 1), 2);
        var market = NpcId.parse("npc/fish_market");
        var guild = NpcId.parse("npc/bawi");
        assertTrue(NpcLink.currentSpeaker(quest, first, market));
        assertFalse(NpcLink.currentSpeaker(quest, first, guild));
        assertFalse(NpcLink.currentSpeaker(quest, second, market));
        assertTrue(NpcLink.currentSpeaker(quest, second, guild));
        assertFalse(NpcLink.currentSpeaker(quest, craft, guild));
        assertFalse(NpcLink.currentSpeaker(quest, craft, market));
    }

    @Test
    void currentDialogueWinsInEitherRegistrationOrder() {
        for (var other : QuestMarker.values()) {
            assertEquals(QuestMarker.TALK, QuestMarker.max(other, QuestMarker.TALK));
            assertEquals(QuestMarker.TALK, QuestMarker.max(QuestMarker.TALK, other));
        }
    }
}
