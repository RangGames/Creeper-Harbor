package wiki.creeper.harbor.boss.dungeon;

import java.time.Duration;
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
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.api.event.DungeonEndEvent;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.party.PartyManager;
import wiki.creeper.harbor.boss.party.PartyReady;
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
    final PalaceEntrance entrance = new PalaceEntrance(this);
    final DungeonRooms rooms;
    final DungeonPaths paths;
    final DungeonTracker tracker;
    final DungeonBosses bosses;
    final DungeonRewards rewards;
    final DungeonEntry entry;
    private final DungeonVitals vitals;

    private final Map<UUID, DungeonRun> runs = new HashMap<>();
    private final DungeonTransfers transfers;
    private final Map<UUID, BossBar> bars = new HashMap<>();
    private boolean stopping;
    private boolean warmupQueued;
    private @org.jspecify.annotations.Nullable DungeonBalance layout;

    public DungeonManager(
            HarborApi api,
            Plugin plugin,
            Tasks tasks,
            Logger log,
            EncounterManager encounters,
            PartyManager parties,
            PartyReady votes) {
        this.api = api;
        this.plugin = plugin;
        this.tasks = tasks;
        this.log = log;
        this.encounters = encounters;
        this.parties = parties;
        this.items = new BossItems(api);
        this.world = new DungeonWorld(plugin, log, api.content().root(), tasks);
        this.rooms = new DungeonRooms(this);
        this.paths = new DungeonPaths(this);
        this.tracker = new DungeonTracker(this);
        this.bosses = new DungeonBosses(this);
        this.rewards = new DungeonRewards(this);
        this.entry = new DungeonEntry(this, votes);
        this.vitals = new DungeonVitals(this);
        this.transfers = new DungeonTransfers(this);
    }

    void warmup() {
        if (api.infra().role() != wiki.creeper.harbor.common.config.ServerRole.MAIN) return;
        // Each module can publish a reload during the same startup tick. Decode only the last pool.
        if (warmupQueued || stopping) return;
        warmupQueued = true;
        var _ =
                tasks.later(
                        1,
                        () -> {
                            warmupQueued = false;
                            if (!stopping) prepareRooms();
                        });
    }

    private void prepareRooms() {
        for (DungeonDef def : definitions()) {
            var _ =
                    world.assembler
                            .prepare(def)
                            .whenComplete(
                                    (_, err) -> {
                                        if (err != null)
                                            log.error("던전 {} 구조물 검사 실패", def.id(), err);
                                        else
                                            log.info(
                                                    "던전 {} 구조물 {}개 준비 완료",
                                                    def.id(),
                                                    def.rooms().size());
                                    });
        }
    }

    public void start() {
        warmup();
        if (api.infra().role() == wiki.creeper.harbor.common.config.ServerRole.MAIN) {
            var _ = tasks.timer(40, 40, entrance::update);
        }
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
                                            transfers.recover(m.uuid(), m.back());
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
        entrance.remove();
        for (DungeonRun run : List.copyOf(runs.values())) {
            if (run.state == DungeonRun.State.ENDING) {
                closeNow(run);
            } else {
                end(run, DungeonEndEvent.Result.ABORTED, "dungeon.end.shutdown", true);
            }
        }
    }

    // ------------------------------------------------------------------ Accessors

    /** A live content reload must not move adjacent rooms or the administrator preview cell. */
    DungeonBalance layout() {
        if (layout == null) {
            layout = balance();
        }
        return layout;
    }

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
        return runOf(player).isPresent() || entry.pending(player) || transfers.returning(player);
    }

    Optional<DungeonRun> runOf(UUID player) {
        return transfers.runOf(player);
    }

    Optional<DungeonRun> run(UUID id) {
        return Optional.ofNullable(runs.get(id));
    }

    Collection<DungeonRun> runs() {
        return runs.values();
    }

    boolean isDungeonWorld(World w) {
        // Existing instances and reconnects remain protected even if a reload removes their
        // definition.
        return DungeonWorld.dedicated(w.getName());
    }

    /** Lowest free cell for the world, -1 if all are busy. */
    int freeCell(String worldName, java.util.Set<Integer> reserved) {
        java.util.Set<Integer> used = new java.util.HashSet<>(reserved);
        for (DungeonRun r : runs.values()) {
            if (r.world.getName().equals(worldName)) {
                used.add(r.cell);
            }
        }
        for (int i = 0; i < layout().cells(); i++) {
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
        transfers.launch(run);
    }

    private void second() {
        DungeonBalance b = balance();
        for (DungeonRun run : List.copyOf(runs.values())) {
            if (run.state == DungeonRun.State.ENDING || transfers.arriving(run)) {
                continue;
            }
            transfers.dropOffline(run);
            if (run.members.isEmpty()) {
                end(run, DungeonEndEvent.Result.FAILED, "dungeon.end.empty", false);
                continue;
            }
            if (run.state == DungeonRun.State.STARTING) {
                transfers.countdown(run);
                continue;
            }
            if (run.buildingBranch) continue;
            if (--run.timeLeft <= 0) {
                end(run, DungeonEndEvent.Result.FAILED, "dungeon.end.timeout", false);
                continue;
            }
            vitals.oxygen(run, b);
            if (run.state != DungeonRun.State.RUNNING) {
                continue;
            }
            rooms.second(run);
            if (run.state != DungeonRun.State.RUNNING) {
                continue;
            }
            paths.second(run);
            if (run.state != DungeonRun.State.RUNNING) {
                continue;
            }
            bosses.second(run);
            if (run.state != DungeonRun.State.RUNNING) {
                continue;
            }
            tracker.second(run);
            updateBar(run);
            vitals.hud(run, b);
        }
    }

    private void fast() {
        for (DungeonRun run : List.copyOf(runs.values())) {
            if (run.state == DungeonRun.State.RUNNING) {
                // Cover vehicles, forced movement and other movement paths without a player event.
                for (Player p : run.players()) {
                    if (!p.isDead() && !DungeonAccess.allowed(run, p, BossItems.loc(p))) {
                        BossItems.teleport(p, run.current().spawn());
                    }
                }
                rooms.fast(run);
            }
        }
    }

    boolean inBossFight(DungeonRun run, Player p) {
        UUID fight = run.encounter;
        return fight != null
                && encounters.inEncounter(p.getUniqueId())
                && encounters.encounter(fight).filter(e -> e.isMember(p.getUniqueId())).isPresent();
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
        // A respawn callback can fire a tick after leaving or closing the run.
        if (run.state != DungeonRun.State.RUNNING
                || runOf(p.getUniqueId()).orElse(null) != run
                || inBossFight(run, p)
                || !p.getWorld().equals(run.world)) {
            return;
        }
        var max = p.getAttribute(Attribute.MAX_HEALTH);
        p.setHealth(max != null ? max.getValue() : 20);
        p.setFireTicks(0);
        p.setFallDistance(0);
        p.setNoDamageTicks(Math.max(20, p.getNoDamageTicks()));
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
    void treasure(DungeonRun run, Player opener, Location at) {
        if (run.state != DungeonRun.State.RUNNING) {
            return;
        }
        if (run.bonusChests.containsKey(at)) {
            paths.bonusChest(run, opener, at);
            return;
        }
        if (!at.equals(run.chest) || !run.roomCleared || !run.lastRoom()) {
            return;
        }
        broadcast(run, "dungeon.end.cleared_by", Placeholder.unparsed("player", opener.getName()));
        end(run, DungeonEndEvent.Result.CLEARED, "dungeon.end.cleared", false);
    }

    /** A broken objective must neither award a free clear nor consume an entry. */
    void abortRoom(DungeonRun run) {
        log.warn("던전 {} 방 {} 진행 불가, 입장 횟수를 환급합니다", run.def.id(), run.current().def().structure());
        end(run, DungeonEndEvent.Result.ABORTED, "dungeon.end.error", false);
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
        transfers.cancelArrival(run);
        run.cancelGlyphs();
        paths.closeChoices(run);
        long duration = run.elapsedMs();
        List<UUID> members = List.copyOf(run.members.keySet());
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
        hideElite(run);
        UUID id = run.id;
        String state = result.name();
        if (stopping) {
            closeNow(run);
            return;
        }
        // Capture the members before the return timer clears the run. The clear transaction
        // includes the ledger and pending drops, so it cannot leave a half-paid party.
        if (result == DungeonEndEvent.Result.CLEARED && !members.isEmpty()) {
            rewards.grant(run, duration, members);
        } else {
            var _ =
                    api.database()
                            .async(c -> DungeonRepository.endRun(c, id, state, duration))
                            .exceptionally(
                                    error -> {
                                        log.error("던전 종료 기록 실패 {}", id, error);
                                        return false;
                                    });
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
        if (!runs.remove(run.id, run)) {
            return;
        }
        for (DungeonRun.Member m : List.copyOf(run.members.values())) {
            transfers.release(run, m, true);
        }
        run.members.clear();
        try {
            world.clearEntities(run.rooms);
        } finally {
            world.assembler.release(run.rooms);
        }
    }

    void leave(DungeonRun run, UUID player, boolean teleport) {
        transfers.leave(run, player, teleport);
    }

    void quit(Player p) {
        transfers.quit(p);
    }

    void join(Player p) {
        transfers.join(p);
    }

    // ------------------------------------------------------------------ Presentation

    Optional<BossBar> eliteBar(DungeonRun run) {
        return Optional.ofNullable(bars.get(run.id));
    }

    void hideElite(DungeonRun run) {
        BossBar bar = bars.remove(run.id);
        if (bar != null) {
            for (Player p : run.players()) {
                p.hideBossBar(bar);
            }
        }
    }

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
