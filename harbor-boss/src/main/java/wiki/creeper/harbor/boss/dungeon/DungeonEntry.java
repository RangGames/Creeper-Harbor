package wiki.creeper.harbor.boss.dungeon;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.UUID;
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
import wiki.creeper.harbor.boss.party.PartyReady;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.fishing.api.CbtWaters;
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
        NEED_ROD,
        DENIED,
        AWAY,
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
            if (this == DENIED) return "dungeon.guide.denied";
            return this == NEED_ROD
                    ? "boss.start.need_rod"
                    : "dungeon.enter." + name().toLowerCase(Locale.ROOT);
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
    private final PartyReady votes;
    private final Set<UUID> pending = new HashSet<>();
    private final Set<Integer> reservedCells = new HashSet<>();

    DungeonEntry(DungeonManager mgr, PartyReady votes) {
        this.votes = votes;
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
        return request(leader, def, source, List.of());
    }

    private Result request(Player leader, DungeonDef def, Source source, List<UUID> approved) {
        if (CbtWaters.closed(mgr.api.infra().season().value(), def.region())) return Result.DENIED;
        boolean admin = source == Source.ADMIN;
        if (!admin && mgr.api.infra().role() != wiki.creeper.harbor.common.config.ServerRole.MAIN)
            return Result.AWAY;
        UUID uuid = leader.getUniqueId();
        var parties = mgr.parties;
        if (!parties.isLeader(uuid)) {
            return Result.NOT_LEADER;
        }
        List<Player> party = new ArrayList<>();
        List<UUID> roster = List.copyOf(parties.ordered(uuid));
        if (!approved.isEmpty() && !approved.equals(roster)) return Result.AWAY;
        for (UUID u : roster) {
            Player p = Bukkit.getPlayer(u);
            if (p == null || !p.isOnline()) return Result.AWAY;
            if (mgr.api.players().frozen(u)
                    || p.isDead()
                    || votes.pending(u)
                    || mgr.encounters.transferring(u)) return Result.BUSY;
            if (!admin && !p.hasPermission("harbor.dungeon")) return Result.DENIED;
            party.add(p);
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
        if (!admin && !hasTackle(def, party)) return Result.NEED_ROD;
        if (!admin && approved.isEmpty()) {
            preflight(leader, def, source, party, roster);
            return Result.STARTED;
        }
        World world = mgr.world.ensure(def.world());
        if (world == null) {
            return Result.NO_WORLD;
        }
        int cell = mgr.freeCell(world.getName(), reservedCells);
        if (cell < 0) {
            return Result.FULL;
        }
        WeeklyLimitService limits = SeasonServices.limits();
        int week = limits.currentWeek();
        String key =
                admin ? "" : WeeklyLimitService.requireKey(def.dayKey(mgr.api.time().gameDay()));
        List<UUID> ids = party.stream().map(Player::getUniqueId).toList();
        UUID id = UuidV7.next();
        int season = mgr.season();
        String server = mgr.api.infra().serverId();
        var rows = new ArrayList<DungeonRepository.Member>();
        for (Player p : party) {
            Location at = BossItems.loc(p);
            var back =
                    new DungeonRepository.ReturnPoint(
                            mgr.items.worldId(at.getWorld()),
                            at.getX(),
                            at.getY(),
                            at.getZ(),
                            at.getYaw(),
                            at.getPitch());
            rows.add(new DungeonRepository.Member(p.getUniqueId(), key, week, back));
        }
        reservedCells.add(cell);
        pending.addAll(ids);
        // Reserve the cell through the last block and roster check. No daily use is recorded
        // for invalid structures, disconnected players or a party that changed during assembly.
        DungeonBalance b = mgr.layout();
        long seed = new Random().nextLong();
        var plan = wiki.creeper.harbor.boss.logic.DungeonPlan.roll(def, seed);
        var day = mgr.api.time().gameDay();
        var affixes = wiki.creeper.harbor.boss.logic.DungeonPlan.today(def, day);
        List<DungeonDef.Room> first = new ArrayList<>();
        for (var slot : plan) {
            if (!(slot instanceof wiki.creeper.harbor.boss.logic.DungeonPlan.Fixed fixed)) break;
            first.add(fixed.room());
        }
        var _ =
                mgr.world
                        .assembler
                        .prepare(def)
                        .thenComposeAsync(
                                _ ->
                                        mgr.world.assembler.place(
                                                first,
                                                world,
                                                b,
                                                cell,
                                                0,
                                                () -> party.stream().allMatch(Player::isOnline)),
                                mgr.tasks.main())
                        .whenCompleteAsync(
                                (rooms, buildError) -> {
                                    if (buildError != null || rooms == null) {
                                        finishPending(cell, ids);
                                        mgr.log.warn(
                                                "던전 {} 준비 실패: {}",
                                                def.id(),
                                                String.valueOf(buildError));
                                        ids.forEach(u -> send(u, "dungeon.enter.failed"));
                                        return;
                                    }
                                    if (rooms.isEmpty()) {
                                        finishPending(cell, ids);
                                        return;
                                    }
                                    if (!day.equals(mgr.api.time().gameDay())
                                            || !ready(leader, party, ids, def, source)) {
                                        finishPending(cell, ids);
                                        mgr.world.assembler.release(rooms);
                                        ids.forEach(u -> send(u, "dungeon.enter.failed"));
                                        return;
                                    }
                                    var _ =
                                            mgr.api
                                                    .database()
                                                    .async(
                                                            c -> {
                                                                if (!admin) {
                                                                    List<UUID> out =
                                                                            consume(
                                                                                    c,
                                                                                    limits,
                                                                                    ids,
                                                                                    key,
                                                                                    week,
                                                                                    def.daily());
                                                                    if (!out.isEmpty()) return out;
                                                                }
                                                                DungeonRepository.insertRun(
                                                                        c,
                                                                        id,
                                                                        def.id().name(),
                                                                        season,
                                                                        server,
                                                                        cell,
                                                                        uuid,
                                                                        rows,
                                                                        Instant.now());
                                                                return List.<UUID>of();
                                                            })
                                                    .whenCompleteAsync(
                                                            (out, error) -> {
                                                                finishPending(cell, ids);
                                                                if (error != null || out == null) {
                                                                    mgr.world.assembler.release(
                                                                            rooms);
                                                                    mgr.log.warn(
                                                                            "던전 입장 처리 실패: {}",
                                                                            String.valueOf(error));
                                                                    ids.forEach(
                                                                            u ->
                                                                                    send(
                                                                                            u,
                                                                                            "dungeon.enter.failed"));
                                                                    return;
                                                                }
                                                                if (!out.isEmpty()) {
                                                                    mgr.world.assembler.release(
                                                                            rooms);
                                                                    dailyNotice(
                                                                            party,
                                                                            out,
                                                                            def.daily());
                                                                    return;
                                                                }
                                                                try {
                                                                    if (day.equals(
                                                                                    mgr.api
                                                                                            .time()
                                                                                            .gameDay())
                                                                            && ready(
                                                                                    leader, party,
                                                                                    ids, def,
                                                                                    source)) {
                                                                        mgr.world.clearEntities(
                                                                                rooms);
                                                                        DungeonRun run =
                                                                                new DungeonRun(
                                                                                        id, def,
                                                                                        cell, world,
                                                                                        rooms, plan,
                                                                                        affixes,
                                                                                        seed, uuid);
                                                                        for (var m : rows)
                                                                            run.members.put(
                                                                                    m.uuid(),
                                                                                    new DungeonRun
                                                                                            .Member(
                                                                                            m
                                                                                                    .uuid(),
                                                                                            m
                                                                                                    .back(),
                                                                                            m
                                                                                                    .entryKey(),
                                                                                            m
                                                                                                    .entryWeek()));
                                                                        mgr.launch(run);
                                                                        return;
                                                                    }
                                                                } catch (RuntimeException ex) {
                                                                    mgr.log.error(
                                                                            "던전 {} 시작 실패",
                                                                            def.id(),
                                                                            ex);
                                                                    DungeonRun registered =
                                                                            mgr.run(id)
                                                                                    .orElse(null);
                                                                    if (registered != null) {
                                                                        mgr.end(
                                                                                registered,
                                                                                wiki.creeper.harbor
                                                                                        .boss.api
                                                                                        .event
                                                                                        .DungeonEndEvent
                                                                                        .Result
                                                                                        .ABORTED,
                                                                                "dungeon.end.error",
                                                                                true);
                                                                        return;
                                                                    }
                                                                }
                                                                mgr.world.assembler.release(rooms);
                                                                cancelPrepared(id);
                                                                ids.forEach(
                                                                        u ->
                                                                                send(
                                                                                        u,
                                                                                        "dungeon.enter.failed"));
                                                            },
                                                            mgr.tasks.main());
                                },
                                mgr.tasks.main());
        for (UUID u : ids) {
            send(u, "dungeon.enter.preparing", Placeholder.parsed("dungeon", def.name()));
        }
        return Result.STARTED;
    }

    /**
     * Check quotas before interrupting other players. Only consume them in the final transaction.
     */
    private void preflight(
            Player leader, DungeonDef def, Source source, List<Player> party, List<UUID> roster) {
        String key = WeeklyLimitService.requireKey(def.dayKey(mgr.api.time().gameDay()));
        var check = DungeonLimits.exhausted(SeasonServices.limits(), roster, key, def.daily());
        pending.addAll(roster);
        var _ =
                check.whenCompleteAsync(
                        (exhausted, error) -> {
                            roster.forEach(pending::remove);
                            if (error != null || exhausted == null) {
                                mgr.log.warn("던전 {} 횟수 확인 실패: {}", def.id(), String.valueOf(error));
                                tell(party, "dungeon.enter.failed");
                                return;
                            }
                            if (!exhausted.isEmpty()) {
                                dailyNotice(party, exhausted, def.daily());
                                return;
                            }
                            if (!ready(leader, party, roster, def, source)) {
                                tell(party, Result.AWAY.key());
                                return;
                            }
                            Runnable approved =
                                    () -> {
                                        Result result = request(leader, def, source, roster);
                                        if (result != Result.STARTED) tell(party, result.key());
                                    };
                            if (roster.size() == 1) approved.run();
                            else if (!votes.ask(roster, def.name(), true, approved))
                                tell(party, Result.PENDING.key());
                        },
                        mgr.tasks.main());
    }

    /** Keep the whole party or roll back every use, including exceptions handled by Database.tx. */
    static List<UUID> consume(
            Connection c,
            WeeklyLimitService limits,
            List<UUID> ids,
            String key,
            int week,
            int daily)
            throws SQLException {
        var start = c.setSavepoint();
        List<UUID> out = new ArrayList<>();
        for (UUID uuid : ids.stream().sorted().toList()) {
            if (!limits.tryConsume(c, uuid, key, daily)) {
                out.add(uuid);
            }
        }
        if (limits.currentWeek() != week) {
            throw new SQLException("던전 입장 처리 중 주차가 변경되었습니다");
        }
        if (!out.isEmpty()) {
            c.rollback(start);
        }
        return out;
    }

    /** A player can leave, change party or lose a prerequisite while waiting on the database. */
    private boolean ready(
            Player leader, List<Player> party, List<UUID> ids, DungeonDef def, Source source) {
        UUID uuid = leader.getUniqueId();
        if (!mgr.parties.isLeader(uuid)
                || !mgr.parties.ordered(uuid).equals(ids)
                || (source == Source.COMMAND && !nearEntry(leader, def))) {
            return false;
        }
        for (Player p : party) {
            if (source != Source.ADMIN && !p.hasPermission("harbor.dungeon")) return false;
            if (!p.isOnline()
                    || p.isDead()
                    || mgr.api.players().frozen(p.getUniqueId())
                    || mgr.runOf(p.getUniqueId()).isPresent()
                    || mgr.encounters.transferring(p.getUniqueId())
                    || mgr.encounters.inEncounter(p.getUniqueId())) {
                return false;
            }
        }
        return source == Source.ADMIN || (requirements(party, def) && hasTackle(def, party));
    }

    private static boolean hasTackle(DungeonDef def, List<Player> party) {
        return def.rooms().stream().noneMatch(r -> r.objective() == DungeonDef.Objective.BOSS)
                || wiki.creeper.harbor.boss.encounter.AnchorDuty.hasRod(party);
    }

    /** Closing the run and refunding its party is one conditional transaction. */
    private void cancelPrepared(UUID id) {
        var _ =
                mgr.api
                        .database()
                        .async(c -> DungeonRepository.endRun(c, id, "ABORTED", 0))
                        .exceptionally(
                                error -> {
                                    mgr.log.error(
                                            "던전 입장 취소 기록 실패 {}: {}",
                                            id,
                                            String.valueOf(error.getMessage()));
                                    return false;
                                });
    }

    private void dailyNotice(List<Player> party, List<UUID> out, int limit) {
        List<String> names =
                party.stream()
                        .filter(p -> out.contains(p.getUniqueId()))
                        .map(Player::getName)
                        .toList();
        tell(
                party,
                "dungeon.enter.daily",
                Placeholder.unparsed("players", String.join(", ", names)),
                Placeholder.unparsed("limit", Integer.toString(limit)));
    }

    private void finishPending(int cell, List<UUID> ids) {
        reservedCells.remove(cell);
        ids.forEach(pending::remove);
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
