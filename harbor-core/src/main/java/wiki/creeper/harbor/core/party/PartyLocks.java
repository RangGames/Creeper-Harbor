package wiki.creeper.harbor.core.party;

import io.lettuce.core.ScriptOutputType;
import java.util.*;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.core.task.Tasks;

/** Publish busy transitions immediately. Only the owning server can refresh its short lease. */
final class PartyLocks {
    // Renew every five seconds with a fifteen-second lease (proposed values).
    private static final String SET =
            """
            local owner=redis.call('GET',KEYS[1])
            if owner=='owned:'..ARGV[1] or (not owner and redis.call('GET',KEYS[2])==ARGV[1]) then
              redis.call('SET',KEYS[2],ARGV[1],'EX',15)
            end
            return 1
            """;
    private static final String CLEAR =
            """
            if redis.call('GET',KEYS[2])==ARGV[1] then redis.call('DEL',KEYS[2]) end
            return 1
            """;
    private final Redis redis;
    private final String server;
    private final Set<UUID> published = new HashSet<>();
    private Predicate<UUID> locked = id -> false;
    private int ticks;

    PartyLocks(Redis redis, String server, Tasks tasks) {
        this.redis = redis;
        this.server = server;
        var _ = tasks.timer(1, 1, this::tick);
    }

    boolean busy(UUID id) {
        return locked.test(id);
    }

    void guard(Predicate<UUID> local) {
        locked = local;
    }

    private void tick() {
        boolean renew = ++ticks % 100 == 0;
        for (Player player : Bukkit.getOnlinePlayers()) {
            UUID id = player.getUniqueId();
            if (busy(id)) {
                if (published.add(id) || renew) send(id, true);
            } else if (published.remove(id)) send(id, false);
        }
        // Include disconnected fighters while the encounter is holding their seat.
        if (renew)
            for (UUID id : List.copyOf(published)) {
                if (Bukkit.getPlayer(id) == null) {
                    if (busy(id)) send(id, true);
                    else clear(id);
                }
            }
    }

    void clear(UUID id) {
        if (published.remove(id)) send(id, false);
    }

    private void send(UUID id, boolean busy) {
        try {
            var _ =
                    redis.connection()
                            .async()
                            .eval(
                                    busy ? SET : CLEAR,
                                    ScriptOutputType.INTEGER,
                                    new String[] {
                                        SessionLocks.KEY_PREFIX + id, PartyStore.BUSY + id
                                    },
                                    server);
        } catch (io.lettuce.core.RedisException ignored) {
            // Expiry and the next heartbeat repair this on reconnect.
        }
    }
}
