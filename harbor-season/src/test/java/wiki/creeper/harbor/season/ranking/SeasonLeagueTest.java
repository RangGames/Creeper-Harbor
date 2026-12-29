package wiki.creeper.harbor.season.ranking;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.season.api.League;

class SeasonLeagueTest {
    @Test
    void boundaries() {
        assertEquals(
                List.of(100, 75, 75, 50, 50, 25, 25),
                List.of(1, 2, 3, 4, 10, 11, 31).stream().map(SeasonLeague::points).toList());
        assertEquals(League.BRONZE, League.at(149));
        assertEquals(League.SILVER, League.at(150));
        assertEquals(League.SILVER, League.at(349));
        assertEquals(League.GOLD, League.at(350));
        assertEquals(League.SILVER, League.parse("실버").orElseThrow());
        assertTrue(League.parse("tier2").isEmpty());
    }

    @Test
    void bestPerWeekAndEarlierTie() {
        UUID a = UUID.randomUUID(), b = UUID.randomUUID();
        Instant t = Instant.EPOCH;
        var table =
                SeasonLeague.score(
                        List.of(
                                new SeasonLeague.Result(a, "A", 1, 11, t),
                                new SeasonLeague.Result(a, "A", 1, 1, t.plusSeconds(1)),
                                new SeasonLeague.Result(a, "A", 2, 4, t.plusSeconds(10)),
                                new SeasonLeague.Result(b, "B", 1, 2, t),
                                new SeasonLeague.Result(b, "B", 2, 2, t.plusSeconds(9))));
        assertEquals(new SeasonLeague.Standing(2, 150, 2, 2, 50), table.players().get(a));
        assertEquals(1, table.players().get(b).rank());
        assertEquals(b, table.rows().getFirst().uuid());
    }
}
