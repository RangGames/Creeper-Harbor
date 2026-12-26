package wiki.creeper.harbor.boss.instance;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.content.BossBalance;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.boss.party.PartyReady;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Raid instance assignment and lifecycle (docs 20 10.4 raid instance transfer, harbor:instance
 * proposed).
 *
 * <ol>
 *   <li>Main server party leader requests entry → SlotRequest{boss, party, requestId} on
 *       harbor:instance
 *   <li>An instance server with a free cell reserves it under the distributed lock
 *       harbor:lock:instance:&lt;server&gt; and sends SlotOffer. With no response, "no room" after
 *       10 seconds
 *   <li>The origin saves the return points, confirms one offer, and waits for SlotReady from the
 *       chosen host before asking the proxy to move anyone.
 *   <li>The instance server starts when all reserved party members arrive before the deadline, and
 *       sends them back to their original servers when done
 * </ol>
 *
 * Rejoin: quitting during an instance encounter sets harbor:boss:rejoin:&lt;uuid&gt; = server ID
 * (expires with the held place). The Proxy reads it and sends the player to the same instance.
 * Arenas use cells of the same arena prebuilt in the same world 1,000 blocks apart (if the
 * definition has only one slot, cells are offset by spacing along the X axis).
 */
public final class InstanceManager implements Listener, EncounterManager.InstanceHooks {

    public static final String CHANNEL_NAME = "harbor:instance";
    public static final String REJOIN_PREFIX = "harbor:boss:rejoin:";

    /** Wait after the last party member arrived before the fight opens (loading screen). */
    private static final long START_DELAY_TICKS = 60;

    /** Entry request (main server → instance servers). */
    public record SlotRequest(
            String requestId, String boss, List<UUID> party, UUID leader, String origin) {}

    /** Cell reservation response. */
    public record SlotOffer(String requestId, String server, int slot) {}

    /**
     * Confirmation from the requesting server (servers other than server release reservations with
     * the same requestId).
     */
    public record SlotConfirm(String requestId, String server) {}

    public record SlotReady(String requestId, int slot) {}

    public record SlotCancel(String requestId) {}

    static final Channel<SlotReady> READY = new Channel<>(CHANNEL_NAME, SlotReady.class);
    static final Channel<SlotCancel> CANCEL = new Channel<>(CHANNEL_NAME, SlotCancel.class);
    static final Channel<SlotRequest> REQUEST = new Channel<>(CHANNEL_NAME, SlotRequest.class);
    static final Channel<SlotOffer> OFFER = new Channel<>(CHANNEL_NAME, SlotOffer.class);
    static final Channel<SlotConfirm> CONFIRM = new Channel<>(CHANNEL_NAME, SlotConfirm.class);

    /** Result. */
    public enum EnterResult {
        REQUESTED,
        AWAY,
        NEED_ROD,
        DENIED,
        UNKNOWN_BOSS,
        NOT_LEADER,
        PARTY_SIZE,
        LOCKED,
        PENDING,
        BUSY
    }

    private final RaidAdmissions admissions;
    private final RaidLandings landings;
    private final RaidScenery scenery;
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final EncounterManager encounters;

    private final BossItems items;
    private final RaidExit exit;
    private final RaidTransfer transfer;

    private final Map<String, Reservation> reservations = new HashMap<>();
    private long tick;

    public InstanceManager(
            HarborApi api,
            Tasks tasks,
            Logger log,
            EncounterManager encounters,
            PartyManager parties,
            PartyReady votes) {

        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.encounters = encounters;

        this.items = new BossItems(api);
        transfer = new RaidTransfer(api, tasks, log, items, encounters);
        admissions = new RaidAdmissions(api, encounters, parties, votes, transfer, () -> tick);
        landings = new RaidLandings(tasks, encounters);
        scenery = new RaidScenery(tasks, log);
        exit = new RaidExit(api, tasks, encounters, landings, transfer, log);
    }

    public Listener guard() {
        return landings;
    }

    /** Include the gap between unanimous consent and the slot offer. */
    public boolean preparing(UUID player) {
        return transferring(player) || admissions.awaiting(player);
    }

    @Override
    public boolean transferring(UUID player) {
        return exit.pending(player)
                || transfer.pending(player)
                || reservations.values().stream()
                        .anyMatch(r -> r.confirmed && r.party.contains(player));
    }

    public void start() {
        api.bus()
                .subscribe(
                        READY,
                        env ->
                                tasks.sync(
                                        () ->
                                                transfer.receipts.accept(
                                                        env.server(), env.payload())));
        api.bus()
                .subscribe(
                        OFFER,
                        env -> {
                            if (env.server().equals(env.payload().server())) {
                                var _ = tasks.sync(() -> admissions.onOffer(env.payload()));
                            }
                        });
        if (hostsInstances()) {
            // The raid worlds live on the server that hosts the instances
            for (BossDef def : encounters.definitions()) {
                if (def.arena().mode() == BossDef.ArenaMode.INSTANCE) {
                    World world = InstanceWorld.ensure(def.arena().world(), log);
                    if (world != null && RaidScenery.dedicated(def)) {
                        List<Location> centers = new ArrayList<>();
                        for (int i = 0; i < capacity(); i++)
                            slotCenter(def, i).ifPresent(centers::add);
                        scenery.prepare(centers);
                    }
                }
            }
            api.bus()
                    .subscribe(
                            REQUEST,
                            env -> {
                                if (env.server().equals(env.payload().origin())) {
                                    var _ = tasks.sync(() -> onRequest(env.payload(), 0));
                                }
                            });
            api.bus()
                    .subscribe(
                            CONFIRM,
                            env -> tasks.sync(() -> onConfirm(env.payload(), env.server())));
            api.bus()
                    .subscribe(
                            CANCEL,
                            env ->
                                    tasks.sync(
                                            () -> {
                                                Reservation r =
                                                        reservations.get(env.payload().requestId());
                                                if (r == null || !r.origin.equals(env.server()))
                                                    return;
                                                if (r.confirmed) {
                                                    r.failed = true;
                                                    begin(r);
                                                } else {
                                                    reservations.remove(r.requestId);
                                                    publishSlots();
                                                }
                                            }));
        }
        var _ = tasks.timer(20, 20, this::second);
    }

    private boolean isInstanceServer() {
        return api.infra().role() == ServerRole.INSTANCE;
    }

    /**
     * Whether this server takes raid requests: an instance server, or the main server when it hosts
     * instances itself (balance.yml boss.instance.local, proposed: no instance server needed).
     */
    private boolean hostsInstances() {
        return isInstanceServer()
                || (api.infra().role() == ServerRole.MAIN && bb().instanceLocal());
    }

    private BossBalance bb() {
        return encounters.balance();
    }

    // ------------------------------------------------------------- Requesting server (main server)

    public EnterResult requestEntry(Player leader, BossId id) {
        return admissions.requestEntry(leader, id);
    }

    // ------------------------------------------------------------------ Instance server

    private void onRequest(SlotRequest req, int attempt) {
        Optional<BossDef> def;
        try {
            def = encounters.definition(new BossId(HarborId.parse(req.boss())));
        } catch (IllegalArgumentException e) {
            return;
        }
        if (def.isEmpty() || def.get().arena().mode() != BossDef.ArenaMode.INSTANCE) {
            return;
        }
        if (!RaidGate.fits(def.get().party(), req.party())
                || !req.party().getFirst().equals(req.leader())) return;
        if (items.world(def.get().arena().world()).isEmpty()) {
            return;
        }
        String server = api.infra().serverId();
        var _ =
                tasks.supplyAsync(
                                () ->
                                        api.locks()
                                                .tryAcquire(
                                                        "harbor:lock:instance:" + server,
                                                        Duration.ofSeconds(5)))
                        .thenAcceptAsync(
                                handle -> {
                                    if (handle.isEmpty()) {
                                        // Concurrent requests can contend for this host even with
                                        // free cells.
                                        if (attempt < 8) {
                                            var _ =
                                                    tasks.later(
                                                            2, () -> onRequest(req, attempt + 1));
                                        }
                                        return;
                                    }
                                    try {
                                        if (req.party().stream()
                                                .anyMatch(
                                                        id ->
                                                                exit.pending(id)
                                                                        || encounters.inEncounter(
                                                                                id))) return;
                                        if (reservations.values().stream()
                                                .anyMatch(
                                                        r ->
                                                                !java.util.Collections.disjoint(
                                                                        r.party, req.party())))
                                            return;
                                        int slot = freeSlot(def.get());
                                        if (slot < 0) {
                                            return;
                                        }
                                        reservations.put(
                                                req.requestId(),
                                                new Reservation(
                                                        req.requestId(),
                                                        def.get(),
                                                        slot,
                                                        List.copyOf(req.party()),
                                                        req.leader(),
                                                        req.origin(),
                                                        tick + bb().instanceConfirmTicks() / 20));
                                        api.bus()
                                                .publish(
                                                        OFFER,
                                                        new SlotOffer(
                                                                req.requestId(), server, slot));
                                        publishSlots();
                                    } finally {
                                        var _ = tasks.async(handle.get()::release);
                                    }
                                },
                                tasks.main());
    }

    private int capacity() {
        return Math.min(bb().instanceSlots(), bb().maxInstanceEncounters());
    }

    private int freeSlot(BossDef def) {
        int cap = capacity();
        Set<Integer> used = new java.util.HashSet<>();
        reservations.values().forEach(r -> used.add(r.slot));
        for (int i = 0; i < cap; i++) {
            if (!used.contains(i) && !encounters.instanceSlotBusy(i)) {
                var center = slotCenter(def, i);
                if (center.isPresent()
                        && !landings.occupied(center.get())
                        && scenery.ready(def, i, center.get())) return i;
            }
        }
        return -1;
    }

    private void onConfirm(SlotConfirm confirm, String origin) {
        Reservation r = reservations.get(confirm.requestId());
        if (r == null || !r.origin.equals(origin)) {
            return;
        }
        if (!confirm.server().equals(api.infra().serverId())) {
            reservations.remove(confirm.requestId());
            publishSlots();
            return;
        }
        if (r.confirmed || r.deadline <= tick) return;
        r.confirmed = true;
        r.deadline = tick + bb().instanceArriveTicks() / 20;
        api.bus().publish(READY, new SlotReady(r.requestId, r.slot));
        for (UUID u : r.party) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                arrive(r, p);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        for (Reservation r : reservations.values()) {
            if (r.confirmed && r.party.contains(p.getUniqueId())) {
                var _ =
                        tasks.later(
                                5,
                                () -> {
                                    if (p.isOnline()) {
                                        arrive(r, p);
                                    }
                                });
                return;
            }
        }
        if (isInstanceServer() && !exit.pending(p.getUniqueId())) {
            // A proxy handoff can finish after the reservation timed out.
            var _ =
                    tasks.later(
                            START_DELAY_TICKS,
                            () -> {
                                UUID id = p.getUniqueId();
                                if (p.isOnline()
                                        && !encounters.inEncounter(id)
                                        && !exit.pending(id)
                                        && reservations.values().stream()
                                                .noneMatch(r -> r.party.contains(id))) {
                                    transfer.returnLate(p);
                                }
                            });
        }
    }

    private void arrive(Reservation r, Player p) {
        if (reservations.get(r.requestId) != r) return;
        Optional<Location> center = slotCenter(r.def, r.slot);
        if (center.isEmpty()) {
            if (isInstanceServer()) transfer.returnLate(p);
            return;
        }
        UUID id = p.getUniqueId();
        if (r.arrived.contains(id) || !r.arriving.add(id)) return;
        var _ =
                landings.arrive(r, p, center.get())
                        .whenCompleteAsync(
                                (ok, err) -> {
                                    if (reservations.get(r.requestId) != r || !p.isOnline()) return;
                                    r.arriving.remove(id);
                                    if (err != null
                                            || !Boolean.TRUE.equals(ok)
                                            || !landings.present(r, p)) {
                                        log.warn("레이드 {}번 승선 실패 · {}", r.slot, String.valueOf(err));
                                        r.failed = true;
                                        begin(r);
                                        return;
                                    }
                                    arrived(r, p);
                                },
                                tasks.main());
    }

    private void arrived(Reservation r, Player p) {
        if (!r.arrived.add(p.getUniqueId())) return;
        send(
                p.getUniqueId(),
                "boss.instance.arrived",
                Placeholder.unparsed("count", String.valueOf(r.arrived.size())),
                Placeholder.unparsed("total", String.valueOf(r.party.size())));
        if (r.arrived.size() >= r.party.size()) {
            // Players who just switched servers are still on the loading screen, which drops the
            // role selection Dialog: start once the world is shown
            var _ = tasks.later(START_DELAY_TICKS, () -> begin(r));
        }
    }

    @EventHandler
    public void departing(org.bukkit.event.player.PlayerQuitEvent event) {
        UUID u = event.getPlayer().getUniqueId();
        for (Reservation r : reservations.values()) {
            if (r.arriving.remove(u) || r.arrived.remove(u)) landings.release(u);
        }
    }

    /**
     * Cell center: that cell if the definition has several slots, otherwise offset by spacing along
     * the X axis.
     */
    public Optional<Location> slotCenter(BossDef def, int slot) {
        Optional<World> world = items.world(def.arena().world());
        if (world.isEmpty()) {
            return Optional.empty();
        }
        List<BossDef.Slot> slots = def.arena().slots();
        Vec3 c;
        if (slot < slots.size() && slots.size() > 1) {
            c = slots.get(slot).center();
        } else {
            Vec3 base = slots.getFirst().center();
            c = new Vec3(base.x() + slot * bb().instanceSpacing(), base.y(), base.z());
        }
        return Optional.of(new Location(world.get(), c.x(), c.y(), c.z()));
    }

    private void begin(Reservation r) {
        if (!reservations.remove(r.requestId, r)) {
            return;
        }
        List<Player> players = new ArrayList<>();
        Map<UUID, String> origins = new HashMap<>();
        UUID leader = r.leader;
        for (UUID u : r.party) {
            Player p = Bukkit.getPlayer(u);
            if (p != null && p.isOnline() && r.arrived.contains(u) && landings.present(r, p)) {
                players.add(p);
                origins.put(u, r.origin);
            } else if (p != null && p.isOnline()) {
                landings.release(u);
                if (isInstanceServer()) transfer.returnLate(p);
                else encounters.returnFromRaid(p);
            }
        }
        if (players.isEmpty()) {
            publishSlots();
            return;
        }
        if (r.failed || players.size() != r.party.size() || !origins.containsKey(leader)) {
            admissions.deny(origins.keySet(), EnterResult.AWAY);
            ended(new UUID(0, 0), origins, origins.keySet());
            publishSlots();
            return;
        }
        Optional<Location> center = slotCenter(r.def, r.slot);
        var admission = admissions.check(r.def, origins.keySet());
        if (admission != EnterResult.REQUESTED || center.isEmpty()) {
            admissions.deny(
                    origins.keySet(), center.isEmpty() ? EnterResult.UNKNOWN_BOSS : admission);
            ended(new UUID(0, 0), origins, origins.keySet());
            publishSlots();
            return;
        }
        // The original ordered roster has the leader first.
        try {
            var result =
                    encounters.startInstance(r.def, r.slot, center.get(), leader, players, origins);
            if (result == wiki.creeper.harbor.boss.api.BossService.StartResult.STARTED) return;
            log.warn("인스턴스 레이드 시작 실패 {}: {}", r.requestId, result);
        } catch (RuntimeException ex) {
            log.error("인스턴스 레이드 시작 오류 {}", r.requestId, ex);
        } finally {
            publishSlots();
        }
        ended(new UUID(0, 0), origins, origins.keySet());
    }

    private void second() {
        tick++;
        admissions.second(tick);
        Iterator<Reservation> it = reservations.values().iterator();
        List<Reservation> start = new ArrayList<>();
        while (it.hasNext()) {
            Reservation r = it.next();
            if (r.deadline > tick) {
                continue;
            }
            if (r.confirmed) {
                start.add(r);
            } else {
                it.remove();
            }
        }
        start.forEach(this::begin);
    }

    /**
     * Records cell state in the Redis hash harbor:instance:&lt;server&gt; (for administration and
     * observability).
     */
    private void publishSlots() {
        Map<String, String> fields = new HashMap<>();
        reservations
                .values()
                .forEach(r -> fields.put(String.valueOf(r.slot), "reserved|" + r.requestId));
        String key = CHANNEL_NAME + ":" + api.infra().serverId();
        var _ =
                tasks.async(
                        () -> {
                            api.redis().sync().del(key);
                            if (!fields.isEmpty()) {
                                api.redis().sync().hset(key, fields);
                            }
                        });
    }

    // ------------------------------------------------------------------
    // EncounterManager.InstanceHooks

    @Override
    public void clearRejoins(Collection<UUID> players) {
        exit.clearRejoins(players);
    }

    @Override
    public void ended(UUID encounter, Map<UUID, String> origins, Collection<UUID> members) {
        exit.ended(encounter, origins, members);
    }

    @Override
    public void quit(UUID player, UUID encounter) {
        exit.quit(player);
    }

    private void send(
            UUID player,
            String key,
            net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            api.messages().send(p, key, resolvers);
        }
    }

    /** Number of pending reservations (debug). */
    public int reservations() {
        return reservations.size();
    }

    @Nullable String debugLine() {
        return reservations.isEmpty() ? null : reservations.keySet().toString();
    }
}
