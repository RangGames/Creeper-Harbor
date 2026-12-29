package wiki.creeper.harbor.npc.cutscene;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.npc.api.CutsceneResult;

class ReplayTest {
    @Test
    void replayNeverMovesToStoryEndOrAdvancesQuest() {
        for (var result : CutsceneResult.values()) {
            assertFalse(PlaybackMode.REPLAY.advances(result));
            assertFalse(PlaybackMode.REPLAY.storyResult(result).completed());
            assertEquals(result.completed(), PlaybackMode.STORY.advances(result));
            assertSame(result, PlaybackMode.STORY.storyResult(result));
        }
    }

    @Test
    void manualNumbersCannotRevealUnseenScenes() {
        var seen = HarborId.parse("cutscene/ice_egg");
        assertTrue(ReplayCommand.visible(1, seen::equals).isEmpty());
        assertEquals(seen, ReplayCommand.visible(4, seen::equals).orElseThrow());
        assertTrue(ReplayCommand.visible(4, id -> false).isEmpty());
        assertTrue(ReplayCommand.visible(0, id -> true).isEmpty());
        assertTrue(ReplayCommand.visible(Integer.MAX_VALUE, id -> true).isEmpty());
    }

    @Test
    void linksAreStableAndUnique() {
        var ids = new HashSet<HarborId>();
        for (int i = 1; i <= ReplayCommand.SCENES.size(); i++) {
            assertTrue(ids.add(ReplayCommand.visible(i, id -> true).orElseThrow()));
        }
        assertEquals("prologue_drift", ReplayCommand.visible(1, id -> true).orElseThrow().name());
        assertEquals(
                "climax_lighthouse", ReplayCommand.visible(7, id -> true).orElseThrow().name());
    }
}
