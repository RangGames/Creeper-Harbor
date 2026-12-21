package wiki.creeper.harbor.season.ranking;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.SeasonContentView;
import wiki.creeper.harbor.season.api.SeasonClock;
import wiki.creeper.harbor.season.api.SeasonPhase;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.api.TitleService;
import wiki.creeper.harbor.season.data.TitleStore;

/**
 * Season and all-time rankings. Database reads run off-thread and concurrent viewers share a
 * result.
 */
public final class HarborRanks {
    public enum Kind {
        LEVEL,
        CODEX,
        AQUARIUM,
        INCOME,
        LIKES,
        VISITS,
        HEARTS,
        CLEANUP;

        public String key() {
            return name().toLowerCase(Locale.ROOT);
        }

        public TitleId crown() {
            return TitleId.of("rank/" + key());
        }
    }

    public record Row(UUID id, String name, long score, long exp) {}

    public record Board(Kind kind, List<Row> rows, int species) {
        public int rank(UUID player) {
            for (int i = 0; i < rows.size(); i++) if (rows.get(i).id().equals(player)) return i + 1;
            return 0;
        }

        public String value(long score) {
            return switch (kind) {
                case CODEX ->
                        String.format(Locale.ROOT, "%.2f%%", 100.0 * score / Math.max(1, species));
                case INCOME -> String.format(Locale.US, "%,d G", score);
                case LEVEL -> "Lv." + score;
                default -> String.format(Locale.US, "%,d", score);
            };
        }
    }

    record Key(Kind kind, boolean lifetime, int season) {}

    private record Cached(Instant until, CompletableFuture<Board> result) {}

    private final Map<Key, Cached> cache = new ConcurrentHashMap<>();
    private final HarborApi api;
    private final SeasonClock clock;
    private final SeasonContentView content;
    private final TitleService titles;
    private final Logger log;

    public HarborRanks(
            HarborApi api,
            SeasonClock clock,
            SeasonContentView content,
            TitleService titles,
            Logger log) {
        this.api = api;
        this.clock = clock;
        this.content = content;
        this.titles = titles;
        this.log = log;
    }

    public CompletableFuture<Board> board(Kind kind, boolean lifetime) {
        Key key = new Key(kind, lifetime, clock.current().value());
        return cache.compute(
                        key,
                        (k, old) -> {
                            Instant now = Instant.now();
                            if (old != null
                                    && !old.result().isCompletedExceptionally()
                                    && old.until().isAfter(now)) return old;
                            return new Cached(
                                    now.plusSeconds(content.balance().rankingCheckSeconds()),
                                    api.database()
                                            .async(c -> read(c, k, clock.startsAt(), content, "")));
                        })
                .result();
    }

    // Only the elected server updates the temporary titles. Wait for revocations before granting.
    public void refreshLeaders() {
        if (clock.state() != SeasonPhase.ACTIVE) return;
        int season = clock.current().value();
        for (Kind kind : Kind.values()) {
            try {
                cache.remove(new Key(kind, false, season));
                Board result = board(kind, false).join();
                TitleId crown = kind.crown();
                Set<UUID> owners =
                        api.database()
                                .async(
                                        c -> {
                                            Set<UUID> current = new HashSet<>();
                                            try (PreparedStatement ps =
                                                    c.prepareStatement(
                                                            "SELECT uuid FROM titles WHERE title_id=?")) {
                                                ps.setString(1, crown.toString());
                                                try (ResultSet rs = ps.executeQuery()) {
                                                    while (rs.next())
                                                        current.add(
                                                                UUID.fromString(rs.getString(1)));
                                                }
                                            }
                                            return current;
                                        })
                                .join();
                if (clock.state() != SeasonPhase.ACTIVE || clock.current().value() != season)
                    return;
                UUID winner = result.rows().isEmpty() ? null : result.rows().getFirst().id();
                for (UUID owner : owners)
                    if (!owner.equals(winner)) titles.revoke(owner, crown).join();
                if (winner != null && !owners.contains(winner))
                    titles.grant(winner, crown, "rank:" + season).join();
            } catch (CompletionException e) {
                log.warn("랭킹 갱신 실패: {}", kind, e.getCause());
            }
        }
    }

    /** Called in the final snapshot transaction, before player_season is reset. */
    public static void finish(
            Connection c, int season, ZonedDateTime start, SeasonContentView content, String schema)
            throws SQLException {
        String prefix = SchemaName.prefix(schema);
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO rank_level_history (uuid,season,level,exp) SELECT uuid,season,level,exp FROM "
                                + prefix
                                + "player_season WHERE season=?")) {
            ps.setInt(1, season);
            ps.executeUpdate();
        }
        for (Kind kind : Kind.values()) {
            TitleId trophy = TitleId.of("winner/s" + season + "/" + kind.key());
            if (!content.titles().containsKey(trophy.id())) continue;
            Board board = read(c, new Key(kind, false, season), start, content, prefix);
            if (!board.rows().isEmpty())
                TitleStore.insert(
                        c, board.rows().getFirst().id(), trophy, season, "rank-final:" + season);
            try (PreparedStatement ps = c.prepareStatement("DELETE FROM titles WHERE title_id=?")) {
                ps.setString(1, kind.crown().toString());
                ps.executeUpdate();
            }
        }
    }

    // The first test season started accepting players ahead of its scheduled start date.
    private static Board read(
            Connection c, Key key, ZonedDateTime start, SeasonContentView content, String prefix)
            throws SQLException {
        int season = key.season();
        List<String> fish =
                content.snapshot().all(FishDef.TYPE).values().stream()
                        .filter(f -> f.season() <= season)
                        .map(f -> f.id().toString())
                        .toList();
        return query(c, key, start, fish, prefix);
    }

    static Board query(Connection c, Key key, ZonedDateTime start, List<String> fish, String prefix)
            throws SQLException {
        int season = key.season();
        boolean all = key.lifetime();
        if (key.kind() == Kind.CODEX && fish.isEmpty()) return new Board(key.kind(), List.of(), 0);
        boolean dated = !all && season > 1;
        String day = dated ? " AND g.day >= ?" : "";
        String period = all ? "" : " AND season=?";
        String from =
                switch (key.kind()) {
                    case LEVEL ->
                            all
                                    ? "SELECT uuid,level AS score,exp AS tie FROM (SELECT uuid,level,exp,ROW_NUMBER() OVER (PARTITION BY uuid ORDER BY level DESC,exp DESC) AS pos FROM (SELECT uuid,level,exp FROM player_season UNION ALL SELECT uuid,level,exp FROM rank_level_history) levels_all) best WHERE pos=1"
                                    : "SELECT uuid,level AS score,exp AS tie FROM "
                                            + prefix
                                            + "player_season WHERE season=?";
                    case CODEX ->
                            "SELECT uuid,COUNT(*) AS score,0 AS tie FROM "
                                    + (all ? "codex_total" : prefix + "codex_season")
                                    + " WHERE fish_id IN ("
                                    + String.join(",", Collections.nCopies(fish.size(), "?"))
                                    + ")"
                                    + period
                                    + " GROUP BY uuid";
                    case AQUARIUM ->
                            "SELECT uuid,SUM(points) AS score,0 AS tie FROM "
                                    + prefix
                                    + "aquarium_donation WHERE 1=1"
                                    + period
                                    + " GROUP BY uuid";
                    case INCOME ->
                            "SELECT uuid,SUM(delta) AS score,0 AS tie FROM ledger WHERE currency='GOLD' AND delta>0 AND reason IN ('FISH_SELL','ITEM_SELL','BIG_DEAL_SELL','QUEST_REWARD','CODEX_FIRST_CATCH','CODEX_REWARD','RPG_HUNT','TREASURE','CHART_REWARD','SEA_TRADE','TOURNAMENT_REWARD','FORTUNE','BOSS_REWARD','DUNGEON_REWARD')"
                                    + (dated ? " AND created_at>=?" : "")
                                    + " GROUP BY uuid";
                    case LIKES, VISITS ->
                            "SELECT h.owner AS uuid,"
                                    + (key.kind() == Kind.LIKES
                                            ? "COUNT(*)"
                                            : "COUNT(DISTINCT g.uuid)")
                                    + " AS score,0 AS tie FROM housing_plot h JOIN "
                                    + (key.kind() == Kind.LIKES ? "housing_like" : "housing_visit")
                                    + " g ON g.plot_id=h.plot_id WHERE g.uuid<>h.owner"
                                    + day
                                    + " GROUP BY h.owner";
                    case HEARTS ->
                            all
                                    ? "SELECT uuid,hearts AS score,0 AS tie FROM social_profile"
                                    : "SELECT g.target AS uuid,COUNT(*) AS score,0 AS tie FROM social_give g WHERE g.kind='heart'"
                                            + day
                                            + " GROUP BY g.target";
                    case CLEANUP ->
                            "SELECT uuid,SUM(recovered) AS score,0 AS tie FROM fishing_cleanup WHERE 1=1"
                                    + period
                                    + " GROUP BY uuid";
                };
        String sql =
                "SELECT a.uuid,p.name,a.score,a.tie FROM ("
                        + from
                        + ") a JOIN players p ON p.uuid=a.uuid WHERE a.score>0 ORDER BY a.score DESC,a.tie DESC,a.uuid ASC";
        List<Row> rows = new ArrayList<>();
        try (PreparedStatement ps = c.prepareStatement(sql)) {
            int i = 1;
            if (key.kind() == Kind.CODEX) for (String id : fish) ps.setString(i++, id);
            if (!all)
                switch (key.kind()) {
                    case INCOME -> {
                        if (dated) ps.setTimestamp(i, Timestamp.from(start.toInstant()));
                    }
                    case LIKES, VISITS, HEARTS -> {
                        if (dated) ps.setDate(i, java.sql.Date.valueOf(start.toLocalDate()));
                    }
                    default -> ps.setInt(i, season);
                }
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next())
                    rows.add(
                            new Row(
                                    UUID.fromString(rs.getString(1)),
                                    rs.getString(2),
                                    rs.getLong(3),
                                    rs.getLong(4)));
            }
        }
        return new Board(key.kind(), List.copyOf(rows), fish.size());
    }
}
