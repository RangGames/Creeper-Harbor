package wiki.creeper.harbor.boss.instance;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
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
import wiki.creeper.harbor.boss.logic.UuidV7;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.season.api.SeasonServices;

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
 *   <li>The requesting server sends SlotConfirm for the first response (other servers release their
 *       reservations), saves party members' previous locations to BossProfile, then calls
 *       ProxyBridge.requestInstance(party, server, requestId)
 *   <li>The instance server starts when all reserved party members arrive or 60 seconds pass, and
 *       sends them back to their original servers when done
 * </ol>
 *
 * Rejoin: quitting during an instance encounter sets harbor:boss:rejoin:&lt;uuid&gt; = server ID
 * (expires after 120 seconds). The Proxy reads it and sends the player to the same instance. Arenas
 * use cells of the same arena prebuilt in the same world 1,000 blocks apart (if the definition has
 * only one slot, cells are offset by spacing along the X axis).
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

    static final Channel<SlotRequest> REQUEST = new Channel<>(CHANNEL_NAME, SlotRequest.class);
    static final Channel<SlotOffer> OFFER = new Channel<>(CHANNEL_NAME, SlotOffer.class);
    static final Channel<SlotConfirm> CONFIRM = new Channel<>(CHANNEL_NAME, SlotConfirm.class);

    /** Result. */
    public enum EnterResult {
        REQUESTED,
        UNKNOWN_BOSS,
        NOT_LEADER,
        PARTY_SIZE,
        LOCKED,
        PENDING,
        BUSY
    }

    /** Pending request on the requesting server. */
    private record Outgoing(BossDef def, List<UUID> party, long deadline) {}

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final EncounterManager encounters;
    private final PartyManager parties;
    private final BossItems items;
    private final RaidTransfer transfer;
    private final Map<String, Outgoing> outgoing = new HashMap<>();
    private final Map<String, Reservation> reservations = new HashMap<>();
    private long tick;

    public InstanceManager(
            HarborApi api,
            Tasks tasks,
            Logger log,
            EncounterManager encounters,
            PartyManager parties) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.encounters = encounters;
        this.parties = parties;
        this.items = new BossItems(api);
        transfer = new RaidTransfer(api, tasks, log, items);
    }

    public void start() {
        api.bus().subscribe(OFFER, env -> tasks.sync(() -> onOffer(env.payload())));
        if (hostsInstances()) {
            // The raid worlds live on the server that hosts the instances
            for (BossDef def : encounters.definitions()) {
                if (def.arena().mode() == BossDef.ArenaMode.INSTANCE) {
                    InstanceWorld.ensure(def.arena().world(), log);
                }
            }
            api.bus().subscribe(REQUEST, env -> tasks.sync(() -> onRequest(env.payload())));
            api.bus().subscribe(CONFIRM, env -> tasks.sync(() -> onConfirm(env.payload())));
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

    private boolean local(String server) {
        return server.equals(api.infra().serverId());
    }

    private BossBalance bb() {
        return encounters.balance();
    }

    // ------------------------------------------------------------- Requesting server (main server)

    private EnterResult check(BossDef def, Collection<UUID> members) {
        if (!RaidGate.fits(def.party(), members)) return EnterResult.PARTY_SIZE;
        var clock = SeasonServices.clock();
        var gate =
                RaidGate.from(
                        bb().balance(),
                        clock.current().value(),
                        clock.week(),
                        api.time().gameDay());
        for (UUID u : members) {
            var hp = api.players().get(u);
            if (hp.isEmpty() || api.players().frozen(u) || encounters.inEncounter(u)) {
                return EnterResult.BUSY;
            }
            if (def.id().id().path().equals("boss/trench_lord_raid")
                    && !gate.eligible(
                            hp.get().level(),
                            api.flags().hasPlayer(u, RaidGate.CHAPTER),
                            api.flags().hasPlayer(u, RaidGate.FINAL_QUEST))) {
                return EnterResult.LOCKED;
            }
        }
        return EnterResult.REQUESTED;
    }

    private void deny(Collection<UUID> members, EnterResult reason) {
        for (UUID u : members) send(u, "boss.instance." + reason.name().toLowerCase(Locale.ROOT));
    }

    /** Party leader requests raid entry (/boss enter, NPC dialog action boss:enter). */
    public EnterResult requestEntry(Player leader, BossId bossId) {
        if (isInstanceServer()) return EnterResult.BUSY;
        Optional<BossDef> def =
                encounters
                        .definition(bossId)
                        .filter(d -> d.arena().mode() == BossDef.ArenaMode.INSTANCE);
        if (def.isEmpty()) {
            return EnterResult.UNKNOWN_BOSS;
        }
        UUID uuid = leader.getUniqueId();
        if (!parties.isLeader(uuid)) {
            return EnterResult.NOT_LEADER;
        }
        List<UUID> party = new ArrayList<>();
        for (UUID u : parties.ordered(uuid)) {
            if (Bukkit.getPlayer(u) != null) {
                party.add(u);
            }
        }
        EnterResult result = check(def.get(), party);
        if (result != EnterResult.REQUESTED) return result;
        for (Outgoing o : outgoing.values()) {
            if (!java.util.Collections.disjoint(o.party, party)) return EnterResult.PENDING;
        }
        String requestId = UuidV7.next().toString();
        outgoing.put(
                requestId,
                new Outgoing(def.get(), List.copyOf(party), tick + bb().instanceReplyTicks() / 20));
        api.bus()
                .publish(
                        REQUEST,
                        new SlotRequest(
                                requestId,
                                bossId.toString(),
                                List.copyOf(party),
                                uuid,
                                api.infra().serverId()));
        for (UUID u : party) {
            send(u, "boss.instance.searching");
        }
        return EnterResult.REQUESTED;
    }

    private void onOffer(SlotOffer offer) {
        Outgoing o = outgoing.remove(offer.requestId());
        if (o == null) return;
        UUID leader = o.party.getFirst();
        var current =
                parties.ordered(leader).stream().filter(u -> Bukkit.getPlayer(u) != null).toList();
        var result = check(o.def, current);
        if (result != EnterResult.REQUESTED || !current.equals(o.party)) {
            deny(o.party, result == EnterResult.REQUESTED ? EnterResult.PARTY_SIZE : result);
            return;
        }
        api.bus().publish(CONFIRM, new SlotConfirm(offer.requestId(), offer.server()));
        transfer.move(o.party, offer);
    }

    // ------------------------------------------------------------------ Instance server

    private void onRequest(SlotRequest req) {
        Optional<BossDef> def;
        try {
            def = encounters.definition(new BossId(HarborId.parse(req.boss())));
        } catch (IllegalArgumentException e) {
            return;
        }
        if (def.isEmpty() || def.get().arena().mode() != BossDef.ArenaMode.INSTANCE) {
            return;
        }
        if (!RaidGate.fits(def.get().party(), req.party()) || !req.party().contains(req.leader()))
            return;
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
                                        return;
                                    }
                                    try {
                                        if (reservations.values().stream()
                                                .anyMatch(
                                                        r ->
                                                                !java.util.Collections.disjoint(
                                                                        r.party, req.party())))
                                            return;
                                        int slot = freeSlot();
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

    private int freeSlot() {
        int cap = Math.min(bb().instanceSlots(), bb().maxInstanceEncounters());
        Set<Integer> used = new java.util.HashSet<>();
        reservations.values().forEach(r -> used.add(r.slot));
        for (int i = 0; i < cap; i++) {
            if (!used.contains(i) && !encounters.instanceSlotBusy(i)) {
                return i;
            }
        }
        return -1;
    }

    private void onConfirm(SlotConfirm confirm) {
        Reservation r = reservations.get(confirm.requestId());
        if (r == null) {
            return;
        }
        if (!confirm.server().equals(api.infra().serverId())) {
            reservations.remove(confirm.requestId());
            publishSlots();
            return;
        }
        r.confirmed = true;
        r.deadline = tick + bb().instanceArriveTicks() / 20;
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
        if (isInstanceServer()) {
            // A proxy handoff can finish after the reservation timed out.
            var _ =
                    tasks.later(
                            START_DELAY_TICKS,
                            () -> {
                                UUID id = p.getUniqueId();
                                if (p.isOnline()
                                        && !encounters.inEncounter(id)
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
        Vec3 spawn = r.def.arena().deck().spawn();
        BossItems.teleport(p, center.get().clone().add(spawn.x(), spawn.y(), spawn.z()));
        r.arrived.add(p.getUniqueId());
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
            if (p != null && r.arrived.contains(u)) {
                players.add(p);
                origins.put(u, r.origin);
            } else if (p != null && isInstanceServer()) {
                // The join event fired, but its delayed arrival callback missed this deadline.
                transfer.returnLate(p);
            }
        }
        if (players.isEmpty()) {
            publishSlots();
            return;
        }
        if (!origins.containsKey(leader)) {
            leader = players.getFirst().getUniqueId();
        }
        Optional<Location> center = slotCenter(r.def, r.slot);
        var admission = check(r.def, origins.keySet());
        if (admission != EnterResult.REQUESTED || center.isEmpty()) {
            deny(origins.keySet(), center.isEmpty() ? EnterResult.UNKNOWN_BOSS : admission);
            ended(new UUID(0, 0), origins, origins.keySet());
            publishSlots();
            return;
        }
        // Party leader first
        UUID first = leader;
        players.sort(
                (a, b) ->
                        a.getUniqueId().equals(first) ? -1 : b.getUniqueId().equals(first) ? 1 : 0);
        var result =
                encounters.startInstance(r.def, r.slot, center.get(), leader, players, origins);
        if (result != wiki.creeper.harbor.boss.api.BossService.StartResult.STARTED) {
            log.warn("인스턴스 레이드 시작 실패 {}: {}", r.requestId, result);
            ended(new UUID(0, 0), origins, origins.keySet());
        }
        publishSlots();
    }

    private void second() {
        tick++;
        outgoing.entrySet()
                .removeIf(
                        e -> {
                            if (e.getValue().deadline <= tick) {
                                for (UUID u : e.getValue().party) {
                                    send(u, "boss.instance.no_slot");
                                }
                                return true;
                            }
                            return false;
                        });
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
    public void ended(UUID encounter, Map<UUID, String> origins, Collection<UUID> members) {
        List<String> keys = new ArrayList<>();
        for (UUID u : members) {
            keys.add(REJOIN_PREFIX + u);
        }
        if (!keys.isEmpty()) {
            var _ = tasks.async(() -> api.redis().sync().del(keys.toArray(String[]::new)));
        }
        for (UUID u : members) {
            send(u, "boss.instance.returning");
        }
        var _ =
                tasks.later(
                        200,
                        () -> {
                            for (UUID u : members) {
                                String origin = origins.get(u);
                                Player p = Bukkit.getPlayer(u);
                                if (origin == null || p == null) {
                                    continue;
                                }
                                if (local(origin)) {
                                    transfer.returnLocal(p);
                                    continue;
                                }
                                var _ = api.proxy().requestMove(u, origin, "boss_return");
                            }
                        });
    }

    @Override
    public void quit(UUID player, UUID encounter) {
        String server = api.infra().serverId();
        long ttl = bb().rejoinTtlSeconds();
        var _ =
                tasks.async(
                        () ->
                                api.redis()
                                        .sync()
                                        .set(
                                                REJOIN_PREFIX + player,
                                                server,
                                                io.lettuce.core.SetArgs.Builder.ex(ttl)));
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
