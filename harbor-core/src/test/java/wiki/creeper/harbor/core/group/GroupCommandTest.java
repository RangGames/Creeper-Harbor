package wiki.creeper.harbor.core.group;

import static org.junit.jupiter.api.Assertions.assertEquals;

import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.util.*;
import org.junit.jupiter.api.Test;

class GroupCommandTest {
    @Test
    void multiWordGoalReplacesOnlyTheGoal() {
        var text = "동행 모집 해상 ";
        var result = GroupCommand.complete(new SuggestionsBuilder(text, 3), List.of("낚시", "해상 보스"));
        assertEquals(1, result.getList().size());
        assertEquals("동행 모집 해상 보스", result.getList().getFirst().apply(text));
    }

    @Test
    void memberCompletionKeepsRoleAndIgnoresCaseAndDuplicates() {
        var text = "party role captain sa";
        var result =
                GroupCommand.complete(
                        new SuggestionsBuilder(text, 6), List.of("Sailor", "Sailor", "Crew"));
        assertEquals(1, result.getList().size());
        assertEquals("party role captain Sailor", result.getList().getFirst().apply(text));
    }
}
