package wiki.creeper.harbor.core.relay;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.proxy.ProxyMessages.ServerHeartbeat;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.util.Json;

/**
 * Network command directory (proposed): every backend publishes the command labels it knows to the
 * Redis hash harbor:commands (field = server ID) at startup and periodically; each server keeps an
 * immutable label → sources index of the other servers' entries. Used by {@link CommandRelay} to
 * tell "a command of another server" from a typo. Blocking methods; call them on virtual threads.
 */
final class CommandDirectory {

    static final String KEY = "harbor:commands";

    record Source(String server, ServerRole role, long at) {}

    /** One server's published labels. */
    record Published(String server, String role, long at, List<String> labels) {}

    /** Same 15 second cutoff as the proxy. A published command is not proof of liveness. */
    record Presence(String role, long receivedAt, boolean accepting) {
        boolean active(String expected, long now) {
            return accepting
                    && role.equals(expected)
                    && receivedAt <= now
                    && now - receivedAt < 15_000L;
        }
    }

    private final Map<String, Presence> servers = new ConcurrentHashMap<>();
    private final Redis redis;
    private final String serverId;
    private final String lobbyId;
    private final Logger log;
    private volatile Map<String, List<Source>> index = Map.of();

    CommandDirectory(Redis redis, String serverId, String lobbyId, Logger log) {
        this.redis = redis;
        this.serverId = serverId;
        this.lobbyId = lobbyId;
        this.log = log;
    }

    /** Returns true when a live backend first appears or starts accepting again. */
    boolean heartbeat(String origin, ServerHeartbeat beat, long now) {
        if (serverId.equals(origin) || !origin.equals(beat.serverId()) || role(beat.role()) == null)
            return false;
        var previous = servers.put(origin, new Presence(beat.role(), now, beat.accepting()));
        return beat.accepting() && (previous == null || !previous.active(beat.role(), now));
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
    boolean refresh() {
        Map<String, String> raw;
        try {
            raw = redis.sync().hgetall(KEY);
        } catch (RuntimeException e) {
            log.warn("명령 목록을 읽지 못했습니다: {}", String.valueOf(e.getMessage()));
            return false;
        }
        Map<String, List<Source>> next = new HashMap<>();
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
            if (p == null || p.labels() == null || !e.getKey().equals(p.server())) {
                continue;
            }
            ServerRole role = role(p.role());
            if (role == null || (role == ServerRole.LOBBY && !lobbyId.equals(p.server()))) {
                continue;
            }
            Source source = new Source(p.server(), role, p.at());
            for (String label : p.labels()) {
                if (label != null) {
                    next.computeIfAbsent(normalize(label), k -> new ArrayList<>()).add(source);
                }
            }
        }
        next.replaceAll((label, sources) -> List.copyOf(sources));
        index = Map.copyOf(next);
        return true;
    }

    boolean listed(String label, ServerRole target, Balance balance) {
        return index.getOrDefault(normalize(label), List.of()).stream()
                .anyMatch(source -> eligible(source, target, balance));
    }

    boolean knowsDock(String destination, Balance balance, String label) {
        long now = System.currentTimeMillis();
        Presence beat = servers.get(destination);
        return beat != null
                && beat.active(ServerRole.MAIN.key(), now)
                && dockSource(index.getOrDefault("부두", List.of()), destination, balance, now)
                && (label.equals("부두")
                        || dockSource(
                                index.getOrDefault(label, List.of()), destination, balance, now));
    }

    static boolean dockSource(List<Source> sources, String destination, Balance balance, long now) {
        long oldest = now - 2 * intervalMillis(balance);
        return sources.stream()
                .anyMatch(
                        s ->
                                s.role() == ServerRole.MAIN
                                        && destination.equals(s.server())
                                        && s.at() >= oldest
                                        && s.at() <= now);
    }

    boolean knows(String label, ServerRole target, Balance balance) {
        long now = System.currentTimeMillis();
        return matches(
                index.getOrDefault(normalize(label), List.of()),
                target,
                balance,
                now,
                source -> {
                    Presence presence = servers.get(source.server());
                    return presence != null && presence.active(target.key(), now);
                });
    }

    // Check freshness at lookup time so Redis outages cannot keep old commands alive.
    static boolean matches(List<Source> sources, ServerRole target, Balance balance, long now) {
        return matches(sources, target, balance, now, ignored -> true);
    }

    static long intervalMillis(Balance balance) {
        return Math.max(30, balance.integer("command_relay.refresh_s", 300)) * 1000L;
    }

    static boolean matches(
            List<Source> sources,
            ServerRole target,
            Balance balance,
            long now,
            Predicate<Source> active) {
        long oldest = now - 2 * intervalMillis(balance);
        for (Source source : sources) {
            if (source.at() < oldest || source.at() > now) continue;
            if (eligible(source, target, balance) && active.test(source)) return true;
        }
        return false;
    }

    private static boolean eligible(Source source, ServerRole target, Balance balance) {
        if (source.role() != target) return false;
        return switch (target) {
            case LOBBY -> true;
            case MAIN -> mainDestination(source.server(), balance);
            default -> false;
        };
    }

    // Island servers share the MAIN role but are not departure destinations.
    static boolean mainDestination(String server, Balance balance) {
        for (String id : balance.string("command_relay.main_servers").orElse("").split(",", -1)) {
            if (!id.isBlank() && server.equals(id.strip())) return true;
        }
        return false;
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
