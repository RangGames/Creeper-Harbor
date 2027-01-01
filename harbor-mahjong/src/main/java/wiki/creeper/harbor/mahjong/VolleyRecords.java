package wiki.creeper.harbor.mahjong;

import com.google.gson.Gson;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Lobby scorecards. All participants, including offline players, keep their original team. */
final class VolleyRecords {
    private static final Gson JSON = new Gson();
    private static final int RECENT = 5; // Proposed board length.

    private VolleyRecords() {}

    record PlayerInfo(UUID id, String name, @Nullable String texture, @Nullable String signature) {}

    record Score(int blue, int orange) {}

    /** A forfeit leaves the unfinished game's score separate from the completed games. */
    record Match(
            long finishedAt,
            List<PlayerInfo> roster,
            int rounds,
            int target,
            List<Score> scores,
            int winner,
            @Nullable Score interrupted) {
        Match {
            roster = List.copyOf(roster);
            scores = List.copyOf(scores);
        }

        static Match finish(
                long time, List<PlayerInfo> roster, VolleyRules rules, int leavingSlot) {
            boolean forfeit = leavingSlot >= 0;
            if (roster.size() != 2 * rules.size
                    || leavingSlot >= roster.size()
                    || forfeit == (rules.completed.size() == rules.rounds)) {
                throw new IllegalArgumentException(
                        "Incomplete or already settled volleyball match");
            }
            return new Match(
                    time,
                    roster,
                    rules.rounds,
                    rules.target,
                    rules.completed,
                    forfeit ? 1 - leavingSlot % 2 : rules.matchWinner(),
                    forfeit ? new Score(rules.points[0], rules.points[1]) : null);
        }

        int size() {
            return roster.size() / 2;
        }

        PlayerInfo member(int team, int index) {
            return roster.get(2 * index + team);
        }

        int wins(int team) {
            int wins = 0;
            for (Score score : scores) {
                if ((score.blue > score.orange ? 0 : 1) == team) wins++;
            }
            return wins;
        }
    }

    static void save(Connection c, Match match) throws SQLException {
        try (var ps = c.prepareStatement("INSERT INTO volley_match(card) VALUES (?)")) {
            ps.setString(1, JSON.toJson(match));
            ps.executeUpdate();
        }
    }

    static List<Match> recent(Connection c) throws SQLException {
        var matches = new ArrayList<Match>();
        try (var ps =
                c.prepareStatement("SELECT card FROM volley_match ORDER BY id DESC LIMIT ?")) {
            ps.setInt(1, RECENT);
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    matches.add(
                            Objects.requireNonNull(JSON.fromJson(rs.getString(1), Match.class)));
                }
            }
        }
        return List.copyOf(matches);
    }
}
