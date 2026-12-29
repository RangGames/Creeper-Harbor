package wiki.creeper.harbor.season.ranking;

import java.sql.*;
import java.time.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.season.api.*;
import wiki.creeper.harbor.season.content.RankingBoardDef;
import wiki.creeper.harbor.season.data.TitleStore;

/** Rebuilt from settled official runs. No incremental points or player saves. */
public final class SeasonLeague implements RankingSource {
    private final SeasonClock clock;
    private volatile Map<UUID, Standing> standings = Map.of();

    public SeasonLeague(SeasonClock clock) {
        this.clock = clock;
    }

    @Override
    public String id() {
        return "season_league";
    }

    public record Standing(int rank, int points, int weeks, int latestWeek, int latestPoints) {
        public League division() {
            return League.at(points);
        }
    }

    public Standing standing(UUID id) {
        return standings.getOrDefault(id, new Standing(0, 0, 0, 0, 0));
    }

    public static int points(int place) {
        if (place < 1) throw new IllegalArgumentException();
        return place == 1 ? 100 : place <= 3 ? 75 : place <= 10 ? 50 : 25;
    }

    record Result(UUID player, String name, int week, int place, Instant finished) {}

    record Table(List<Row> rows, Map<UUID, Standing> players) {}

    static Table score(List<Result> results) {
        Map<UUID, Map<Integer, Result>> best = new HashMap<>();
        for (Result r : results) {
            best.computeIfAbsent(r.player(), k -> new TreeMap<>())
                    .merge(
                            r.week(),
                            r,
                            (a, b) ->
                                    points(a.place()) > points(b.place())
                                                    || (points(a.place()) == points(b.place())
                                                            && !a.finished().isAfter(b.finished()))
                                            ? a
                                            : b);
        }
        List<Row> rows = new ArrayList<>();
        for (var entry : best.entrySet()) {
            var weeks = entry.getValue();
            Result last = Objects.requireNonNull(weeks.get(Collections.max(weeks.keySet())));
            int sum = weeks.values().stream().mapToInt(r -> points(r.place())).sum();
            rows.add(new Row(last.player(), last.name(), sum, 0, last.finished(), 1));
        }
        rows.sort(
                Comparator.comparingDouble(Row::value)
                        .reversed()
                        .thenComparing(Row::achievedAt)
                        .thenComparing(r -> String.valueOf(r.uuid())));
        Map<UUID, Standing> players = new HashMap<>();
        for (Row row : rows) {
            UUID id = Objects.requireNonNull(row.uuid());
            var weeks = Objects.requireNonNull(best.get(id));
            Result last = Objects.requireNonNull(weeks.get(Collections.max(weeks.keySet())));
            players.put(
                    id,
                    new Standing(
                            players.size() + 1,
                            (int) row.value(),
                            weeks.size(),
                            last.week(),
                            points(last.place())));
        }
        return new Table(List.copyOf(rows), Map.copyOf(players));
    }

    static Table load(Connection c, int season, @Nullable String schema, Instant start, Instant end)
            throws SQLException {
        List<Result> results = new ArrayList<>();
        String sql =
                "SELECT s.uuid,s.name,e.started_at,e.ends_at,ROW_NUMBER() OVER (PARTITION BY s.run_id ORDER BY s.score DESC,s.updated_at,s.uuid) FROM "
                        + SchemaName.prefix(schema)
                        + "tournament_score s JOIN sea_event_log e ON e.run_id=s.run_id AND e.run_season=s.season"
                        + " WHERE s.season=? AND e.event_id='harbor:event/weekly_tournament' AND e.state='ENDED' AND e.manual=FALSE"
                        + " AND e.started_at>=? AND e.started_at<? AND e.ends_at<=? AND s.score>0 AND s.rewarded=TRUE";
        try (var ps = c.prepareStatement(sql)) {
            ps.setInt(1, season);
            ps.setTimestamp(2, Timestamp.from(start));
            ps.setTimestamp(3, Timestamp.from(end));
            ps.setTimestamp(4, Timestamp.from(end));
            try (var rs = ps.executeQuery()) {
                while (rs.next()) {
                    int week =
                            1
                                    + (int)
                                            (Duration.between(start, rs.getTimestamp(3).toInstant())
                                                            .toDays()
                                                    / 7);
                    results.add(
                            new Result(
                                    UUID.fromString(rs.getString(1)),
                                    rs.getString(2),
                                    week,
                                    rs.getInt(5),
                                    rs.getTimestamp(4).toInstant()));
                }
            }
        }
        return score(results);
    }

    private Table table(Connection c, int season, @Nullable String schema) throws SQLException {
        return load(c, season, schema, clock.weekStart(1).toInstant(), clock.endsAt().toInstant());
    }

    void refresh(Connection c) throws SQLException {
        standings = table(c, clock.current().value(), null).players();
    }

    @Override
    public List<Row> query(
            Connection c,
            RankingBoardDef def,
            League league,
            int season,
            @Nullable String schema,
            int limit)
            throws SQLException {
        Table t = table(c, season, schema);
        return t.rows().stream()
                .filter(r -> league == League.ALL || League.at((int) r.value()) == league)
                .limit(limit)
                .toList();
    }

    record Award(UUID player, TitleId title) {}

    static List<Award> settle(Connection c, int season, Map<UUID, Standing> players)
            throws SQLException {
        List<Award> awards = new ArrayList<>();
        if (players.isEmpty()) return awards;
        Set<Award> owned = new HashSet<>();
        try (var ps =
                c.prepareStatement("SELECT uuid,title_id FROM titles WHERE title_id IN (?,?,?)")) {
            ps.setString(1, League.BRONZE.trophy().toString());
            ps.setString(2, League.SILVER.trophy().toString());
            ps.setString(3, League.GOLD.trophy().toString());
            try (var rs = ps.executeQuery()) {
                while (rs.next())
                    owned.add(
                            new Award(
                                    UUID.fromString(rs.getString(1)), TitleId.of(rs.getString(2))));
            }
        }
        for (var entry : players.entrySet()) {
            for (League l : League.values()) {
                if (l == League.ALL || entry.getValue().points() < l.threshold) continue;
                Award award = new Award(entry.getKey(), l.trophy());
                if (!owned.contains(award)
                        && TitleStore.insert(
                                c, award.player(), award.title(), season, "league:" + season))
                    awards.add(award);
            }
        }
        return awards;
    }

    List<Award> settleSeason(Connection c, int season, @Nullable String schema)
            throws SQLException {
        return settle(c, season, table(c, season, schema).players());
    }
}
