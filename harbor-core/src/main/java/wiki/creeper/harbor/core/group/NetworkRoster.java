package wiki.creeper.harbor.core.group;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Presence for completions and roster labels. No database calls in Brigadier. A departing server
 * cannot delete another server's new entry. Actual changes still check the owning session.
 */
public final class NetworkRoster implements Listener {
    public record Roster(List<PlayerRef> players, boolean discover) {}

    private static final Channel<Roster> ROSTER = new Channel<>("harbor:groups", Roster.class);

    private record Location(PlayerRef player, String server, long expires) {}

    private final HarborApi api;
    private final String server;
    private final Map<UUID, Location> players = new HashMap<>();
    private volatile Map<UUID, Location> published = Map.of();
    private final List<Runnable> listeners = new ArrayList<>();

    /** Main-thread notifications, only for actual location or visibility changes. */
    public void onChange(Runnable listener) {
        listeners.add(listener);
    }

    public NetworkRoster(HarborApi api, Tasks tasks) {
        this.api = api;
        server = api.infra().serverId();
        api.bus()
                .subscribe(
                        ROSTER,
                        env -> {
                            if (env.server().equals(server)) return;
                            tasks.main()
                                    .execute(
                                            () -> {
                                                update(
                                                        env.server(),
                                                        env.payload().players(),
                                                        System.currentTimeMillis());
                                                if (env.payload().discover()) send(null, false);
                                            });
                        });
        var _ = tasks.later(1, () -> send(null, true));
        // Renew every ten seconds and expire after three missed heartbeats (proposed values).
        var _ = tasks.timer(200, 200, () -> send(null, false));
    }

    private void update(String source, List<PlayerRef> snapshot, long now) {
        players.values().removeIf(loc -> loc.server().equals(source) || loc.expires() < now);
        for (PlayerRef ref : snapshot)
            players.put(ref.uuid(), new Location(ref, source, now + 30000));
        boolean changed =
                published.size() != players.size()
                        || snapshot.stream()
                                .anyMatch(
                                        ref -> {
                                            Location before = published.get(ref.uuid());
                                            return before == null
                                                    || !before.server().equals(source)
                                                    || !ref.name().equals(before.player().name());
                                        });
        published = Map.copyOf(players);
        if (changed) listeners.forEach(Runnable::run);
    }

    @SuppressWarnings("deprecation") // Standard vanish metadata used by existing plugins.
    private void send(@Nullable Player leaving, boolean discover) {
        var list =
                Bukkit.getOnlinePlayers().stream()
                        .filter(p -> !p.equals(leaving) && p.isOnline())
                        .filter(
                                p ->
                                        p.getMetadata("vanished").stream()
                                                .noneMatch(
                                                        org.bukkit.metadata.MetadataValue
                                                                ::asBoolean))
                        .map(p -> new PlayerRef(p.getUniqueId(), p.getName()))
                        .toList();
        update(server, list, System.currentTimeMillis());
        api.bus().publish(ROSTER, new Roster(list, discover));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void join(PlayerJoinEvent e) {
        send(null, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent e) {
        send(e.getPlayer(), false);
    }

    public Optional<PlayerRef> byName(String name) {
        return published.values().stream()
                .map(Location::player)
                .filter(r -> r.name().equalsIgnoreCase(name))
                .findFirst();
    }

    public Optional<String> name(UUID id) {
        return Optional.ofNullable(published.get(id)).map(l -> l.player().name());
    }

    public List<PlayerRef> online() {
        return published.values().stream().map(Location::player).toList();
    }

    public Optional<String> backend(UUID id) {
        return Optional.ofNullable(published.get(id)).map(Location::server);
    }

    public Component location(UUID id) {
        Location where = published.get(id);
        if (where == null) return api.messages().get("group.offline");
        String key = "group.servers." + where.server();
        return api.messages().has(key)
                ? api.messages().get(key)
                : api.messages().get("group.other", Placeholder.unparsed("server", where.server()));
    }
}
