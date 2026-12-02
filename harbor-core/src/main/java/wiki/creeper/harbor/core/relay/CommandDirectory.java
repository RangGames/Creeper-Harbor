package wiki.creeper.harbor.core.relay;

import java.time.Duration;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.util.Json;

/**
 * Network command directory (proposed): every backend publishes the command labels it knows to the
 * Redis hash harbor:commands (field = server ID) at startup and periodically; each server keeps an
 * immutable label → roles index of the other servers' entries. Used by {@link CommandRelay} to tell
 * "a command of another server" from a typo. Blocking methods; call them on virtual threads.
 */
final class CommandDirectory {

    static final String KEY = "harbor:commands";

    /** Entries older than this are ignored (a server that is gone for good). */
    private static final Duration MAX_AGE = Duration.ofDays(7);

    /** One server's published labels. */
    record Published(String server, String role, long at, List<String> labels) {}

    private final Redis redis;
    private final String serverId;
    private final Logger log;
    private volatile Map<String, Set<ServerRole>> index = Map.of();

    CommandDirectory(Redis redis, String serverId, Logger log) {
        this.redis = redis;
        this.serverId = serverId;
        this.log = log;
    }

    /** Writes this server's labels (blocking). */
    void publish(ServerRole role, Set<String> labels) {
        Published entry =
                new Published(
                        serverId,
                        role.key(),
                        System.currentTimeMillis(),
                        List.copyOf(new TreeSet<>(labels)));
        redis.sync().hset(KEY, serverId, Json.GSON.toJson(entry));
    }

    /** Re-reads every other server's labels (blocking). Failures keep the last index. */
    void refresh() {
        Map<String, String> raw;
        try {
            raw = redis.sync().hgetall(KEY);
        } catch (RuntimeException e) {
            log.warn("명령 목록을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
            return;
        }
        long oldest = System.currentTimeMillis() - MAX_AGE.toMillis();
        Map<String, Set<ServerRole>> next = new HashMap<>();
        for (Map.Entry<String, String> e : raw.entrySet()) {
            if (e.getKey().equals(serverId)) {
                continue;
            }
            Published p;
            try {
                p = Json.GSON.fromJson(e.getValue(), Published.class);
            } catch (RuntimeException ex) {
                continue;
            }
            if (p == null || p.labels() == null || p.at() < oldest) {
                continue;
            }
            ServerRole role = role(p.role());
            if (role == null) {
                continue;
            }
            for (String label : p.labels()) {
                next.computeIfAbsent(normalize(label), k -> EnumSet.noneOf(ServerRole.class))
                        .add(role);
            }
        }
        Map<String, Set<ServerRole>> frozen = new HashMap<>();
        next.forEach((k, v) -> frozen.put(k, Set.copyOf(v)));
        index = Map.copyOf(frozen);
    }

    /** Roles of other servers that know this label (empty if none). */
    Set<ServerRole> roles(String label) {
        return index.getOrDefault(normalize(label), Set.of());
    }

    static String normalize(String label) {
        return label.toLowerCase(Locale.ROOT);
    }

    private static @Nullable ServerRole role(@Nullable String key) {
        if (key == null) {
            return null;
        }
        for (ServerRole r : ServerRole.values()) {
            if (r.key().equals(key)) {
                return r;
            }
        }
        return null;
    }

    /**
     * Labels worth publishing: plain labels only (namespaced copies like plugin:cmd are dropped).
     */
    static Set<String> plainLabels(Iterable<String> known) {
        Set<String> out = new TreeSet<>();
        for (String label : known) {
            if (!label.isEmpty() && label.indexOf(':') < 0 && label.indexOf(' ') < 0) {
                out.add(label);
            }
        }
        return out;
    }
}
