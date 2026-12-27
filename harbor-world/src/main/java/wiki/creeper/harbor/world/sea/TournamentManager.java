package wiki.creeper.harbor.world.sea;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ActiveSeaEvent;
import wiki.creeper.harbor.world.api.SeaEventType;
import wiki.creeper.harbor.world.content.SeaEventDef;

/**
 * Weekly fishing tournament (docs 20 0.1: scheduled by the World sea event scheduler, ranked by the
 * Season RankingService). For each species caught with a rod during the tournament, adds rarity
 * score × (1 + quality bonus × (★ − 1)) directly to tournament_score (an increment rather than an
 * absolute value so it carries over across servers). Season reads the leaderboard as the source
 * {@code tournament}, and when it ends the scheduler server pays rank rewards (ledger
 * TOURNAMENT_REWARD, reference ID tour:&lt;run ID&gt;).
 */
public final class TournamentManager implements Listener {

    /** Ranking source (called by Season RankingSource, virtual thread). */
    public record Row(UUID uuid, String name, int score, int catches, Instant updatedAt) {}

    // Both sides use the same database clock, even when two servers disagree about local time.
    private static final String CUTOFF = "CURRENT_TIMESTAMP(6) - INTERVAL 30 SECOND";

    private final WorldKit kit;
    private final Map<String, ActiveSeaEvent> running = new HashMap<>();
    private boolean checking;

    public TournamentManager(WorldKit kit) {
        this.kit = kit;
    }

    void begin(ActiveSeaEvent event) {
        running.put(event.runId(), event);
    }

    /** End: rewards are paid by the server that ran the scheduler ({@link #checkRewards}). */
    void end(ActiveSeaEvent event, boolean finished) {
        running.remove(event.runId());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCatch(FishCaughtEvent event) {
        if (running.isEmpty()) {
            return;
        }
        Instant now = Instant.now();
        Player player = event.getPlayer();
        for (ActiveSeaEvent run : running.values()) {
            if (!eligible(run, event.source(), event.region(), now)) {
                continue;
            }
            Optional<SeaEventDef.Tournament> cfg =
                    kit.api()
                            .content()
                            .snapshot()
                            .get(SeaEventDef.TYPE, run.eventId())
                            .map(SeaEventDef::tournament);
            if (cfg.isEmpty()) {
                continue;
            }
            int points = score(cfg.get(), event.fish().grade(), event.item().quality().stars());
            if (points <= 0) {
                continue;
            }
            UUID uuid = player.getUniqueId();
            String name = player.getName();
            int season = kit.season();
            String runId = run.runId();
            var saved = kit.api().database().async(c -> add(c, runId, uuid, season, name, points));
            // Never retry an uncertain commit: adding the same catch twice would change the ranks.
            // Retain only IDs until completion, not the player, item or catch event.
            var _ =
                    announce(
                            saved,
                            kit.tasks().main(),
                            key -> {
                                Player online = Bukkit.getPlayer(uuid);
                                if (online != null) {
                                    kit.actionBar(
                                            online,
                                            key,
                                            Placeholder.unparsed("points", String.valueOf(points)));
                                }
                            },
                            error ->
                                    kit.log()
                                            .warn(
                                                    "대회 점수 기록 실패 {}: {}",
                                                    runId,
                                                    String.valueOf(error)));
        }
    }

    static CompletableFuture<Void> announce(
            CompletableFuture<Boolean> saved,
            Executor main,
            Consumer<String> notify,
            Consumer<Throwable> log) {
        return saved.handleAsync(
                (accepted, error) -> {
                    if (error != null) {
                        log.accept(error);
                        notify.accept("world.tournament.save_failed");
                    } else {
                        notify.accept(
                                Boolean.TRUE.equals(accepted)
                                        ? "world.tournament.points"
                                        : "world.tournament.closed");
                    }
                    return null;
                },
                main);
    }

    static boolean eligible(
            ActiveSeaEvent run, CatchSource source, RegionId region, Instant caughtAt) {
        return source == CatchSource.ROD
                && run.phase() == ActiveSeaEvent.Phase.ACTIVE
                && !caughtAt.isBefore(run.startsAt())
                && caughtAt.isBefore(run.endsAt())
                && run.covers(region);
    }

    static int score(SeaEventDef.Tournament cfg, Grade grade, int stars) {
        return (int) Math.round(cfg.points(grade) * (1 + cfg.qualityBonus() * (stars - 1)));
    }

    // Lock only the requested run. Scanning all historical events FOR UPDATE can block unrelated
    // catches. Writers share the row, and settlement waits for all accepted scores to commit.
    private static boolean lockRun(Connection c, String runId, int season, boolean settling)
            throws SQLException {
        String condition =
                settling
                        ? " AND state = 'ENDED' FOR UPDATE"
                        : " AND state IN ('ACTIVE','ENDED') LOCK IN SHARE MODE";
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT 1 FROM sea_event_log WHERE run_id = ? AND run_season = ?"
                                + condition)) {
            ps.setString(1, runId);
            ps.setInt(2, season);
            try (ResultSet rs = ps.executeQuery()) {
                return rs.next();
            }
        }
    }

    static boolean add(Connection c, String runId, UUID uuid, int season, String name, int points)
            throws SQLException {
        if (!lockRun(c, runId, season, false)) return false;
        // CURRENT_TIMESTAMP is fixed at statement start. Test it AFTER acquiring the lock so a
        // writer that waited behind a payout cannot use its earlier arrival time to change ranks.
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO tournament_score (run_id, uuid, season, name, score, catches)"
                                + " SELECT run_id, ?, run_season, ?, ?, 1 FROM sea_event_log"
                                + " WHERE run_id = ? AND ends_at > "
                                + CUTOFF
                                + " ON DUPLICATE KEY UPDATE score = score + VALUES(score),"
                                + " catches = catches + 1, name = VALUES(name)")) {
            ps.setObject(1, uuid);
            ps.setString(2, name);
            ps.setInt(3, points);
            ps.setString(4, runId);
            return ps.executeUpdate() > 0;
        }
    }

    /** Top limit players of the most recent tournament this season (archive if schema is given). */
    public static List<Row> top(Connection c, int season, @Nullable String schema, int limit)
            throws SQLException {
        String table = (schema == null ? "" : schema + ".") + "tournament_score";
        String run = null;
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT run_id FROM "
                                + table
                                + " WHERE season = ? ORDER BY updated_at DESC LIMIT 1")) {
            ps.setInt(1, season);
            try (ResultSet rs = ps.executeQuery()) {
                if (rs.next()) {
                    run = rs.getString(1);
                }
            }
        }
        if (run == null) {
            return List.of();
        }
        return runTop(c, table, run, limit, false);
    }

    private static List<Row> runTop(
            Connection c, String table, String run, int limit, boolean settling)
            throws SQLException {
        List<Row> rows = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT uuid, name, score, catches, updated_at FROM "
                                + table
                                + " WHERE run_id = ? ORDER BY score DESC, updated_at ASC, uuid ASC LIMIT ?"
                                // Read the latest committed scores, even under REPEATABLE READ.
                                + (settling ? " LOCK IN SHARE MODE" : ""))) {
            ps.setString(1, run);
            ps.setInt(2, limit);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    Timestamp t = rs.getTimestamp(5);
                    rows.add(
                            new Row(
                                    rs.getObject(1, UUID.class),
                                    rs.getString(2),
                                    rs.getInt(3),
                                    rs.getInt(4),
                                    t == null ? Instant.EPOCH : t.toInstant()));
                }
            }
        }
        return rows;
    }

    record Settlement(String runId, SeaEventDef.Tournament cfg, List<Row> rows) {}

    /**
     * Resume after shutdown, including a crash between the last ledger credit and the marker. The
     * log is authoritative: manual cancellations and previous seasons must never pay.
     */
    static List<Settlement> due(
            Connection c, int season, Map<String, SeaEventDef.Tournament> definitions)
            throws SQLException {
        List<Settlement> result = new ArrayList<>();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "SELECT e.run_id, e.event_id FROM sea_event_log e"
                                + " WHERE e.run_season = ? AND e.state = 'ENDED' AND e.ends_at <= "
                                + CUTOFF
                                + " AND EXISTS (SELECT 1 FROM tournament_score s WHERE s.run_id = e.run_id"
                                + " AND s.season = e.run_season AND s.rewarded = FALSE) ORDER BY e.run_id")) {
            ps.setInt(1, season);
            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    String run = rs.getString(1);
                    SeaEventDef.Tournament cfg = definitions.get(rs.getString(2));
                    if (cfg == null || cfg.rewards().isEmpty()) continue;
                    if (!lockRun(c, run, season, true)) continue;
                    int last = cfg.rewards().getLast().to();
                    result.add(
                            new Settlement(
                                    run, cfg, runTop(c, "tournament_score", run, last, true)));
                }
            }
        }
        return result;
    }

    /** Several servers may check the same run. Per-player ledger references prevent double pay. */
    void checkRewards() {
        if (checking) return;
        int season = kit.season();
        Map<String, SeaEventDef.Tournament> definitions = new HashMap<>();
        for (SeaEventDef def : kit.api().content().snapshot().all(SeaEventDef.TYPE).values()) {
            SeaEventDef.Tournament cfg = def.tournament();
            if (isTournament(def) && cfg != null && !cfg.rewards().isEmpty()) {
                definitions.put(def.id().toString(), cfg);
            }
        }
        if (definitions.isEmpty()) return;
        checking = true;
        var _ =
                kit.api()
                        .database()
                        .async(c -> due(c, season, definitions))
                        .thenComposeAsync(
                                runs -> {
                                    if (kit.season() != season) {
                                        return CompletableFuture.<Void>completedFuture(null);
                                    }
                                    return CompletableFuture.allOf(
                                            runs.stream()
                                                    .map(this::reward)
                                                    .toArray(CompletableFuture<?>[]::new));
                                },
                                kit.tasks().main())
                        .whenCompleteAsync(
                                (ignored, error) -> {
                                    checking = false;
                                    if (error != null) {
                                        kit.log()
                                                .warn("대회 보상 지급 재시도 예정: {}", String.valueOf(error));
                                    }
                                },
                                kit.tasks().main());
    }

    static boolean credited(Result<Long, LedgerError> result) {
        return result.isOk()
                || (result instanceof Result.Err<Long, LedgerError>(LedgerError reason)
                        && reason == LedgerError.DUPLICATE);
    }

    private CompletableFuture<Void> reward(Settlement run) {
        List<CompletableFuture<Void>> payments = new ArrayList<>();
        for (int i = 0; i < run.rows().size(); i++) {
            int rank = i + 1;
            Row row = run.rows().get(i);
            for (SeaEventDef.Reward bracket : run.cfg().rewards()) {
                if (rank < bracket.from() || rank > bracket.to() || bracket.gold() <= 0) continue;
                payments.add(pay(run.runId(), row.uuid(), rank, bracket.gold()));
                break;
            }
        }
        // An incomplete batch is retried. Existing per-player ledger references prevent duplicates.
        return CompletableFuture.allOf(payments.toArray(CompletableFuture<?>[]::new))
                .thenCompose(
                        ignored ->
                                kit.api().database().asyncVoid(c -> markRewarded(c, run.runId())));
    }

    private CompletableFuture<Void> pay(String runId, UUID uuid, int rank, long amount) {
        return kit.api()
                .currency()
                .give(uuid, Currency.GOLD, amount, LedgerReason.TOURNAMENT_REWARD, "tour:" + runId)
                .thenAccept(
                        result -> {
                            if (!credited(result)) {
                                throw new IllegalStateException("대회 보상 지급 실패: " + runId);
                            }
                            if (!result.isOk()) return;
                            Player p = Bukkit.getPlayer(uuid);
                            if (p != null) {
                                kit.send(
                                        p,
                                        "world.tournament.reward",
                                        Placeholder.unparsed("rank", String.valueOf(rank)),
                                        Placeholder.unparsed("reward", String.valueOf(amount)));
                            }
                        });
    }

    static void markRewarded(Connection c, String runId) throws SQLException {
        // updated_at is the tie-breaker, and would otherwise change on every UPDATE.
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE tournament_score SET rewarded = TRUE, updated_at = updated_at"
                                + " WHERE run_id = ? AND rewarded = FALSE")) {
            ps.setString(1, runId);
            ps.executeUpdate();
        }
    }

    public boolean isRunning() {
        return !running.isEmpty();
    }

    static boolean isTournament(SeaEventDef def) {
        return def.type() == SeaEventType.TOURNAMENT;
    }
}
