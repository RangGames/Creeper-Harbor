package wiki.creeper.harbor.boss.party;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntSupplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.event.NetworkJoinEvent;
import wiki.creeper.harbor.core.api.event.NetworkQuitEvent;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Shares parties between Boss servers over Redis (proposed, planning tab 18 7장 option A).
 *
 * <ul>
 *   <li>Every local change publishes the whole party on {@code harbor:party}; others apply it when
 *       newer ({@link PartyManager#applyRemote}). Invites and the chat notices to members on other
 *       servers go the same way.
 *   <li>Copies are kept in the Redis hash {@code harbor:parties} so a server that starts later
 *       loads the parties already formed. Copies not refreshed for {@link #STALE} are dropped.
 *   <li>A member who leaves a server stays in the party while their session lock ({@code
 *       harbor:lock:<uuid>}) exists, i.e. while they are on another server or moving. After the
 *       seat hold time with no lock they are removed, the same as the old single-server rule.
 * </ul>
 *
 * Main thread except the Redis calls, which run on virtual threads.
 */
public final class PartySync implements PartyManager.Replicator, Listener {

    private static final String CHANNEL = "harbor:party";

    /** Redis hash of the party copies (proposed). */
    private static final String STORE = "harbor:parties";

    /** Copies older than this are treated as left over from a crash (proposed value). */
    private static final Duration STALE = Duration.ofHours(12);

    /** How often copies of parties with a member here are refreshed (ticks, proposed value). */
    private static final long REFRESH_TICKS = 20L * 60 * 5;

    /** A party sent to the other servers (also the stored copy). */
    public record PartyState(PartyManager.Shared party, long updatedAt) {}

    public record PartyGone(PartyManager.Removed party) {}

    public record PartyInvite(
            UUID target, UUID party, UUID from, String fromName, long expiresAt) {}

    /** A chat notice for members who are on another server. */
    public record PartyNotice(List<UUID> to, String key, String player) {}

    static final Channel<PartyState> STATES = new Channel<>(CHANNEL, PartyState.class);
    static final Channel<PartyGone> GONE = new Channel<>(CHANNEL, PartyGone.class);

    public record PartyDecline(UUID player, UUID from, long expiry) {}

    static final Channel<PartyDecline> DECLINES = new Channel<>(CHANNEL, PartyDecline.class);
    static final Channel<PartyInvite> INVITES = new Channel<>(CHANNEL, PartyInvite.class);
    static final Channel<PartyNotice> NOTICES = new Channel<>(CHANNEL, PartyNotice.class);

    /** Names of players seen on any server (for notices and /파티 on other servers). */
    private static final Map<UUID, String> NAMES = new ConcurrentHashMap<>();

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final PartyManager parties;
    private final IntSupplier holdTicks;
    private final Absences absences = new Absences();

    /** The latest quit owns the only valid timeout, including while its Redis read is in flight. */
    static final class Absences {
        static final class Ticket {}

        private final Map<UUID, Ticket> pending = new HashMap<>();

        Ticket left(UUID id) {
            Ticket ticket = new Ticket();
            pending.put(id, ticket);
            return ticket;
        }

        void joined(UUID id) {
            pending.remove(id);
        }

        boolean current(UUID id, Ticket ticket) {
            return pending.get(id) == ticket;
        }

        boolean finish(UUID id, Ticket ticket) {
            return pending.remove(id, ticket);
        }
    }

    private final String serverId;

    /**
     * @param holdTicks seat hold time after a quit (balance.yml boss slot hold)
     */
    public PartySync(
            HarborApi api, Tasks tasks, Logger log, PartyManager parties, IntSupplier holdTicks) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.parties = parties;
        this.holdTicks = holdTicks;
        this.serverId = api.infra().serverId();
    }

    /** Player name for notices (short UUID if never seen). */
    public static String name(UUID uuid) {
        String known = NAMES.get(uuid);
        if (known != null) {
            return known;
        }
        String n = Bukkit.getOfflinePlayer(uuid).getName();
        return n == null ? uuid.toString().substring(0, 8) : n;
    }

    /** UUID of a player name seen on any server (case ignored). */
    public static Optional<UUID> byName(String name) {
        Player local = Bukkit.getPlayerExact(name);
        if (local != null) {
            return Optional.of(local.getUniqueId());
        }
        for (Map.Entry<UUID, String> e : NAMES.entrySet()) {
            if (e.getValue().equalsIgnoreCase(name)) {
                return Optional.of(e.getKey());
            }
        }
        return Optional.empty();
    }

    public void start() {
        parties.replicate(serverId, this);
        for (Player p : Bukkit.getOnlinePlayers()) {
            NAMES.put(p.getUniqueId(), p.getName());
        }
        api.bus()
                .subscribe(
                        STATES,
                        env -> {
                            if (!env.server().equals(serverId)) {
                                tasks.sync(() -> receive(env.payload()));
                            }
                        });
        api.bus()
                .subscribe(
                        GONE,
                        env -> {
                            if (!env.server().equals(serverId)) {
                                tasks.sync(
                                        () ->
                                                parties.applyRemoved(
                                                        env.payload().party(),
                                                        System.currentTimeMillis()));
                            }
                        });
        api.bus()
                .subscribe(
                        DECLINES,
                        env -> {
                            PartyDecline d = env.payload();
                            tasks.sync(() -> parties.declined(d.player(), d.from(), d.expiry()));
                        });
        api.bus()
                .subscribe(
                        INVITES,
                        env -> {
                            if (!env.server().equals(serverId)) {
                                PartyInvite i = env.payload();
                                NAMES.put(i.from(), i.fromName());
                                tasks.sync(
                                        () ->
                                                parties.applyInvite(
                                                        i.target(),
                                                        i.party(),
                                                        i.from(),
                                                        i.expiresAt()));
                            }
                        });
        api.bus()
                .subscribe(
                        NOTICES,
                        env -> {
                            if (!env.server().equals(serverId)) {
                                tasks.sync(() -> deliver(env.payload()));
                            }
                        });
        load();
        var _ = tasks.timer(REFRESH_TICKS, REFRESH_TICKS, this::refresh);
    }

    // ------------------------------------------------------------------ Replicator

    @Override
    public void changed(UUID party) {
        Optional<PartyManager.Shared> shared = parties.shared(party);
        if (shared.isPresent()) {
            PartyState state = new PartyState(named(shared.get()), System.currentTimeMillis());
            api.bus().publish(STATES, state);
            store(party, state);
            return;
        }
        parties.removed(party)
                .ifPresent(
                        removed -> {
                            api.bus().publish(GONE, new PartyGone(removed));
                            var _ =
                                    tasks.async(
                                            () -> api.redis().sync().hdel(STORE, party.toString()));
                        });
    }

    @Override
    public void invited(UUID target, UUID party, UUID from, long expiresAt) {
        api.bus().publish(INVITES, new PartyInvite(target, party, from, name(from), expiresAt));
    }

    // ------------------------------------------------------------------ Notices

    /** Sends a notice to the players wherever they are (here directly, elsewhere over Redis). */
    public void notify(List<UUID> to, String key, String player) {
        List<UUID> elsewhere = new ArrayList<>();
        for (UUID u : to) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                api.messages().send(p, key, Placeholder.unparsed("player", player));
            } else {
                elsewhere.add(u);
            }
        }
        if (!elsewhere.isEmpty()) {
            api.bus().publish(NOTICES, new PartyNotice(elsewhere, key, player));
        }
    }

    private void deliver(PartyNotice notice) {
        for (UUID u : notice.to()) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                api.messages()
                        .send(p, notice.key(), Placeholder.unparsed("player", notice.player()));
            }
        }
    }

    // ------------------------------------------------------------------ Lookup

    /**
     * Finds a player online anywhere in the network by name: this server, names seen on other
     * servers, then the players table. Online = their session lock exists. Completes on the main
     * thread.
     */
    public void decline(UUID player, UUID from) {
        long expiry = parties.decline(player, from);
        if (expiry >= 0) api.bus().publish(DECLINES, new PartyDecline(player, from, expiry));
    }

    /**
     * Run contact checks off the server thread, then revalidate the invitation on the main thread.
     */
    public CompletableFuture<Boolean> contact(UUID a, UUID b) {
        return api.database()
                .async(
                        c -> {
                            try (var ps =
                                    c.prepareStatement(
                                            "SELECT 1 FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?) LIMIT 1")) {
                                ps.setObject(1, a);
                                ps.setObject(2, b);
                                ps.setObject(3, b);
                                ps.setObject(4, a);
                                try (var rows = ps.executeQuery()) {
                                    return !rows.next();
                                }
                            }
                        })
                .exceptionally(
                        error -> {
                            log.warn("Party contact check failed", error);
                            return false;
                        })
                .thenApplyAsync(ok -> ok, tasks.main());
    }

    public CompletableFuture<Optional<UUID>> findOnline(String name) {
        Player local = Bukkit.getPlayerExact(name);
        if (local != null) {
            return CompletableFuture.completedFuture(Optional.of(local.getUniqueId()));
        }
        Optional<UUID> seen = byName(name);
        return CompletableFuture.supplyAsync(
                        () -> {
                            UUID uuid = seen.orElseGet(() -> lookup(name));
                            if (uuid == null) {
                                return Optional.<UUID>empty();
                            }
                            boolean online =
                                    api.redis().sync().exists(SessionLocks.KEY_PREFIX + uuid) > 0;
                            return online ? Optional.of(uuid) : Optional.<UUID>empty();
                        },
                        tasks.virtual())
                .exceptionally(
                        e -> {
                            log.warn("파티 대상 찾기 실패 ({}): {}", name, String.valueOf(e.getMessage()));
                            return Optional.empty();
                        })
                .thenApplyAsync(r -> r, tasks.main());
    }

    private @Nullable UUID lookup(String name) {
        try {
            Optional<UUID> found =
                    api.database()
                            .tx(
                                    c -> {
                                        try (var ps =
                                                c.prepareStatement(
                                                        "SELECT uuid, name FROM players WHERE name = ?"
                                                                + " ORDER BY last_join DESC LIMIT 1")) {
                                            ps.setString(1, name);
                                            try (var rs = ps.executeQuery()) {
                                                if (!rs.next()) {
                                                    return Optional.<UUID>empty();
                                                }
                                                UUID uuid = UUID.fromString(rs.getString(1));
                                                NAMES.put(uuid, rs.getString(2));
                                                return Optional.of(uuid);
                                            }
                                        }
                                    });
            return found.orElse(null);
        } catch (java.sql.SQLException e) {
            log.warn("파티 대상 이름 조회 실패 ({}): {}", name, String.valueOf(e.getMessage()));
            return null;
        }
    }

    // ------------------------------------------------------------------ Leaving

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        absences.joined(event.getPlayer().getUniqueId());
        NAMES.put(event.getPlayer().getUniqueId(), event.getPlayer().getName());
    }

    @EventHandler
    public void onNetworkJoin(NetworkJoinEvent event) {
        absences.joined(event.player());
        NAMES.put(event.player(), event.name());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        checkGoneLater(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void onNetworkQuit(NetworkQuitEvent event) {
        checkGoneLater(event.player());
    }

    /** A server switch fires a local quit before a later, unrelated network disconnect. */
    private void checkGoneLater(UUID uuid) {
        var ticket = absences.left(uuid);
        var _ =
                tasks.later(
                        holdTicks.getAsInt() + 20L,
                        () -> {
                            if (!absences.current(uuid, ticket)) return;
                            if (Bukkit.getPlayer(uuid) != null || parties.partyOf(uuid).isEmpty()) {
                                absences.finish(uuid, ticket);
                                return;
                            }
                            var _ =
                                    tasks.supplyAsync(() -> onNetwork(uuid))
                                            .whenCompleteAsync(
                                                    (online, error) -> {
                                                        if (!absences.finish(uuid, ticket)) return;
                                                        if (error == null
                                                                && Boolean.FALSE.equals(online)
                                                                && Bukkit.getPlayer(uuid) == null)
                                                            parties.dropOffline(uuid);
                                                    },
                                                    tasks.main());
                        });
    }

    /** True while the player holds a session lock somewhere (true if Redis cannot be asked). */
    private boolean onNetwork(UUID uuid) {
        try {
            return api.redis().sync().exists(SessionLocks.KEY_PREFIX + uuid) > 0;
        } catch (RuntimeException e) {
            log.warn("파티 접속 확인 실패 ({}): {}", uuid, String.valueOf(e.getMessage()));
            return true;
        }
    }

    // ------------------------------------------------------------------ Store

    private void receive(PartyState state) {
        for (PartyManager.SharedMember m : state.party().members()) {
            String n = m.name();
            if (n != null) {
                NAMES.put(m.player(), n);
            }
        }
        parties.applyRemote(state.party());
    }

    private PartyManager.Shared named(PartyManager.Shared s) {
        List<PartyManager.SharedMember> list = new ArrayList<>();
        for (PartyManager.SharedMember m : s.members()) {
            list.add(new PartyManager.SharedMember(m.player(), m.role(), name(m.player())));
        }
        return new PartyManager.Shared(s.id(), s.version(), s.writer(), s.leader(), list);
    }

    private void store(UUID party, PartyState state) {
        String json = Json.GSON.toJson(state);
        var _ = tasks.async(() -> api.redis().sync().hset(STORE, party.toString(), json));
    }

    /** Loads the copies already in Redis (startup). */
    private void load() {
        tasks.supplyAsync(
                        () -> {
                            Map<String, String> all = api.redis().sync().hgetall(STORE);
                            long cutoff = System.currentTimeMillis() - STALE.toMillis();
                            List<PartyState> fresh = new ArrayList<>();
                            List<String> stale = new ArrayList<>();
                            for (Map.Entry<String, String> e : all.entrySet()) {
                                PartyState s = parse(e.getValue());
                                if (s == null || s.updatedAt() < cutoff) {
                                    stale.add(e.getKey());
                                } else {
                                    fresh.add(s);
                                }
                            }
                            if (!stale.isEmpty()) {
                                api.redis().sync().hdel(STORE, stale.toArray(String[]::new));
                            }
                            return fresh;
                        })
                .thenAcceptAsync(
                        list -> {
                            list.forEach(this::receive);
                            if (!list.isEmpty()) {
                                log.info("파티 {}개를 다른 서버에서 불러왔습니다", list.size());
                            }
                        },
                        tasks.main())
                .exceptionally(
                        e -> {
                            log.warn("파티 불러오기 실패: {}", String.valueOf(e.getMessage()));
                            return null;
                        });
    }

    private @Nullable PartyState parse(String json) {
        try {
            return Json.GSON.fromJson(json, PartyState.class);
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Refreshes the stored copies of parties that have a member on this server. */
    private void refresh() {
        Map<UUID, PartyState> out = new HashMap<>();
        long now = System.currentTimeMillis();
        for (UUID id : parties.partiesWith(u -> Bukkit.getPlayer(u) != null)) {
            parties.shared(id).ifPresent(s -> out.put(id, new PartyState(named(s), now)));
        }
        out.forEach(this::store);
    }
}
