package wiki.creeper.harbor.core.playerlog;

import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.sql.Types;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.db.SqlFunction;
import wiki.creeper.harbor.common.redis.DistributedLock;
import wiki.creeper.harbor.common.time.HarborTime;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemService;
import wiki.creeper.harbor.core.api.PlayerLogService;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * {@link PlayerLogService} implementation: buffers entries in memory and writes them to player_log
 * in batches every {@code player_log.flush_ticks}. Rows are kept forever unless {@code
 * player_log.retention_days} is set above 0; then a daily job on one server (distributed lock)
 * deletes older rows.
 */
public final class PlayerLogWriter implements PlayerLogService {

    private static final int CATEGORY_MAX = 16;
    private static final int ACTION_MAX = 64;
    private static final int DETAIL_MAX = 1024;
    private static final int WORLD_MAX = 64;

    private static final int PRUNE_CHUNK = 5000;
    private static final LocalTime PRUNE_AT = LocalTime.of(4, 30);
    private static final String PRUNE_LOCK = "harbor:lock:player-log-prune";

    /** One buffered row. */
    record Entry(
            UUID eventId,
            UUID uuid,
            String category,
            String action,
            @Nullable String detail,
            @Nullable String world,
            @Nullable Integer x,
            @Nullable Integer y,
            @Nullable Integer z,
            Instant at) {}

    /** One row read back (name from players, if known). */
    public record Row(
            long id,
            UUID uuid,
            @Nullable String name,
            String server,
            String category,
            String action,
            @Nullable String detail,
            @Nullable String world,
            @Nullable Integer x,
            @Nullable Integer y,
            @Nullable Integer z,
            Instant at) {}

    private final Database db;
    private final ItemService items;
    private final String serverId;
    private final Supplier<Balance> balance;
    private final Tasks tasks;
    private final Logger log;
    private final PlayerLogBuffer buffer;
    private final AtomicBoolean scheduled = new AtomicBoolean();

    public PlayerLogWriter(
            Database db,
            ItemService items,
            String serverId,
            Supplier<Balance> balance,
            Tasks tasks,
            Logger log) {
        this(
                db,
                items,
                serverId,
                balance,
                tasks,
                log,
                Path.of("plugins", "Harbor", "player-log-retry"));
    }

    PlayerLogWriter(
            Database db,
            ItemService items,
            String serverId,
            Supplier<Balance> balance,
            Tasks tasks,
            Logger log,
            Path directory) {
        this.db = db;
        this.buffer =
                new PlayerLogBuffer(
                        directory.resolve(
                                UUID.nameUUIDFromBytes(
                                                serverId.getBytes(
                                                        java.nio.charset.StandardCharsets.UTF_8))
                                        .toString()),
                        log,
                        this::write);
        this.items = items;
        this.serverId = serverId;
        this.balance = balance;
        this.tasks = tasks;
        this.log = log;
    }

    public void start(DistributedLock locks, HarborTime time) {
        long period = Math.max(20, balance.get().integer("player_log.flush_ticks", 60));
        var _ =
                tasks.timer(
                        period,
                        period,
                        () -> {
                            if (buffer.needsFlush() && scheduled.compareAndSet(false, true)) {
                                var _ =
                                        tasks.async(this::flush)
                                                .whenComplete((v, e) -> scheduled.set(false));
                            }
                        });
        schedulePrune(locks, time);
    }

    /** Whether a log group is turned on in balance.yml ({@code player_log.<key>}). */
    public boolean enabled(String key, boolean fallback) {
        Balance b = balance.get();
        return b.bool("player_log.enabled", true) && b.bool("player_log." + key, fallback);
    }

    Balance balance() {
        return balance.get();
    }

    @Override
    public void record(
            UUID player,
            String category,
            String action,
            @Nullable String detail,
            @Nullable Location at) {
        if (!balance.get().bool("player_log.enabled", true)) {
            return;
        }
        int max = balance.get().integer("player_log.max_pending", 20000);
        String world = null;
        Integer x = null;
        Integer y = null;
        Integer z = null;
        if (at != null) {
            World w = at.getWorld();
            if (w != null) {
                world = LogText.clip(w.getName(), WORLD_MAX);
                x = at.getBlockX();
                y = at.getBlockY();
                z = at.getBlockZ();
            }
        }
        buffer.offer(
                new Entry(
                        UUID.randomUUID(),
                        player,
                        LogText.clip(category, CATEGORY_MAX),
                        LogText.clip(action, ACTION_MAX),
                        detail == null ? null : LogText.clip(detail, DETAIL_MAX),
                        world,
                        x,
                        y,
                        z,
                        Instant.now()),
                max);
    }

    /**
     * Copies an external event (module events relayed by Harbor-Web, Skript events) into the log of
     * each player it names: {@code player}, and {@code buyer}/{@code seller} for trades. Category
     * is the type's first part ({@code quest.completed} → {@code quest}). {@code server.*} events
     * are skipped (Core records sessions itself).
     *
     * @param data already normalized for JSON
     */
    @Override
    public void recordEvent(String type, @Nullable UUID player, Map<String, ?> data) {
        mirrorEvent(type, player, data);
    }

    public void mirrorEvent(String type, @Nullable UUID player, Map<String, ?> data) {
        int dot = type.indexOf('.');
        if (dot <= 0 || type.startsWith("server.") || !enabled("events", true)) {
            return;
        }
        Set<String> skipped =
                LogText.words(balance.get().string("player_log.skip_events").orElse(""));
        if (skipped.contains(type)) {
            return;
        }
        Set<UUID> who = new LinkedHashSet<>();
        if (player != null) {
            who.add(player);
        }
        for (String key : List.of("player", "buyer", "seller")) {
            UUID u = uuid(data.get(key));
            if (u != null) {
                who.add(u);
            }
        }
        for (String key : List.of("members", "participants")) {
            if (data.get(key) instanceof java.util.Collection<?> list) {
                for (Object o : list) {
                    UUID u = uuid(o);
                    if (u != null) {
                        who.add(u);
                    }
                }
            }
        }
        String category = type.substring(0, dot);
        for (UUID u : who) {
            record(u, category, type, LogText.eventDetail(data, u), null);
        }
    }

    @Override
    public String describe(ItemStack stack) {
        return key(stack) + " x" + stack.getAmount() + uid(stack);
    }

    /** Item identity without amount (container counts are keyed by this). */
    String key(ItemStack stack) {
        HarborItem item = items.read(stack).orElse(null);
        if (item instanceof HarborItem.Plain plain) {
            return plain.id().toString();
        }
        if (item instanceof HarborItem.Fish fish) {
            return fish.species()
                    + "★"
                    + fish.quality().stars()
                    + String.format(java.util.Locale.ROOT, "(%.1fcm)", fish.sizeCm());
        }
        return stack.getType().getKey().getKey();
    }

    private String uid(ItemStack stack) {
        if (items.read(stack).orElse(null) instanceof HarborItem.Fish fish) {
            UUID uid = fish.uid();
            if (uid != null) {
                return " uid=" + uid;
            }
        }
        return "";
    }

    /** Copies an admin action aimed at a player into that player's log (category admin). */
    public void mirrorAdmin(
            String actor, String action, @Nullable String target, @Nullable String detail) {
        UUID u = uuid(target);
        // Looking at the log is not something done to the player
        if (u == null || action.startsWith("log.") || !enabled("admin", true)) {
            return;
        }
        record(
                u,
                "admin",
                "admin." + action,
                "by=" + actor + (detail == null || detail.isEmpty() ? "" : " " + detail),
                null);
    }

    private static @Nullable UUID uuid(@Nullable Object value) {
        if (value == null) {
            return null;
        }
        String s = value.toString();
        if (s.length() != 36) {
            return null;
        }
        try {
            return UUID.fromString(s);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Writes what is buffered (virtual thread, or the main thread while stopping). */
    public void flush() {
        try {
            buffer.flush();
        } catch (java.util.concurrent.CompletionException ignored) {
            // Already logged. The next timer pass will retry.
        }
    }

    public void close() {
        buffer.close();
    }

    private CompletableFuture<List<Row>> readAfterFlush(SqlFunction<List<Row>> query) {
        return CompletableFuture.runAsync(buffer::flush, db.executor())
                .thenCompose(ignored -> db.async(query));
    }

    private void write(List<Entry> batch) throws SQLException {
        db.txVoid(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    "INSERT INTO player_log (uuid, server, category, action, detail, world, x, y, z, created_at,event_id)"
                                            + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, FROM_UNIXTIME(? / 1000.0), ?) ON DUPLICATE KEY UPDATE event_id=VALUES(event_id)")) {
                        for (Entry e : batch) {
                            ps.setObject(1, e.uuid());
                            ps.setString(2, serverId);
                            ps.setString(3, e.category());
                            ps.setString(4, e.action());
                            ps.setString(5, e.detail());
                            ps.setString(6, e.world());
                            setInt(ps, 7, e.x());
                            setInt(ps, 8, e.y());
                            setInt(ps, 9, e.z());
                            ps.setLong(10, e.at().toEpochMilli());
                            ps.setObject(11, e.eventId());
                            ps.addBatch();
                        }
                        ps.executeBatch();
                    }
                });
    }

    private static void setInt(PreparedStatement ps, int index, @Nullable Integer value)
            throws SQLException {
        if (value == null) {
            ps.setNull(index, Types.INTEGER);
        } else {
            ps.setInt(index, value);
        }
    }

    // ------------------------------------------------------------------ Queries

    // Legacy JDBC timestamps were bound in JVM local time. Use epoch milliseconds for
    // new rows so SQL consumers and servers in different zones agree on the instant.
    private static final String SINCE =
            "((l.event_id IS NULL AND l.created_at >= ?) OR (l.event_id IS NOT NULL AND l.created_at >= FROM_UNIXTIME(? / 1000.0)))";

    private static final String SELECT =
            "SELECT l.id, l.uuid, p.name, l.server, l.category, l.action, l.detail, l.world, l.x, l.y, l.z, l.created_at, IF(l.event_id IS NULL,NULL,UNIX_TIMESTAMP(l.created_at)*1000)"
                    + " FROM player_log l LEFT JOIN players p ON p.uuid = l.uuid ";

    /** Newest first. category null = all. */
    public CompletableFuture<List<Row>> recent(
            UUID uuid, @Nullable String category, int offset, int limit) {
        return readAfterFlush(
                c -> {
                    String sql =
                            SELECT
                                    + "WHERE l.uuid = ?"
                                    + (category == null ? "" : " AND l.category = ?")
                                    + " ORDER BY l.id DESC LIMIT ? OFFSET ?";
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        int i = 1;
                        ps.setObject(i++, uuid);
                        if (category != null) {
                            ps.setString(i++, category);
                        }
                        ps.setInt(i++, limit);
                        ps.setInt(i, offset);
                        return rows(ps);
                    }
                });
    }

    /** Entries within a box around a point since a time (who was here). */
    public CompletableFuture<List<Row>> near(
            String world, int x, int y, int z, int radius, Instant since, int limit) {
        return readAfterFlush(
                c -> {
                    try (PreparedStatement ps =
                            c.prepareStatement(
                                    SELECT
                                            + "WHERE l.world = ? AND "
                                            + SINCE
                                            + " AND l.server = ?"
                                            + " AND l.x BETWEEN ? AND ? AND l.y BETWEEN ? AND ? AND l.z BETWEEN ? AND ?"
                                            + " ORDER BY l.id DESC LIMIT ?")) {
                        ps.setString(1, world);
                        ps.setTimestamp(2, Timestamp.from(since));
                        ps.setLong(3, since.toEpochMilli());
                        ps.setString(4, serverId);
                        ps.setInt(5, x - radius);
                        ps.setInt(6, x + radius);
                        ps.setInt(7, y - radius);
                        ps.setInt(8, y + radius);
                        ps.setInt(9, z - radius);
                        ps.setInt(10, z + radius);
                        ps.setInt(11, limit);
                        return rows(ps);
                    }
                });
    }

    /** Text search in detail (chat, commands, items) since a time, newest first. */
    public CompletableFuture<List<Row>> find(
            String text, @Nullable String category, Instant since, int limit) {
        return readAfterFlush(
                c -> {
                    String sql =
                            SELECT
                                    + "WHERE "
                                    + SINCE
                                    + " AND l.detail LIKE ? ESCAPE '!'"
                                    + (category == null ? "" : " AND l.category = ?")
                                    + " ORDER BY l.id DESC LIMIT ?";
                    try (PreparedStatement ps = c.prepareStatement(sql)) {
                        int i = 1;
                        ps.setTimestamp(i++, Timestamp.from(since));
                        ps.setLong(i++, since.toEpochMilli());
                        ps.setString(i++, "%" + LogText.likeEscape(text) + "%");
                        if (category != null) {
                            ps.setString(i++, category);
                        }
                        ps.setInt(i, limit);
                        return rows(ps);
                    }
                });
    }

    private static List<Row> rows(PreparedStatement ps) throws SQLException {
        List<Row> out = new ArrayList<>();
        try (ResultSet rs = ps.executeQuery()) {
            while (rs.next()) {
                long millis = rs.getLong(13);
                Instant at =
                        rs.wasNull()
                                ? rs.getTimestamp(12).toInstant()
                                : Instant.ofEpochMilli(millis);
                out.add(
                        new Row(
                                rs.getLong(1),
                                rs.getObject(2, UUID.class),
                                rs.getString(3),
                                rs.getString(4),
                                rs.getString(5),
                                rs.getString(6),
                                rs.getString(7),
                                rs.getString(8),
                                (Integer) rs.getObject(9),
                                (Integer) rs.getObject(10),
                                (Integer) rs.getObject(11),
                                at));
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ Retention

    private void schedulePrune(DistributedLock locks, HarborTime time) {
        long delayTicks = Math.max(20, time.untilNext(PRUNE_AT).toSeconds() * 20);
        var _ =
                tasks.later(
                        delayTicks,
                        () -> {
                            var _ = tasks.async(() -> prune(locks));
                            schedulePrune(locks, time);
                        });
    }

    private void prune(DistributedLock locks) {
        // 0 or less (the default) = keep forever
        int days = balance.get().integer("player_log.retention_days", 0);
        if (days <= 0) {
            return;
        }
        Optional<DistributedLock.Handle> lock;
        try {
            lock = locks.tryAcquire(PRUNE_LOCK, Duration.ofMinutes(30));
        } catch (RuntimeException e) {
            log.warn("player_log 정리 잠금 실패: {}", String.valueOf(e.getMessage()));
            return;
        }
        if (lock.isEmpty()) {
            return;
        }
        long total = 0;
        try {
            Timestamp cutoff = Timestamp.from(Instant.now().minus(Duration.ofDays(days)));
            while (true) {
                int rows =
                        db.tx(
                                c -> {
                                    try (PreparedStatement ps =
                                            c.prepareStatement(
                                                    "DELETE FROM player_log WHERE (event_id IS NULL AND created_at < ?) OR (event_id IS NOT NULL AND created_at < FROM_UNIXTIME(? / 1000.0)) LIMIT "
                                                            + PRUNE_CHUNK)) {
                                        ps.setTimestamp(1, cutoff);
                                        ps.setLong(2, cutoff.getTime());
                                        return ps.executeUpdate();
                                    }
                                });
                total += rows;
                if (rows < PRUNE_CHUNK) {
                    break;
                }
            }
        } catch (SQLException e) {
            log.warn("player_log 정리 실패: {}", String.valueOf(e.getMessage()));
        } finally {
            lock.get().release();
        }
        if (total > 0) {
            log.info("player_log {}행 정리 ({}일 경과)", total, days);
        }
    }
}
