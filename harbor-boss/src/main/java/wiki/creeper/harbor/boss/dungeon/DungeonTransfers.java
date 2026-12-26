package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.potion.PotionEffectType;
import wiki.creeper.harbor.boss.api.event.DungeonEndEvent;
import wiki.creeper.harbor.boss.content.DungeonBalance;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.ReturnLanding;

/** Player membership, arrival acknowledgements, reconnects and safe returns, on the main thread. */
final class DungeonTransfers {
    private final DungeonManager mgr;
    private final Map<UUID, DungeonRun> byPlayer = new HashMap<>();
    private final Set<UUID> arriving = new HashSet<>();
    private final Map<UUID, DungeonRepository.ReturnPoint> pendingReturn = new HashMap<>();

    DungeonTransfers(DungeonManager mgr) {
        this.mgr = mgr;
    }

    Optional<DungeonRun> runOf(UUID player) {
        return Optional.ofNullable(byPlayer.get(player));
    }

    boolean arriving(DungeonRun run) {
        return arriving.contains(run.id);
    }

    void cancelArrival(DungeonRun run) {
        arriving.remove(run.id);
    }

    void recover(UUID player, DungeonRepository.ReturnPoint back) {
        if (byPlayer.containsKey(player)) {
            return;
        }
        Player p = Bukkit.getPlayer(player);
        if (p == null || !p.isOnline()) {
            pendingReturn.put(player, back);
        } else if (mgr.isDungeonWorld(p.getWorld())) {
            sendBack(p, back);
        }
    }

    boolean returning(UUID uuid) {
        if (!pendingReturn.containsKey(uuid)) {
            return false;
        }
        Player p = Bukkit.getPlayer(uuid);
        return p != null && mgr.isDungeonWorld(p.getWorld());
    }

    void launch(DungeonRun run) {
        DungeonBalance b = mgr.balance();
        run.countdown = b.startDelaySeconds();
        arriving.add(run.id);
        for (DungeonRun.Member m : run.members.values()) {
            pendingReturn.remove(m.uuid);
            byPlayer.put(m.uuid, run);
            m.oxygen = b.oxygenMax();
        }
        List<CompletableFuture<Boolean>> transfers = new ArrayList<>();
        for (DungeonRun.Member m : List.copyOf(run.members.values())) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !p.isOnline() || p.isDead()) {
                mgr.end(run, DungeonEndEvent.Result.ABORTED, "dungeon.end.error", true);
                return;
            }
            if (p.isInsideVehicle()) {
                p.leaveVehicle();
            }
            transfers.add(p.teleportAsync(run.rooms.getFirst().spawn()));
        }
        // Do not start the clock or spawn enemies until every transfer is acknowledged.
        var _ =
                CompletableFuture.allOf(transfers.toArray(CompletableFuture[]::new))
                        .orTimeout(20, TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (_, error) -> {
                                    if (!arriving.remove(run.id)
                                            || run.state != DungeonRun.State.STARTING) {
                                        return;
                                    }
                                    if (error != null
                                            || !allArrived(transfers, run.members.size())
                                            || !landed(run)) {
                                        mgr.log.warn("던전 {} 입장 이동 실패, 입장 횟수를 환급합니다", run.id);
                                        mgr.end(
                                                run,
                                                DungeonEndEvent.Result.ABORTED,
                                                "dungeon.end.error",
                                                true);
                                        return;
                                    }
                                    for (Player p : run.players()) {
                                        mgr.tracker.show(run, p);
                                        mgr.api
                                                .messages()
                                                .send(
                                                        p,
                                                        "dungeon.start.arrived",
                                                        Placeholder.parsed(
                                                                "dungeon", run.def.name()),
                                                        Placeholder.unparsed(
                                                                "lives", String.valueOf(run.lives)),
                                                        Placeholder.unparsed(
                                                                "time",
                                                                DungeonManager.clock(
                                                                        run.timeLeft)));
                                        mgr.paths.announce(run, p);
                                    }
                                },
                                mgr.tasks.main());
    }

    private static boolean landed(DungeonRun run) {
        for (DungeonRun.Member m : run.members.values()) {
            if (!m.online) {
                continue;
            }
            Player player = Bukkit.getPlayer(m.uuid);
            if (player == null || !DungeonAccess.allowed(run, player, BossItems.loc(player))) {
                return false;
            }
        }
        return true;
    }

    static boolean allArrived(List<CompletableFuture<Boolean>> transfers, int expected) {
        return expected > 0
                && transfers.size() == expected
                && transfers.stream()
                        .allMatch(
                                t ->
                                        t.state() == java.util.concurrent.Future.State.SUCCESS
                                                && Boolean.TRUE.equals(t.resultNow()));
    }

    void countdown(DungeonRun run) {
        if (run.countdown <= 0) {
            run.state = DungeonRun.State.RUNNING;
            mgr.rooms.begin(run);
        } else {
            mgr.actionbar(
                    run,
                    "dungeon.start.countdown",
                    Placeholder.unparsed("seconds", String.valueOf(run.countdown)));
            run.countdown--;
        }
    }

    /** Takes a member out of the run (leave command, left the world, offline too long). */
    void leave(DungeonRun run, UUID player, boolean teleport) {
        if (arriving.contains(run.id)) {
            mgr.end(run, DungeonEndEvent.Result.ABORTED, "dungeon.end.error", true);
            return;
        }
        DungeonRun.Member m = run.members.get(player);
        if (m == null) {
            return;
        }
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            mgr.broadcast(run, "dungeon.leave.other", Placeholder.unparsed("player", p.getName()));
        }
        release(run, m, teleport);
        run.members.remove(player);
    }

    /** Sends one member back (or remembers the return for when they log in). */
    void release(DungeonRun run, DungeonRun.Member m, boolean teleport) {
        byPlayer.remove(m.uuid, run);
        UUID encounter = run.encounter;
        if (encounter != null)
            mgr.encounters.encounter(encounter).ifPresent(e -> e.leaveDungeon(m.uuid));
        Player p = Bukkit.getPlayer(m.uuid);
        if (p != null) {
            mgr.eliteBar(run).ifPresent(p::hideBossBar);
            mgr.tracker.hide(run, p);
            mgr.paths.closeChoice(run, p);
        }
        if (teleport) {
            recover(m.uuid, m.back);
        }
    }

    private static CompletableFuture<Boolean> move(Player p, Location to) {
        try {
            if (p.isInsideVehicle()) {
                p.leaveVehicle();
            }
            return p.teleportAsync(to).orTimeout(10, TimeUnit.SECONDS);
        } catch (RuntimeException ex) {
            return CompletableFuture.failedFuture(ex);
        }
    }

    private void sendBack(Player p, DungeonRepository.ReturnPoint back) {
        pendingReturn.put(p.getUniqueId(), back);
        returnAttempt(p, back, 0);
    }

    /** Keep the destination until a world change is confirmed. Never fall back to another cell. */
    private void returnAttempt(Player p, DungeonRepository.ReturnPoint back, int attempt) {
        UUID uuid = p.getUniqueId();
        if (!p.isOnline() || byPlayer.containsKey(uuid) || !back.equals(pendingReturn.get(uuid))) {
            return;
        }
        if (!mgr.isDungeonWorld(p.getWorld())) {
            pendingReturn.remove(uuid, back);
            return;
        }
        Optional<World> original =
                back.world().isBlank()
                        ? Optional.empty()
                        : mgr.items
                                .world(back.world())
                                .filter(w -> !DungeonWorld.dedicated(w.getName()));
        Location to;
        if (attempt == 0 && original.isPresent()) {
            to =
                    new Location(
                            original.get(), back.x(), back.y(), back.z(), back.yaw(), back.pitch());
        } else {
            World safe =
                    mgr.items
                            .world("harbor_main")
                            .filter(w -> !DungeonWorld.dedicated(w.getName()))
                            .or(
                                    () ->
                                            Bukkit.getWorlds().stream()
                                                    .filter(
                                                            w ->
                                                                    !DungeonWorld.dedicated(
                                                                            w.getName()))
                                                    .findFirst())
                            .orElse(null);
            if (safe == null) {
                mgr.log.error("던전 귀환 월드 없음 {}", uuid);
                return;
            }
            to = safe.getSpawnLocation();
        }
        var _ =
                to.getWorld()
                        .getChunkAtAsync(to)
                        .orTimeout(10, TimeUnit.SECONDS)
                        .thenComposeAsync(
                                chunk -> {
                                    if (chunk == null
                                            || !p.isOnline()
                                            || p.isDead()
                                            || byPlayer.containsKey(uuid)
                                            || !back.equals(pendingReturn.get(uuid))
                                            || !mgr.isDungeonWorld(p.getWorld())) {
                                        return CompletableFuture.completedFuture(false);
                                    }
                                    return ReturnLanding.near(to)
                                            .map(
                                                    dest -> {
                                                        p.setFallDistance(0);
                                                        return move(p, dest);
                                                    })
                                            .orElseGet(
                                                    () -> CompletableFuture.completedFuture(false));
                                },
                                mgr.tasks.main())
                        .whenCompleteAsync(
                                (ok, error) -> {
                                    if (!p.isOnline()
                                            || byPlayer.containsKey(uuid)
                                            || !back.equals(pendingReturn.get(uuid))) {
                                        return;
                                    }
                                    if (!mgr.isDungeonWorld(p.getWorld())) {
                                        pendingReturn.remove(uuid, back);
                                        p.removePotionEffect(PotionEffectType.WATER_BREATHING);
                                        return;
                                    }
                                    if (attempt == 0) {
                                        mgr.log.warn("던전 귀환 실패 {}, 안전 지점으로 다시 이동합니다", uuid);
                                    }
                                    // Give competing transfer/freeze handlers time to release the
                                    // player.
                                    mgr.later(
                                            attempt == 0 ? 5 : 100,
                                            () -> returnAttempt(p, back, attempt + 1));
                                },
                                mgr.tasks.main());
    }

    void quit(Player p) {
        DungeonRun run = byPlayer.get(p.getUniqueId());
        if (run == null) {
            return;
        }
        DungeonRun.Member m = run.members.get(p.getUniqueId());
        if (m != null) {
            mgr.paths.closeChoice(run, p);
            m.online = false;
            m.offlineUntil = System.currentTimeMillis() + mgr.balance().leaveKeepSeconds() * 1000L;
        }
    }

    /** Join: back into the run (rejoin in time) or out of the dungeon world. */
    void join(Player p) {
        UUID uuid = p.getUniqueId();
        DungeonRun run = byPlayer.get(uuid);
        if (run != null) {
            if (run.state != DungeonRun.State.ENDING) {
                dropOffline(run);
                DungeonRun.Member member = run.members.get(uuid);
                if (member != null && !member.online) {
                    rejoin(run, member, p);
                }
            }
            // If expired, dropOffline already started the return. An ending run owns its close
            // timer.
            return;
        }
        if (!mgr.isDungeonWorld(p.getWorld())) {
            pendingReturn.remove(uuid);
            return;
        }
        DungeonRepository.ReturnPoint back = pendingReturn.get(uuid);
        if (back != null) {
            sendBack(p, back);
            return;
        }
        String server = mgr.api.infra().serverId();
        var _ =
                mgr.api
                        .database()
                        .async(c -> DungeonRepository.lastReturn(c, uuid, server))
                        .whenCompleteAsync(
                                (found, error) -> {
                                    if (!p.isOnline()
                                            || !mgr.isDungeonWorld(p.getWorld())
                                            || byPlayer.containsKey(uuid)
                                            || pendingReturn.containsKey(uuid)) {
                                        return;
                                    }
                                    if (error != null) {
                                        mgr.log.warn("던전 귀환 기록 조회 실패 {}", uuid, error);
                                    }
                                    var fallback =
                                            new DungeonRepository.ReturnPoint("", 0, 0, 0, 0, 0);
                                    sendBack(p, found == null ? fallback : found.orElse(fallback));
                                },
                                mgr.tasks.main());
    }

    /**
     * A retained boss slot owns the deck teleport. Other members rejoin at the active checkpoint.
     */
    private void rejoin(DungeonRun run, DungeonRun.Member member, Player p) {
        if (!canRejoin(run, member, p)) {
            return;
        }
        if (mgr.inBossFight(run, p)) {
            mgr.later(5, () -> afterRejoin(run, member, p, true));
        } else {
            var _ =
                    move(p, run.current().spawn())
                            .whenCompleteAsync(
                                    (ok, error) ->
                                            afterRejoin(
                                                    run,
                                                    member,
                                                    p,
                                                    error == null && Boolean.TRUE.equals(ok)),
                                    mgr.tasks.main());
        }
    }

    private boolean canRejoin(DungeonRun run, DungeonRun.Member member, Player p) {
        return p.isOnline()
                && !member.online
                && !member.expired(System.currentTimeMillis())
                && run.state != DungeonRun.State.ENDING
                && byPlayer.get(member.uuid) == run;
    }

    private void afterRejoin(DungeonRun run, DungeonRun.Member member, Player p, boolean accepted) {
        if (!canRejoin(run, member, p)) {
            return;
        }
        if (!accepted || p.isDead() || !DungeonAccess.allowed(run, p, BossItems.loc(p))) {
            mgr.later(20, () -> rejoin(run, member, p));
            return;
        }
        if (run.players().isEmpty()) {
            run.replayGlyphs();
        }
        member.online = true;
        if (!mgr.inBossFight(run, p)) {
            mgr.api.messages().send(p, "dungeon.rejoin");
        }
        mgr.tracker.show(run, p);
        mgr.eliteBar(run).ifPresent(p::showBossBar);
    }

    void dropOffline(DungeonRun run) {
        long now = System.currentTimeMillis();
        for (DungeonRun.Member m : List.copyOf(run.members.values())) {
            if (m.expired(now)) {
                release(run, m, true);
                run.members.remove(m.uuid);
            }
        }
    }
}
