package wiki.creeper.harbor.boss.dungeon;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.title.Title;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.attribute.Attribute;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.plugin.Plugin;
import org.bukkit.potion.PotionEffectType;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.api.event.DungeonEndEvent;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.season.api.SeasonServices;

/**
 * Undersea ruins dungeon runtime (design tab 4: staged rooms entered with diving gear, oxygen
 * management + puzzles + ruin fish, always open with a daily entry limit; story chapter 6: the
 * ruins are the sunken royal palace). Runs are hosted on the server the party enters from, in the
 * dungeon world of that server (proposed: one cell per run, see {@link DungeonWorld}). Entry is in
 * {@link DungeonEntry}, room objectives in {@link DungeonRooms}, rewards in {@link DungeonRewards}.
 */
public final class DungeonManager {

    /** PDC tag of dungeon mobs (run ID). */
    static final NamespacedKey RUN_KEY = new NamespacedKey("harbor", "dungeon_run");

    final HarborApi api;
    final Plugin plugin;
    final Tasks tasks;
    final Logger log;
    final EncounterManager encounters;
    final PartyManager parties;
    final BossItems items;
    final DungeonWorld world;
    final DungeonRooms rooms;
    final DungeonPaths paths;
    final DungeonTracker tracker;
    final DungeonBosses bosses;
    final DungeonRewards rewards;
    final DungeonEntry entry;
    private final DungeonVitals vitals;

    private final Map<UUID, DungeonRun> runs = new HashMap<>();
    private final Map<UUID, DungeonRun> byPlayer = new HashMap<>();
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private boolean stopping;

    /** Members who left a run and still have to be sent back (offline at the time). */
    final Map<UUID, DungeonRepository.ReturnPoint> pendingReturn = new HashMap<>();

    public DungeonManager(
            HarborApi api,
            Plugin plugin,
            Tasks tasks,
            Logger log,
            EncounterManager encounters,
            PartyManager parties) {
        this.api = api;
        this.plugin = plugin;
        this.tasks = tasks;
        this.log = log;
        this.encounters = encounters;
        this.parties = parties;
        this.items = new BossItems(api);
        this.world = new DungeonWorld(plugin, log, api.content().root());
        this.rooms = new DungeonRooms(this);
        this.paths = new DungeonPaths(this);
        this.tracker = new DungeonTracker(this);
        this.bosses = new DungeonBosses(this);
        this.rewards = new DungeonRewards(this);
        this.entry = new DungeonEntry(this);
        this.vitals = new DungeonVitals(this);
    }

    public void start() {
        String server = api.infra().serverId();
        // Runs left RUNNING by a crash: close them, refund the daily entries, send members back
        var _ =
                api.database()
                        .async(c -> DungeonRepository.abortRunning(c, server))
                        .thenAcceptAsync(
                                aborted -> {
                                    for (DungeonRepository.Aborted a : aborted) {
                                        log.warn("비정상 종료된 던전 진행 {}을 취소했습니다", a.run());
                                        for (DungeonRepository.Member m : a.members()) {
                                            entry.refund(m.uuid(), m.entryKey(), m.entryWeek());
                                            pendingReturn.put(m.uuid(), m.back());
                                        }
                                    }
                                },
                                tasks.main())
                        .exceptionally(
                                e -> {
                                    log.warn("던전 복구 실패: {}", String.valueOf(e.getMessage()));
                                    return null;
                                });
        var _ = tasks.timer(20, 20, this::second);
        var _ = tasks.timer(5, 5, this::fast);
    }

    /**
     * Server stop: everyone goes back now, but the rows stay RUNNING so the next start closes them
     * and refunds the daily entries (no DB writes or refunds while disabling).
     */
    public void shutdown() {
        stopping = true;
        for (DungeonRun run : List.copyOf(runs.values())) {
            end(run, DungeonEndEvent.Result.ABORTED, "dungeon.end.shutdown", true);
        }
    }

    // ------------------------------------------------------------------ Accessors

    public DungeonBalance balance() {
        return new DungeonBalance(api.content().snapshot().single(Balance.TYPE));
    }

    public Collection<DungeonDef> definitions() {
        return api.content().snapshot().all(DungeonDef.TYPE).values();
    }

    public Optional<DungeonDef> definition(String raw) {
        String full = raw.contains("/") ? raw : DungeonDef.PREFIX + raw;
        return HarborId.tryParse(full)
                .flatMap(id -> api.content().snapshot().get(DungeonDef.TYPE, id));
    }

    public DungeonEntry entry() {
        return entry;
    }

    MessageService messages() {
        return api.messages();
    }

    /** Boss room listener (boss fight ends). */
    public org.bukkit.event.Listener bossListener() {
        return bosses;
    }

    public boolean inDungeon(UUID player) {
        return byPlayer.containsKey(player) || entry.pending(player);
    }

    Optional<DungeonRun> runOf(UUID player) {
        return Optional.ofNullable(byPlayer.get(player));
    }

    Optional<DungeonRun> run(UUID id) {
        return Optional.ofNullable(runs.get(id));
    }

    Collection<DungeonRun> runs() {
        return runs.values();
    }

    boolean isDungeonWorld(World w) {
        for (DungeonDef d : definitions()) {
            if (d.world().equals(w.getName())) {
                return true;
            }
        }
        return w.getName().equals("harbor_dungeon");
    }

    /** Lowest free cell for the world, -1 if all are busy. */
    int freeCell(String worldName, java.util.Set<Integer> reserved) {
        java.util.Set<Integer> used = new java.util.HashSet<>(reserved);
        for (DungeonRun r : runs.values()) {
            if (r.world.getName().equals(worldName)) {
                used.add(r.cell);
            }
        }
        for (int i = 0; i < balance().cells(); i++) {
            if (!used.contains(i)) {
                return i;
            }
        }
        return -1;
    }

    // ------------------------------------------------------------------ Lifecycle

    /** Registers a built run and sends the members in (main thread). */
    void launch(DungeonRun run) {
        runs.put(run.id, run);
        DungeonBalance b = balance();
        run.countdown = b.startDelaySeconds();
        for (DungeonRun.Member m : run.members.values()) {
            byPlayer.put(m.uuid, run);
            m.oxygen = b.oxygenMax();
            Player p = Bukkit.getPlayer(m.uuid);
            if (p != null) {
                BossItems.teleport(p, run.rooms.getFirst().spawn());
                tracker.show(run, p);
                api.messages()
                        .send(
                                p,
                                "dungeon.start.arrived",
                                Placeholder.parsed("dungeon", run.def.name()),
                                Placeholder.unparsed("lives", String.valueOf(run.lives)),
                                Placeholder.unparsed("time", clock(run.timeLeft)));
                paths.announce(run, p);
            }
        }
    }

    private void second() {
        DungeonBalance b = balance();
        for (DungeonRun run : List.copyOf(runs.values())) {
            if (run.state == DungeonRun.State.ENDING) {
                continue;
            }
            dropOffline(run);
            if (run.members.isEmpty()) {
                end(run, DungeonEndEvent.Result.FAILED, "dungeon.end.empty", false);
                continue;
            }
            if (run.state == DungeonRun.State.STARTING) {
                if (run.countdown <= 0) {
                    run.state = DungeonRun.State.RUNNING;
                    rooms.begin(run);
                } else {
                    actionbar(
                            run,
                            "dungeon.start.countdown",
                            Placeholder.unparsed("seconds", String.valueOf(run.countdown)));
                    run.countdown--;
                }
                continue;
            }
            if (--run.timeLeft <= 0) {
                end(run, DungeonEndEvent.Result.FAILED, "dungeon.end.timeout", false);
                continue;
            }
            vitals.oxygen(run, b);
            if (run.state != DungeonRun.State.RUNNING) {
                continue;
            }
            rooms.second(run);
            paths.second(run);
            tracker.second(run);
            bosses.second(run);
            updateBar(run);
            vitals.hud(run, b);
        }
    }

    private void fast() {
        for (DungeonRun run : List.copyOf(runs.values())) {
            if (run.state == DungeonRun.State.RUNNING) {
                rooms.fast(run);
            }
        }
    }

    /** Takes oxygen from one member (wrong glyph). */
    void penalty(DungeonRun run, Player player, double oxygen) {
        DungeonRun.Member m = run.members.get(player.getUniqueId());
        if (m != null) {
            m.oxygen = Math.max(0, m.oxygen - oxygen);
        }
    }

    /**
     * A member took lethal damage: cancelled by the caller; the member is healed and sent back to
     * the room's spawn and the party loses a life.
     */
    void downed(DungeonRun run, Player p) {
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max != null ? max.getValue() : 20);
        p.setFireTicks(0);
        DungeonRun.Member m = run.members.get(p.getUniqueId());
        if (m != null) {
            m.oxygen = balance().oxygenMax();
        }
        BossItems.teleport(p, run.current().spawn());
        run.lives--;
        if (run.lives <= 0) {
            end(run, DungeonEndEvent.Result.FAILED, "dungeon.end.no_lives", false);
            return;
        }
        broadcast(
                run,
                "dungeon.life.lost",
                Placeholder.unparsed("player", p.getName()),
                Placeholder.unparsed("lives", String.valueOf(run.lives)));
    }

    /** A member swam into the next room. */
    void roomEntered(DungeonRun run) {
        int room = run.room;
        UUID id = run.id;
        var _ = api.database().asyncVoid(c -> DungeonRepository.updateRoom(c, id, room));
    }

    /**
     * A member opened a treasure chest: the last room's ends the run, a bonus room's adds its
     * bonus.
     */
    void treasure(DungeonRun run, Player opener) {
        if (run.state != DungeonRun.State.RUNNING) {
            return;
        }
        if (run.chestBonus > 0) {
            // A bonus chest still counts after the party moved on to the next room
            paths.bonusChest(run, opener);
            return;
        }
        if (!run.roomCleared || !run.lastRoom()) {
            return;
        }
        broadcast(run, "dungeon.end.cleared_by", Placeholder.unparsed("player", opener.getName()));
        end(run, DungeonEndEvent.Result.CLEARED, "dungeon.end.cleared", false);
    }

    /**
     * Ends the run: event, DB row, rewards on a clear, refunds on an abort, then everyone goes back
     * after end_return_seconds (immediately when {@code now}).
     */
    void end(DungeonRun run, DungeonEndEvent.Result result, String messageKey, boolean now) {
        if (run.state == DungeonRun.State.ENDING) {
            return;
        }
        run.state = DungeonRun.State.ENDING;
        long duration = run.elapsedMs();
        List<UUID> members = new ArrayList<>(run.members.keySet());
        Bukkit.getPluginManager()
                .callEvent(
                        new DungeonEndEvent(
                                run.id, run.def.id(), result, members, duration, run.roomsCleared));
        broadcast(
                run,
                messageKey,
                Placeholder.parsed("dungeon", run.def.name()),
                Placeholder.unparsed("time", clock((int) (duration / 1000))));
        rooms.clearMobs(run);
        bosses.abort(run);
        tracker.close(run);
        BossBar bar = bars.remove(run.id);
        if (bar != null) {
            for (Player p : run.players()) {
                p.hideBossBar(bar);
            }
        }
        UUID id = run.id;
        String state = result.name();
        if (stopping) {
            closeNow(run);
            return;
        }
        var _ =
                api.database()
                        .async(c -> DungeonRepository.endRun(c, id, state, duration))
                        .exceptionally(
                                e -> {
                                    log.warn(
                                            "던전 종료 기록 실패 {}: {}",
                                            id,
                                            String.valueOf(e.getMessage()));
                                    return false;
                                });
        switch (result) {
            case CLEARED -> rewards.grant(run, duration);
            case ABORTED -> {
                for (DungeonRun.Member m : run.members.values()) {
                    entry.refund(m.uuid, m.entryKey, m.entryWeek);
                }
            }
            case FAILED -> {
                // the daily entry stays used
            }
        }
        Runnable close = () -> closeNow(run);
        if (now) {
            close.run();
        } else {
            var _ = tasks.later(balance().endReturnSeconds() * 20L, close);
        }
    }

    /** Sends everyone back, clears the cell and frees it. */
    private void closeNow(DungeonRun run) {
        for (DungeonRun.Member m : List.copyOf(run.members.values())) {
            release(run, m);
        }
        run.members.clear();
        world.clearEntities(
                run.world,
                world.cellBox(run.def, DungeonWorld.cellOrigin(run.world, balance(), run.cell)));
        for (DungeonWorld.PlacedRoom r : run.rooms) {
            world.keepLoaded(run.world, r.origin(), r.size(), false);
        }
        runs.remove(run.id);
    }

    /** Takes a member out of the run (leave command, left the world, offline too long). */
    void leave(DungeonRun run, UUID player, boolean teleport) {
        DungeonRun.Member m = run.members.get(player);
        if (m == null) {
            return;
        }
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            broadcast(run, "dungeon.leave.other", Placeholder.unparsed("player", p.getName()));
        }
        if (teleport) {
            release(run, m);
        } else {
            byPlayer.remove(player, run);
        }
        run.members.remove(player);
    }

    /** Sends one member back (or remembers the return for when they log in). */
    private void release(DungeonRun run, DungeonRun.Member m) {
        byPlayer.remove(m.uuid, run);
        Player p = Bukkit.getPlayer(m.uuid);
        BossBar bar = bars.get(run.id);
        if (p != null && bar != null) {
            p.hideBossBar(bar);
        }
        if (p != null) {
            tracker.hide(run, p);
        }
        if (p != null && p.isOnline() && p.getWorld().equals(run.world)) {
            sendBack(p, m.back);
        } else if (p == null) {
            pendingReturn.put(m.uuid, m.back);
        }
    }

    void sendBack(Player p, DungeonRepository.ReturnPoint back) {
        p.removePotionEffect(PotionEffectType.WATER_BREATHING);
        World w = items.world(back.world()).orElse(Bukkit.getWorlds().getFirst());
        Location to =
                items.world(back.world()).isPresent()
                        ? new Location(w, back.x(), back.y(), back.z(), back.yaw(), back.pitch())
                        : w.getSpawnLocation();
        BossItems.teleport(p, to);
    }

    void quit(Player p) {
        DungeonRun run = byPlayer.get(p.getUniqueId());
        if (run == null) {
            return;
        }
        DungeonRun.Member m = run.members.get(p.getUniqueId());
        if (m != null) {
            m.online = false;
            m.offlineUntil = System.currentTimeMillis() + balance().leaveKeepSeconds() * 1000L;
        }
    }

    /** Join: back into the run (rejoin in time) or out of the dungeon world. */
    void join(Player p) {
        UUID uuid = p.getUniqueId();
        DungeonRun run = byPlayer.get(uuid);
        if (run != null && run.state != DungeonRun.State.ENDING) {
            DungeonRun.Member m = run.members.get(uuid);
            if (m != null) {
                m.online = true;
                BossItems.teleport(p, run.current().spawn());
                api.messages().send(p, "dungeon.rejoin");
                tracker.show(run, p);
                BossBar bar = bars.get(run.id);
                if (bar != null) {
                    p.showBossBar(bar);
                }
                return;
            }
        }
        if (!isDungeonWorld(p.getWorld())) {
            pendingReturn.remove(uuid);
            return;
        }
        DungeonRepository.ReturnPoint back = pendingReturn.remove(uuid);
        if (back != null) {
            sendBack(p, back);
            return;
        }
        String server = api.infra().serverId();
        var _ =
                api.database()
                        .async(c -> DungeonRepository.lastReturn(c, uuid, server))
                        .thenAcceptAsync(
                                found -> {
                                    if (p.isOnline()
                                            && isDungeonWorld(p.getWorld())
                                            && !byPlayer.containsKey(uuid)) {
                                        sendBack(
                                                p,
                                                found.orElse(
                                                        new DungeonRepository.ReturnPoint(
                                                                "", 0, 0, 0, 0, 0)));
                                    }
                                },
                                tasks.main());
    }

    private void dropOffline(DungeonRun run) {
        long now = System.currentTimeMillis();
        for (DungeonRun.Member m : List.copyOf(run.members.values())) {
            if (!m.online && m.offlineUntil <= now) {
                byPlayer.remove(m.uuid, run);
                pendingReturn.put(m.uuid, m.back);
                run.members.remove(m.uuid);
            }
        }
    }

    // ------------------------------------------------------------------ Presentation

    /** Elite health bar. */
    void bossbar(DungeonRun run, LivingEntity elite) {
        BossBar bar =
                BossBar.bossBar(
                        api.messages().get("dungeon.mob.elite"),
                        1f,
                        BossBar.Color.BLUE,
                        BossBar.Overlay.NOTCHED_10);
        bars.put(run.id, bar);
        for (Player p : run.players()) {
            p.showBossBar(bar);
        }
    }

    private void updateBar(DungeonRun run) {
        BossBar bar = bars.get(run.id);
        UUID elite = run.elite;
        if (bar == null || elite == null) {
            return;
        }
        Entity e = run.world.getEntity(elite);
        if (e instanceof LivingEntity le && le.isValid()) {
            var max = le.getAttribute(Attribute.MAX_HEALTH);
            double m = max != null ? max.getValue() : 1;
            bar.progress((float) Math.max(0, Math.min(1, le.getHealth() / m)));
        } else {
            bar.progress(0f);
        }
    }

    void broadcast(DungeonRun run, String key, TagResolver... resolvers) {
        for (Player p : run.players()) {
            api.messages().send(p, key, resolvers);
        }
    }

    void actionbar(DungeonRun run, String key, TagResolver... resolvers) {
        Component c = api.messages().get(key, resolvers);
        for (Player p : run.players()) {
            p.sendActionBar(c);
        }
    }

    /** Room title: the room name (MiniMessage from YAML) and the objective line. */
    void title(DungeonRun run, String roomName, String subtitleKey) {
        Title t =
                Title.title(
                        MiniMessage.miniMessage().deserialize(roomName),
                        api.messages().get(subtitleKey),
                        Title.Times.times(
                                Duration.ofMillis(300),
                                Duration.ofSeconds(3),
                                Duration.ofMillis(600)));
        for (Player p : run.players()) {
            p.showTitle(t);
        }
        broadcast(run, subtitleKey);
    }

    void later(long ticks, Runnable task) {
        var _ = tasks.later(ticks, task);
    }

    static String clock(int seconds) {
        int s = Math.max(0, seconds);
        return (s / 60) + ":" + String.format("%02d", s % 60);
    }

    int season() {
        return SeasonServices.clock().current().value();
    }
}
