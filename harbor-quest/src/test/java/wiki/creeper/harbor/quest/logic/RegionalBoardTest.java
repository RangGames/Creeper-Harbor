package wiki.creeper.harbor.quest.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.QuestId;

class RegionalBoardTest {
    private static BoardRoller.Candidate offer(String name, int rank) {
        return new BoardRoller.Candidate(
                new QuestId(HarborId.parse("quest/daily/" + name)), 50, rank);
    }

    @Test
    void offersFarAndLocalWithoutRepeats() {
        UUID player = new UUID(1, 2);
        var port = offer("market", 0);
        var upper = offer("reef", 2);
        var pool = List.of(port, offer("river", 1), upper, offer("river_b", 1));
        for (int i = 0; i < 20; i++) {
            String seed = "cycle" + i;
            var choices = BoardRoller.pick(player, seed, pool, 3);
            assertEquals(upper.quest(), choices.getFirst());
            assertEquals(port.quest(), choices.get(1));
            assertEquals(3, choices.stream().distinct().count());
            assertEquals(choices, BoardRoller.pick(player, seed, pool.reversed(), 3));
        }
        assertEquals(List.of(upper.quest()), BoardRoller.pick(player, "cycle", pool, 1));
        assertTrue(BoardRoller.pick(player, "cycle", pool, 0).isEmpty());
        assertEquals(1, BoardRoller.pick(player, "cycle", List.of(upper), 5).size());
    }
}
