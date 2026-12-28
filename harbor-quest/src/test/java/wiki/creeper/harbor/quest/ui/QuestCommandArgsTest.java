package wiki.creeper.harbor.quest.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.LinkedHashMap;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.QuestId;

class QuestCommandArgsTest {
    @Test
    void duplicateNamesCannotSelectAnArbitraryQuest() {
        var first = QuestId.parse("quest/main/a");
        var second = QuestId.parse("quest/region/b");
        var third = QuestId.parse("quest/region/c");
        var names = new LinkedHashMap<QuestId, String>();
        names.put(first, "빈자리 하나");
        assertEquals(first, QuestCommandArgs.labels(names).get("빈자리 하나"));
        names.put(second, "빈자리 하나");
        names.put(third, "빈자리 하나 (1)");
        var choices = QuestCommandArgs.labels(names);
        assertFalse(choices.containsKey("빈자리 하나"));
        assertEquals(first, choices.get("빈자리 하나 (2)"));
        assertEquals(second, choices.get("빈자리 하나 (3)"));
        assertEquals(third, choices.get("빈자리 하나 (1)"));
    }
}
