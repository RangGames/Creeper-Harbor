package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.mahjong.VolleyRecords.Match;
import wiki.creeper.harbor.mahjong.VolleyRecords.PlayerInfo;
import wiki.creeper.harbor.mahjong.VolleyRecords.Score;

class VolleyRecordsTest {
    private static final List<PlayerInfo> PLAYERS =
            List.of(player("Blue1"), player("Orange1"), player("Blue2"), player("Orange2"));

    private static PlayerInfo player(String name) {
        return new PlayerInfo(UUID.randomUUID(), name, null, null);
    }

    private static void win(VolleyRules rules, int side) {
        for (int i = 0; i < rules.target; i++) rules.score(side, 0);
    }

    @Test
    void keepsCompletedGamesAcrossCourtChangesAndSnapshotAfterShutdown() {
        var players = new ArrayList<>(PLAYERS);
        var rules = new VolleyRules(2, 1, 3, 11);
        for (int i = 0; i < 10; i++) {
            rules.score(0, 0);
            rules.score(1, 0);
        }
        rules.score(0, 0);
        rules.score(0, 0);
        win(rules, 0);
        win(rules, 1);
        var m = Match.finish(100, players, rules, -1);
        players.clear();
        assertEquals(List.of(new Score(12, 10), new Score(11, 0), new Score(0, 11)), m.scores());
        assertEquals(0, m.winner());
        assertEquals(2, m.wins(0));
        assertEquals(1, m.wins(1));
        assertEquals("Blue2", m.member(0, 1).name());
        assertEquals("Orange2", m.member(1, 1).name());
        assertNull(m.interrupted());
    }

    @Test
    void splitTwoGamesIsADrawEvenWithUnequalPoints() {
        var rules = new VolleyRules(1, 0, 2, 21);
        win(rules, 1);
        rules.score(1, 0);
        win(rules, 0);
        var m = Match.finish(10, PLAYERS.subList(0, 2), rules, -1);
        assertEquals(-1, m.winner());
        assertEquals(1, m.wins(0));
        assertEquals(1, m.wins(1));
        assertEquals(1, m.size());
    }

    @Test
    void forfeitingWhenLeadingDoesNotCountThePartialScoreAsAWonGame() {
        for (int slot = 0; slot < 4; slot++) {
            int team = slot % 2;
            var rules = new VolleyRules(2, 0, 3, 11);
            win(rules, team);
            rules.score(team, 0);
            var m = Match.finish(11, PLAYERS, rules, slot);
            assertEquals(1 - team, m.winner());
            assertEquals(1, m.wins(team));
            assertEquals(0, m.wins(1 - team));
            assertEquals(new Score(1 - team, team), m.interrupted());
        }
    }

    @Test
    void incompleteMatchesAndLateForfeitsCannotBeFiledAsWins() {
        var rules = new VolleyRules(2, 0, 1, 11);
        assertThrows(IllegalArgumentException.class, () -> Match.finish(0, PLAYERS, rules, -1));
        assertThrows(
                IllegalArgumentException.class,
                () -> Match.finish(0, PLAYERS.subList(0, 2), rules, 0));
        win(rules, 1);
        assertThrows(IllegalArgumentException.class, () -> Match.finish(0, PLAYERS, rules, 0));
        assertEquals(1, Match.finish(1, PLAYERS, rules, -1).winner());
    }
}
