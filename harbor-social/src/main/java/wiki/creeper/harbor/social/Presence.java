package wiki.creeper.harbor.social;

import io.lettuce.core.KeyValue;
import io.lettuce.core.SetArgs;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.redis.Redis;

/**
 * Where players are on the network (proposed): Redis {@code harbor:social:presence:<uuid>} = {@code
 * server|region|status|name}, refreshed by the server the player is on and expiring a little after
 * they leave. A missing key means offline. The status follows what the player is doing (holding a
 * rod = fishing, idle for a while = away, else online) unless a feature sets another one for a
 * moment (Sora Talk open = talking).
 */
public final class Presence {

    private static final String KEY = "harbor:social:presence:";

    /** Seconds a key lives after its player quits (a server move writes it again at once). */
    private static final long QUIT_TTL = 10;

    /** Status keys (messages social.status.*). */
    public static final String ONLINE = "online";

    public static final String FISHING = "fishing";
    public static final String AWAY = "away";
    public static final String TALKING = "talking";

    /** Where a player is. */
    public record Where(String server, String region, String status, String name) {

        String encode() {
            return clean(server) + "|" + clean(region) + "|" + clean(status) + "|" + name;
        }

        static @Nullable Where decode(@Nullable String raw) {
            if (raw == null) {
                return null;
            }
            String[] p = raw.split("\\|", 4);
            return p.length < 4 ? null : new Where(p[0], p[1], p[2], p[3]);
        }

        private static String clean(String s) {
            return s.replace('|', '/');
        }
    }

    private final Redis redis;
    private final String serverId;
    private final Function<Player, String> regionOf;
    private final Logger log;
    private final Map<UUID, Long> lastActive = new ConcurrentHashMap<>();
    private final Map<UUID, String> forced = new ConcurrentHashMap<>();
    private final Map<UUID, String> sent = new ConcurrentHashMap<>();

    /**
     * @param regionOf name of the region an online player is in ("" if unknown); main thread
     */
    public Presence(Redis redis, String serverId, Function<Player, String> regionOf, Logger log) {
        this.redis = redis;
        this.serverId = serverId;
        this.regionOf = regionOf;
        this.log = log;
    }

    public String serverId() {
        return serverId;
    }

    /** The player did something (moved, chatted, clicked). Any thread. */
    public void active(UUID player) {
        lastActive.put(player, System.currentTimeMillis());
    }

    /** Sets (or clears with null) a status that wins over the automatic one. */
    public void force(UUID player, @Nullable String status) {
        if (status == null) {
            forced.remove(player);
        } else {
            forced.put(player, status);
        }
    }

    /** The status of an online player on this server. Main thread. */
    public String status(Player player, int afkSeconds) {
        String f = forced.get(player.getUniqueId());
        if (f != null) {
            return f;
        }
        long last = lastActive.getOrDefault(player.getUniqueId(), System.currentTimeMillis());
        if (System.currentTimeMillis() - last > afkSeconds * 1000L) {
            return AWAY;
        }
        Material hand = player.getInventory().getItemInMainHand().getType();
        return hand == Material.FISHING_ROD ? FISHING : ONLINE;
    }

    /** Writes the entries of these players (call from the main thread; the writes are async). */
    public void refresh(Collection<? extends Player> players, int ttlSeconds, int afkSeconds) {
        for (Player p : players) {
            Where where =
                    new Where(serverId, regionOf.apply(p), status(p, afkSeconds), p.getName());
            write(p.getUniqueId(), where, ttlSeconds);
        }
    }

    /**
     * Players on this server whose status changed since the last call, with the new status (main
     * thread). Only those entries are written, at once; the first call after a join counts as a
     * change. Cheap enough to run every second: no Redis work while nothing changes.
     */
    public Map<UUID, String> changes(
            Collection<? extends Player> players, int ttlSeconds, int afkSeconds) {
        Map<UUID, String> out = new HashMap<>();
        for (Player p : players) {
            String s = status(p, afkSeconds);
            if (!s.equals(sent.put(p.getUniqueId(), s))) {
                write(
                        p.getUniqueId(),
                        new Where(serverId, regionOf.apply(p), s, p.getName()),
                        ttlSeconds);
                out.put(p.getUniqueId(), s);
            }
        }
        return out;
    }

    private void write(UUID player, Where where, long ttlSeconds) {
        try {
            var _ =
                    redis.connection()
                            .async()
                            .set(KEY + player, where.encode(), SetArgs.Builder.ex(ttlSeconds))
                            .exceptionally(
                                    e -> {
                                        log.warn(
                                                "presence write failed: {}",
                                                String.valueOf(e.getMessage()));
                                        return null;
                                    });
        } catch (RuntimeException e) {
            log.warn("presence write failed: {}", String.valueOf(e.getMessage()));
        }
    }

    /** Shortens the entry of a player who left this server. */
    public void quit(UUID player) {
        lastActive.remove(player);
        forced.remove(player);
        sent.remove(player);
        try {
            var _ = redis.connection().async().expire(KEY + player, QUIT_TTL);
        } catch (RuntimeException e) {
            log.warn("presence expire failed: {}", String.valueOf(e.getMessage()));
        }
    }

    /** Whether the player already had an entry (true = a server move, not a network join). */
    public CompletableFuture<Boolean> present(UUID player) {
        return lookup(List.of(player)).thenApply(m -> m.containsKey(player));
    }

    /** Entries of these players; offline ones are missing. Completes off the main thread. */
    public CompletableFuture<Map<UUID, Where>> lookup(Collection<UUID> players) {
        if (players.isEmpty()) {
            return CompletableFuture.completedFuture(Map.of());
        }
        List<UUID> order = new ArrayList<>(players);
        String[] keys = order.stream().map(u -> KEY + u).toArray(String[]::new);
        try {
            return redis.connection()
                    .async()
                    .mget(keys)
                    .toCompletableFuture()
                    .thenApply(
                            values -> {
                                Map<UUID, Where> out = new HashMap<>();
                                for (int i = 0; i < values.size() && i < order.size(); i++) {
                                    KeyValue<String, String> kv = values.get(i);
                                    Where w = kv.hasValue() ? Where.decode(kv.getValue()) : null;
                                    if (w != null) {
                                        out.put(order.get(i), w);
                                    }
                                }
                                return out;
                            })
                    .exceptionally(
                            e -> {
                                log.warn(
                                        "presence lookup failed: {}",
                                        String.valueOf(e.getMessage()));
                                return Map.of();
                            });
        } catch (RuntimeException e) {
            return CompletableFuture.completedFuture(Map.of());
        }
    }

    public CompletableFuture<Optional<Where>> lookup(UUID player) {
        return lookup(List.of(player)).thenApply(m -> Optional.ofNullable(m.get(player)));
    }
}
