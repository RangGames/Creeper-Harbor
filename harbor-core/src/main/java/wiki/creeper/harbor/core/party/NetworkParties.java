package wiki.creeper.harbor.core.party;

import static wiki.creeper.harbor.core.party.PartyChange.Kind.*;

import java.util.*;
import java.util.concurrent.*;
import java.util.function.Predicate;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.player.*;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.api.event.NetworkJoinEvent;
import wiki.creeper.harbor.core.api.event.NetworkQuitEvent;
import wiki.creeper.harbor.core.group.*;
import wiki.creeper.harbor.core.task.Tasks;

/** One local projection per backend. All authoritative writes are serialized by PartyStore. */
public final class NetworkParties implements PartyNetwork, Listener {
    private final PartyManager view;
    private final PartyStore store;
    private final PartyLocks locks;
    private final NetworkRoster roster;
    private final PartyNotices notices;
    final DepartureBoard board;
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final GroupQueue queue;
    private final Map<UUID, String> known = new HashMap<>();
    private final Map<UUID, Long> absentSince = new HashMap<>();
    private long updates;
    private boolean loaded;
    private boolean scanning;

    public NetworkParties(
            HarborApi api, Tasks tasks, NetworkRoster roster, GroupQueue queue, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.roster = roster;
        this.queue = queue;
        this.log = log;
        locks = new PartyLocks(api.redis(), api.infra().serverId(), tasks);
        view = new PartyManager(locks::busy);
        store = new PartyStore(api.redis().sync(), api.infra().serverId());
        notices = new PartyNotices(api, this);
        board = new DepartureBoard(api, roster, this, tasks, queue, notices, log);
        api.bus()
                .subscribe(
                        PartyStore.CHANGES,
                        env ->
                                tasks.main()
                                        .execute(
                                                () -> {
                                                    receive(env.payload());
                                                    notices.notifyOthers(env.payload());
                                                }));
        reload();
        var _ = tasks.timer(100, 600, this::reload);
        var _ = tasks.timer(20, 20, this::maintain);
        new PartyWaypoints(api, tasks, view).start();
    }

    public PartyCommands commands(java.util.function.BiConsumer<Player, String> chat) {
        return commandsWithAudience((player, text, _) -> chat.accept(player, text));
    }

    public PartyCommands commandsWithAudience(PartyCommands.Chat chat) {
        return new PartyCommands(api, this, roster, notices, queue, chat);
    }

    private void receive(PartyStore.Commit commit) {
        updates++;
        board.rosterChanged();
        commit.delta().apply(view);
        var op = commit.change();
        known.put(op.actor(), op.name());
        known.put(op.target(), op.targetName());
        commit.delta().rooms().forEach(this::remember);
    }

    private void remember(PartyRoom room) {
        room.offers()
                .forEach(
                        (guest, invite) -> {
                            String name = invite.guestName();
                            if (name != null) known.put(guest, name);
                        });
        for (var m : room.party().members()) {
            String name = m.name();
            if (name != null) known.put(m.player(), name);
        }
    }

    /** Repair missed subscriptions after a reconnect without removing newer local changes. */
    private void reload() {
        if (scanning) return;
        scanning = true;
        long expected = updates;
        var _ =
                tasks.supplyAsync(
                                () ->
                                        store.load(
                                                id ->
                                                        log.warn(
                                                                "Skipping malformed party snapshot {}",
                                                                id)))
                        .whenCompleteAsync(
                                (rooms, error) -> {
                                    scanning = false;
                                    if (error != null) {
                                        log.warn("Could not refresh network parties", error);
                                        return;
                                    }
                                    if (expected == updates)
                                        view.retain(
                                                rooms.stream()
                                                        .map(PartyRoom::id)
                                                        .collect(
                                                                java.util.stream.Collectors
                                                                        .toSet()));
                                    for (var r : rooms) {
                                        if (r.apply(view)) remember(r);
                                    }
                                    loaded = true;
                                },
                                tasks.main());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void joined(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        absentSince.remove(id);
        board.arrived(p);
        known.put(id, p.getName());
        long expected = updates;
        var _ =
                tasks.supplyAsync(() -> Optional.ofNullable(store.room(id)))
                        .thenAcceptAsync(
                                found -> {
                                    if (!p.isOnline()) return;
                                    if (expected == updates)
                                        found.ifPresent(
                                                r -> {
                                                    r.apply(view);
                                                    remember(r);
                                                });
                                    invitation(id).ifPresent(i -> notices.invitation(p, i));
                                },
                                tasks.main())
                        .exceptionally(
                                e -> {
                                    log.warn("Party arrival refresh failed", e);
                                    return null;
                                });
    }

    private long holdMillis() {
        return 1000L * Math.max(1, balance().integer("boss.leave.slot_hold_seconds", 60));
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void hold(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        if (view.partyOf(id).isEmpty()) return;
        // Put the new grace period in Redis before the old session is released. An earlier
        // timeout on a different backend must not evict a player who reconnected and quit again.
        long grace = holdMillis();
        absentSince.put(id, System.currentTimeMillis());
        var _ =
                api.redis()
                        .connection()
                        .async()
                        .set(PartyStore.HOLD + id, "1", io.lettuce.core.SetArgs.Builder.px(grace))
                        .exceptionally(
                                error -> {
                                    log.warn("Could not extend the party seat hold", error);
                                    return null;
                                });
    }

    @EventHandler
    public void connected(NetworkJoinEvent event) {
        absentSince.remove(event.player());
        if (view.partyOf(event.player()).isPresent()) known.put(event.player(), event.name());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void quit(PlayerQuitEvent event) {
        var id = event.getPlayer().getUniqueId();
        notices.quit(id);
        board.quit(id);
        if (!locks.busy(id)) locks.clear(id);
    }

    @EventHandler
    public void disconnected(NetworkQuitEvent event) {
        if (view.partyOf(event.player()).isPresent())
            absentSince.put(event.player(), System.currentTimeMillis());
    }

    private void maintain() {
        long now = System.currentTimeMillis();
        view.purgeInvites(now);
        long grace = holdMillis();
        for (UUID id : view.seats()) {
            if (Bukkit.getPlayer(id) != null || roster.name(id).isPresent()) {
                absentSince.remove(id);
            } else if (now - absentSince.computeIfAbsent(id, u -> now) >= grace) {
                // Another backend may also run cleanup. Redis checks the exact party and
                // session again, including in-progress transfers and disconnected encounters.
                // A busy seat or a grace marker from the new backend can still be active.
                absentSince.put(id, now - grace + Math.min(grace, 2000));
                String token = view.partyOf(id).orElseThrow().id().toString();
                var drop = new PartyChange(DROP, id, name(id), id, name(id), null, token);
                var _ =
                        submit(drop)
                                .exceptionally(
                                        e -> {
                                            log.warn("Party seat cleanup failed", e);
                                            return null;
                                        });
            }
        }
        absentSince.keySet().retainAll(view.seats());
        known.keySet().removeIf(id -> !view.seats().contains(id) && !view.guests().contains(id));
    }

    Balance balance() {
        return api.content().snapshot().single(Balance.TYPE);
    }

    Optional<PartyManager.Invite> invitation(UUID id) {
        return view.invitation(id, System.currentTimeMillis());
    }

    Map<UUID, PartyManager.Invite> sent(UUID leader) {
        return view.sent(leader);
    }

    /**
     * A command may arrive in the tick between a remote commit and its notification. Resolve names,
     * permissions and invitation tokens against one committed room. Never replace a newer live
     * projection with this command's read. Completions stay local and nonblocking.
     */
    CompletableFuture<?> command(
            Player p,
            boolean read,
            java.util.function.Function<PartyManager, CompletableFuture<?>> action) {
        if (!read) return action.apply(view);
        if (!loaded) {
            api.messages().send(p, "boss.party.loading");
            return CompletableFuture.completedFuture(null);
        }
        UUID id = p.getUniqueId();
        long expected = updates;
        return tasks.supplyAsync(() -> Optional.ofNullable(store.room(id)))
                .thenComposeAsync(
                        found -> {
                            if (!p.isOnline()) return CompletableFuture.completedFuture(null);
                            if (api.players().frozen(id)) {
                                api.messages().send(p, "group.moving");
                                return CompletableFuture.completedFuture(null);
                            }
                            PartyManager state = new PartyManager(u -> false);
                            found.ifPresent(
                                    room -> {
                                        room.apply(state);
                                        if (expected == updates) remember(room);
                                    });
                            return action.apply(state).thenApply(v -> (Void) null);
                        },
                        tasks.main());
    }

    @Override
    public String name(UUID id) {
        return roster.name(id)
                .orElseGet(() -> known.getOrDefault(id, id.toString().substring(0, 8)));
    }

    @Override
    public Optional<Party> partyOf(UUID id) {
        return view.partyOf(id);
    }

    @Override
    public Optional<Role> combatRole(UUID id) {
        return view.roleOf(id);
    }

    @Override
    public Optional<UUID> pendingInvite(UUID player) {
        return invitation(player).map(PartyManager.Invite::from);
    }

    @Override
    public void combatGuard(Predicate<UUID> guard) {
        locks.guard(guard);
    }

    @Override
    public boolean busy(UUID id) {
        return locks.busy(id);
    }

    PartyChange change(PartyChange.Kind kind, UUID actor, UUID target) {
        return new PartyChange(kind, actor, name(actor), target, name(target), null, "");
    }

    boolean allowed(UUID a, UUID b) {
        try {
            return api.database().tx(c -> GroupContact.allowed(c, a, b));
        } catch (java.sql.SQLException ex) {
            throw new CompletionException(ex);
        }
    }

    CompletableFuture<PartyStore.Outcome> submit(PartyChange op) {
        return submit(op, null);
    }

    CompletableFuture<PartyStore.Outcome> submit(
            PartyChange op, @Nullable PartySelection selection) {
        if (!loaded) return CompletableFuture.completedFuture(PartyStore.Outcome.error("loading"));
        if (op.kind() != DROP && api.players().frozen(op.actor()))
            return CompletableFuture.completedFuture(PartyStore.Outcome.error("moving"));
        if (op.kind() != DECLINE
                && op.kind() != CANCEL
                && (view.membersOf(op.actor()).stream().anyMatch(locks::busy)
                        || view.membersOf(op.target()).stream().anyMatch(locks::busy)))
            return CompletableFuture.completedFuture(
                    new PartyStore.Outcome(Result.BUSY, null, null));
        long ttl = 1000L * Math.max(1, balance().integer("boss.party.invite_seconds", 60));
        var future =
                tasks.supplyAsync(
                                () -> {
                                    if (op.kind() == INVITE && op.actor().equals(op.target()))
                                        return new PartyStore.Outcome(Result.SELF, null, null);
                                    if (op.needsContact() && !allowed(op.actor(), op.target()))
                                        return PartyStore.Outcome.error("contact_denied");
                                    return store.change(op, ttl, selection);
                                })
                        .thenApplyAsync(
                                outcome -> {
                                    PartyStore.Commit commit = outcome.commit();
                                    if (commit != null) receive(commit);
                                    return outcome;
                                },
                                tasks.main());
        if (op.kind() != DROP) api.players().holdSession(op.actor(), future);
        return future;
    }

    /** Recipient list must come from the committed room, even just after a server change. */
    public void chat(Player p, java.util.function.Consumer<List<UUID>> send) {
        chat(p, null, send);
    }

    public void chat(
            Player p, @Nullable Party expected, java.util.function.Consumer<List<UUID>> send) {
        UUID id = p.getUniqueId();
        queue.run(
                p,
                () ->
                        tasks.supplyAsync(() -> store.chat(id, expected))
                                .thenCompose(
                                        members ->
                                                members.size() < 2
                                                        ? CompletableFuture.completedFuture(members)
                                                        : api.database()
                                                                .async(
                                                                        c ->
                                                                                GroupContact
                                                                                        .audience(
                                                                                                c,
                                                                                                id,
                                                                                                members)))
                                .thenAcceptAsync(
                                        members -> {
                                            if (!p.isOnline() || api.players().frozen(id)) return;
                                            if (members.size() < 2)
                                                api.messages()
                                                        .send(
                                                                p,
                                                                expected != null
                                                                                && members.isEmpty()
                                                                        ? "party_menu.chat_changed"
                                                                        : "boss.party.chat_alone");
                                            else send.accept(members);
                                        },
                                        tasks.main()));
    }

    @Override
    public CompletableFuture<Result> inviteAsync(UUID leader, UUID target) {
        return submit(change(INVITE, leader, target)).thenApply(PartyStore.Outcome::result);
    }

    @Override
    public CompletableFuture<Result> joinExpedition(UUID guest, UUID leader) {
        return submit(change(EXPEDITION, guest, leader)).thenApply(PartyStore.Outcome::result);
    }

    // The original synchronous plugin API returns admission to the local queue. Game commands
    // and gameplay needing a confirmed result use the asynchronous methods above.
    private Result legacy(PartyChange op) {
        Player p = Bukkit.getPlayer(op.actor());
        if (p == null || !loaded || api.players().frozen(op.actor())) return Result.BUSY;
        PartyManager preview = new PartyManager(locks::busy);
        for (UUID id :
                view.partiesWith(
                        u ->
                                u.equals(op.actor())
                                        || u.equals(op.target())
                                        || view.inviter(op.actor(), System.currentTimeMillis())
                                                .filter(u::equals)
                                                .isPresent()
                                        || view.inviter(op.target(), System.currentTimeMillis())
                                                .filter(u::equals)
                                                .isPresent())) {
            preview.applyRemote(view.shared(id).orElseThrow());
            preview.replaceOffers(id, view.invitations(id));
        }
        var result = op.execute(preview, System.currentTimeMillis(), 60000L);
        if (result == Result.OK)
            queue.run(
                    p,
                    () ->
                            submit(op)
                                    .thenAccept(
                                            done -> {
                                                if (done.result() != Result.OK)
                                                    notices.feedback(p, op, done);
                                            }));
        return result;
    }

    @Override
    public Result create(UUID leader) {
        return legacy(change(CREATE, leader, leader));
    }

    @Override
    public Result invite(UUID leader, UUID target) {
        return legacy(change(INVITE, leader, target));
    }

    @Override
    public Result accept(UUID actor) {
        var i = invitation(actor);
        if (i.isEmpty()) return Result.NO_INVITE;
        UUID from = i.get().from();
        return legacy(
                new PartyChange(
                        ACCEPT, actor, name(actor), from, name(from), null, i.get().token()));
    }

    @Override
    public Result leave(UUID actor) {
        return legacy(change(LEAVE, actor, actor));
    }

    @Override
    public Result kick(UUID actor, UUID target) {
        return legacy(change(KICK, actor, target));
    }

    @Override
    public Result disband(UUID actor) {
        return legacy(change(DISBAND, actor, actor));
    }

    @Override
    public Result promote(UUID actor, UUID target) {
        return legacy(change(PROMOTE, actor, target));
    }

    @Override
    public Result setRole(UUID actor, UUID target, Role role) {
        return legacy(new PartyChange(ROLE, actor, name(actor), target, name(target), role, ""));
    }
}
