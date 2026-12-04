package wiki.creeper.harbor.boss.dungeon;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.logic.UuidV7;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.season.api.LimitResult;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

/**
 * Dungeon entry: party checks (leader, size, not in a boss fight or another run), entry point (near
 * the dungeon's entry, e.g. the ruin altar in the ash trench), required items and flags, the daily
 * limit (Season weekly_counter with a per-day key {@code dungeon:<name>:day:<game day>}, proposed),
 * then the cell is built and the party is sent in. Admin starts skip the location, requirement and
 * daily checks.
 */
public final class DungeonEntry {

    /** Entry result (message key dungeon.enter.&lt;name&gt;). */
    public enum Result {
        STARTED,
        UNKNOWN,
        NOT_LEADER,
        PARTY_SIZE,
        BUSY,
        PENDING,
        TOO_FAR,
        NO_WORLD,
        NOT_READY,
        FULL;

        public String key() {
            return "dungeon.enter." + name().toLowerCase(Locale.ROOT);
        }
    }

    /** Where the request comes from. */
    public enum Source {
        /** /던전 입장: the leader must be near the dungeon entry. */
        COMMAND,
        /** NPC dialog action: the NPC is the gate, no location check (proposed). */
        NPC,
        /** Admin start: no location, requirement or daily checks. */
        ADMIN
    }

    private final DungeonManager mgr;
    private final Set<UUID> pending = new HashSet<>();
    private final Set<Integer> reservedCells = new HashSet<>();

    DungeonEntry(DungeonManager mgr) {
        this.mgr = mgr;
    }

    boolean pending(UUID player) {
        return pending.contains(player);
    }

    /**
     * Leader asks to enter (command or NPC dialog). Checks that need the database (daily limit)
     * finish asynchronously and report by message.
     *
     * @param source command (entry location checked), NPC dialog or admin start
     */
    public Result request(Player leader, DungeonDef def, Source source) {
        boolean admin = source == Source.ADMIN;
        UUID uuid = leader.getUniqueId();
        var parties = mgr.parties;
        if (!parties.isLeader(uuid)) {
            return Result.NOT_LEADER;
        }
        List<Player> party = new ArrayList<>();
        for (UUID u : parties.ordered(uuid)) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                party.add(p);
            }
        }
        if (party.size() < def.partyMin() || party.size() > def.partyMax()) {
            return Result.PARTY_SIZE;
        }
        for (Player p : party) {
            if (pending.contains(p.getUniqueId())) {
                return Result.PENDING;
            }
            if (mgr.inDungeon(p.getUniqueId()) || mgr.encounters.inEncounter(p.getUniqueId())) {
                return Result.BUSY;
            }
        }
        if (source == Source.COMMAND && !nearEntry(leader, def)) {
            return Result.TOO_FAR;
        }
        if (!admin && !requirements(party, def)) {
            // requirements() already told who is missing what
            return Result.NOT_READY;
        }
        World world = mgr.world.ensure(def.world());
        if (world == null) {
            return Result.NO_WORLD;
        }
        List<String> missing = mgr.world.missing(def);
        if (!missing.isEmpty()) {
            mgr.log.warn("던전 {} 구조물이 없습니다: {}", def.id(), missing);
            return Result.NO_WORLD;
        }
        int cell = mgr.freeCell(world.getName(), reservedCells);
        if (cell < 0) {
            return Result.FULL;
        }
        reservedCells.add(cell);
        List<UUID> ids = party.stream().map(Player::getUniqueId).toList();
        pending.addAll(ids);
        String key = WeeklyLimitService.requireKey(def.dayKey(mgr.api.time().gameDay()));
        int week = SeasonServices.limits().currentWeek();
        CompletableFuture<List<UUID>> consumed =
                admin
                        ? CompletableFuture.completedFuture(List.of())
                        : consume(ids, key, def.daily());
        var _ =
                consumed.thenAcceptAsync(
                                used -> {
                                    reservedCells.remove(cell);
                                    ids.forEach(pending::remove);
                                    if (!admin && used.size() < ids.size()) {
                                        return;
                                    }
                                    launch(def, world, uuid, ids, key, week, admin);
                                },
                                mgr.tasks.main())
                        .exceptionally(
                                e -> {
                                    reservedCells.remove(cell);
                                    ids.forEach(pending::remove);
                                    mgr.log.warn("던전 입장 처리 실패: {}", String.valueOf(e.getMessage()));
                                    for (UUID u : ids) {
                                        send(u, "dungeon.enter.failed");
                                    }
                                    return null;
                                });
        for (UUID u : ids) {
            send(u, "dungeon.enter.preparing", Placeholder.parsed("dungeon", def.name()));
        }
        return Result.STARTED;
    }

    /**
     * Uses one daily entry for every member. If anyone is out of entries, the ones already used are
     * refunded and everyone is told who has none left. Completes with the members that kept a used
     * entry (all of them on success).
     */
    private CompletableFuture<List<UUID>> consume(List<UUID> ids, String key, int daily) {
        List<CompletableFuture<LimitResult>> all = new ArrayList<>();
        for (UUID u : ids) {
            all.add(SeasonServices.limits().tryConsume(u, key, daily));
        }
        return CompletableFuture.allOf(all.toArray(CompletableFuture[]::new))
                .thenApplyAsync(
                        v -> {
                            List<UUID> used = new ArrayList<>();
                            List<String> out = new ArrayList<>();
                            for (int i = 0; i < ids.size(); i++) {
                                LimitResult r = all.get(i).join();
                                if (r.consumed()) {
                                    used.add(ids.get(i));
                                } else {
                                    Player p = Bukkit.getPlayer(ids.get(i));
                                    out.add(p != null ? p.getName() : ids.get(i).toString());
                                }
                            }
                            if (out.isEmpty()) {
                                return used;
                            }
                            for (UUID u : used) {
                                refund(u, key, SeasonServices.limits().currentWeek());
                            }
                            for (UUID u : ids) {
                                send(
                                        u,
                                        "dungeon.enter.daily",
                                        Placeholder.unparsed("players", String.join(", ", out)),
                                        Placeholder.unparsed("limit", String.valueOf(daily)));
                            }
                            return List.of();
                        },
                        mgr.tasks.main());
    }

    void refund(UUID player, String key, int week) {
        if (key.isEmpty()) {
            return;
        }
        var _ =
                SeasonServices.limits()
                        .refund(player, key, week)
                        .exceptionally(
                                e -> {
                                    mgr.log.warn(
                                            "던전 입장 횟수 환급 실패 {}: {}",
                                            player,
                                            String.valueOf(e.getMessage()));
                                    return false;
                                });
    }

    private void launch(
            DungeonDef def,
            World world,
            UUID leader,
            List<UUID> ids,
            String key,
            int week,
            boolean admin) {
        List<Player> online = new ArrayList<>();
        for (UUID u : ids) {
            Player p = Bukkit.getPlayer(u);
            if (p != null) {
                online.add(p);
            } else if (!admin) {
                refund(u, key, week);
            }
        }
        // The reserved cell was released when the daily check finished; take the lowest free one
        int free = mgr.freeCell(world.getName(), reservedCells);
        if (online.isEmpty() || free < 0) {
            for (Player p : online) {
                if (!admin) {
                    refund(p.getUniqueId(), key, week);
                }
                mgr.api.messages().send(p, Result.FULL.key());
            }
            return;
        }
        DungeonBalance b = mgr.balance();
        UUID id = UuidV7.next();
        long seed = new Random().nextLong();
        // Random plan (layout) and the day's affixes; rooms up to the first branch go in now
        List<wiki.creeper.harbor.boss.logic.DungeonPlan.Slot> plan =
                wiki.creeper.harbor.boss.logic.DungeonPlan.roll(def, seed);
        List<DungeonDef.Affix> affixes =
                wiki.creeper.harbor.boss.logic.DungeonPlan.today(def, mgr.api.time().gameDay());
        List<DungeonDef.Room> first = new ArrayList<>();
        for (wiki.creeper.harbor.boss.logic.DungeonPlan.Slot slot : plan) {
            if (!(slot instanceof wiki.creeper.harbor.boss.logic.DungeonPlan.Fixed f)) {
                break;
            }
            first.add(f.room());
        }
        List<DungeonWorld.PlacedRoom> rooms;
        try {
            mgr.world.clearEntities(
                    world, mgr.world.cellBox(def, DungeonWorld.cellOrigin(world, b, free)));
            rooms = mgr.world.place(first, world, b, free, 0, new Random(seed));
        } catch (RuntimeException e) {
            mgr.log.error("던전 {} 배치 실패: {}", def.id(), String.valueOf(e.getMessage()));
            for (Player p : online) {
                if (!admin) {
                    refund(p.getUniqueId(), key, week);
                }
                mgr.api.messages().send(p, "dungeon.enter.failed");
            }
            return;
        }
        DungeonRun run = new DungeonRun(id, def, free, world, rooms, plan, affixes, seed, leader);
        List<DungeonRepository.Member> rows = new ArrayList<>();
        for (Player p : online) {
            Location at = BossItems.loc(p);
            DungeonRepository.ReturnPoint back =
                    new DungeonRepository.ReturnPoint(
                            mgr.items.worldId(at.getWorld()),
                            at.getX(),
                            at.getY(),
                            at.getZ(),
                            at.getYaw(),
                            at.getPitch());
            String memberKey = admin ? "" : key;
            run.members.put(
                    p.getUniqueId(), new DungeonRun.Member(p.getUniqueId(), back, memberKey, week));
            rows.add(new DungeonRepository.Member(p.getUniqueId(), memberKey, week, back));
        }
        int season = mgr.season();
        String server = mgr.api.infra().serverId();
        Instant started = Instant.now();
        var _ =
                mgr.api
                        .database()
                        .asyncVoid(
                                c ->
                                        DungeonRepository.insertRun(
                                                c,
                                                id,
                                                def.id().name(),
                                                season,
                                                server,
                                                free,
                                                leader,
                                                rows,
                                                started))
                        .exceptionally(
                                e -> {
                                    mgr.log.warn(
                                            "던전 시작 기록 실패 {}: {}",
                                            id,
                                            String.valueOf(e.getMessage()));
                                    return null;
                                });
        mgr.launch(run);
    }

    // ------------------------------------------------------------------ Checks

    private boolean nearEntry(Player leader, DungeonDef def) {
        DungeonDef.Entry e = def.entry();
        if (e == null || leader.hasPermission("harbor.dungeon.anywhere")) {
            return true;
        }
        Optional<World> w = mgr.items.world(e.world());
        if (w.isEmpty() || !leader.getWorld().equals(w.get())) {
            return false;
        }
        // Horizontal distance: the altar lies on the sea floor, divers above it count too
        Location at = BossItems.loc(leader);
        double dx = at.getX() - e.at().x();
        double dz = at.getZ() - e.at().z();
        return dx * dx + dz * dz <= e.radius() * e.radius();
    }

    /** Required items (carried or worn) and flags for every member; tells who misses what. */
    private boolean requirements(List<Player> party, DungeonDef def) {
        boolean ok = true;
        for (Player p : party) {
            for (ItemId item : def.requiredItems()) {
                if (!carries(p, item)) {
                    ok = false;
                    var name =
                            mgr.items
                                    .def(item)
                                    .map(
                                            d ->
                                                    net.kyori.adventure.text.minimessage.MiniMessage
                                                            .miniMessage()
                                                            .deserialize(d.name()))
                                    .orElse(
                                            net.kyori.adventure.text.Component.text(
                                                    item.toString()));
                    tell(
                            party,
                            "dungeon.enter.missing_item",
                            Placeholder.unparsed("player", p.getName()),
                            Placeholder.component("item", name));
                }
            }
            for (String flag : def.requiredFlags()) {
                if (!mgr.api.flags().hasPlayer(p.getUniqueId(), flag)) {
                    ok = false;
                    tell(
                            party,
                            "dungeon.enter.missing_flag",
                            Placeholder.unparsed("player", p.getName()));
                }
            }
            Optional<HarborPlayer> hp = mgr.api.players().get(p.getUniqueId());
            if (hp.isEmpty()) {
                ok = false;
            }
        }
        return ok;
    }

    private boolean carries(Player p, ItemId item) {
        for (ItemStack s : p.getInventory().getContents()) {
            if (s != null && mgr.items.idOf(s).filter(item::equals).isPresent()) {
                return true;
            }
        }
        return false;
    }

    private void tell(
            List<Player> party,
            String key,
            net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        for (Player p : party) {
            mgr.api.messages().send(p, key, resolvers);
        }
    }

    private void send(
            UUID player,
            String key,
            net.kyori.adventure.text.minimessage.tag.resolver.TagResolver... resolvers) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            mgr.api.messages().send(p, key, resolvers);
        }
    }
}
