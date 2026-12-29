package wiki.creeper.harbor.npc.cutscene;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.player.AsyncPlayerPreLoginEvent;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.content.Spot;
import wiki.creeper.harbor.npc.data.NpcRepository;
import wiki.creeper.harbor.npc.data.RestoreInfo;

/**
 * Persistence of cutscene restore info (cutscene_restore): ordered per-player writes, loading
 * before login, and putting the player back after a quit or crash.
 */
final class CutsceneRestore {

    private final HarborApi api;
    private final Worlds worlds;
    private final Logger log;

    /** Restore info read before login (AsyncPlayerPreLoginEvent → PlayerJoinEvent). */
    private final Map<UUID, RestoreInfo> pendingRestore = new ConcurrentHashMap<>();

    /**
     * Per-player ordering of restore-row writes (if a save and a delete cross, the leftover row
     * drags the player back to the cutscene start position on the next join).
     */
    private final Map<UUID, CompletableFuture<Void>> restoreWrites = new ConcurrentHashMap<>();

    /**
     * Runs after this player's previous restore-row write finishes (keeps order only, regardless of
     * success or failure).
     */
    CompletableFuture<Void> write(UUID uuid, SqlConsumer work) {
        CompletableFuture<Void> next =
                restoreWrites
                        .getOrDefault(uuid, CompletableFuture.completedFuture(null))
                        .handle((v, e) -> null)
                        .thenCompose(ignored -> api.database().asyncVoid(work));
        restoreWrites.put(uuid, next);
        var _ = next.whenComplete((v, e) -> restoreWrites.remove(uuid, next));
        return next;
    }

    CutsceneRestore(HarborApi api, Worlds worlds, Logger log) {
        this.api = api;
        this.worlds = worlds;
        this.log = log;
    }

    /** Keep the restore row if the server rejects the mode change or the return teleport. */
    void restorePlayer(Player player, RestoreInfo info, @Nullable Spot end) {
        if (player.getGameMode() == GameMode.SPECTATOR) {
            player.setSpectatorTarget(null);
        }
        GameMode mode;
        try {
            mode = GameMode.valueOf(info.gameMode());
        } catch (IllegalArgumentException e) {
            mode = GameMode.SURVIVAL;
        }
        player.setGameMode(mode);
        if (player.getGameMode() == mode) {
            player.setAllowFlight(info.allowFlight());
            player.setFlying(info.flying() && player.getAllowFlight());
        }
        player.setFallDistance(0);
        Location target = end == null ? null : worlds.location(end).orElse(null);
        if (target == null || !player.teleport(target)) {
            World w = Bukkit.getWorld(info.world());
            if (w == null
                    || !player.teleport(
                            new Location(
                                    w, info.x(), info.y(), info.z(), info.yaw(), info.pitch()))) {
                throw new IllegalStateException("컷씬 복귀 위치 이동 실패");
            }
        }
        if (player.getGameMode() != mode) {
            throw new IllegalStateException("컷씬 게임 모드 복구 실패");
        }
    }

    /** Reads restore info before login (so the main thread never reads the DB). */
    void preload(AsyncPlayerPreLoginEvent event) {
        if (event.getLoginResult() != AsyncPlayerPreLoginEvent.Result.ALLOWED) {
            return;
        }
        UUID uuid = event.getUniqueId();
        // read only after the previous session's restore-row write · delete finishes (otherwise the
        // not-yet-deleted row is read and the player is dragged to the cutscene start position)
        CompletableFuture<Void> previous = restoreWrites.get(uuid);
        if (previous != null) {
            try {
                previous.get(2, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (java.util.concurrent.ExecutionException
                    | java.util.concurrent.TimeoutException e) {
                log.warn("컷씬 복구 행 정리를 기다리지 못했습니다 ({})", uuid);
            }
        }
        try {
            api.database()
                    .tx(c -> NpcRepository.loadRestore(c, uuid))
                    .ifPresentOrElse(
                            info -> pendingRestore.put(uuid, info),
                            () -> pendingRestore.remove(uuid));
        } catch (java.sql.SQLException e) {
            log.error("컷씬 복구 정보를 읽지 못했습니다 ({})", uuid, e);
        }
    }

    /** First join after a crash: puts back the state saved on this server. */
    void join(Player player) {
        RestoreInfo info = pendingRestore.remove(player.getUniqueId());
        if (info != null) {
            apply(player, info);
        }
    }

    boolean apply(Player player, RestoreInfo info) {
        boolean samePlace = info.server().equals(api.infra().serverId());
        if (!samePlace) {
            // game mode lives in each server's own player file. Applying and deleting on another
            // server
            // would leave no row on the origin server, where spectator mode was saved, so the
            // player
            // would stay in spectator mode (and this server would get the origin server's game
            // mode).
            // Keep it until the player joins the origin server
            log.info(
                    "{}의 중단된 컷씬 {} 복구는 원래 서버({})에서 합니다",
                    player.getName(),
                    info.cutscene(),
                    info.server());
            return false;
        }
        try {
            restorePlayer(player, info, null);
        } catch (RuntimeException e) {
            log.error("중단된 컷씬 복구 실패 ({})", player.getName(), e);
            return false;
        }
        UUID uuid = player.getUniqueId();
        var _ = write(uuid, c -> NpcRepository.deleteRestore(c, uuid));
        log.info(
                "{}의 중단된 컷씬 {} 상태를 복구했습니다 (위치 복구: {})",
                player.getName(),
                info.cutscene(),
                samePlace);
        return true;
    }

    RestoreInfo capture(Player p, HarborId cutscene) {
        Location at = Worlds.loc(p);
        return new RestoreInfo(
                api.infra().serverId(),
                cutscene.toString(),
                at.getWorld().getName(),
                at.getX(),
                at.getY(),
                at.getZ(),
                at.getYaw(),
                at.getPitch(),
                p.getGameMode().name(),
                p.getAllowFlight(),
                p.isFlying());
    }

    void beforeStart(
            List<Playback> started,
            @Nullable CompletableFuture<Void> progressSaved,
            Tasks tasks,
            NpcBalance balance,
            Runnable ready,
            Runnable failed) {
        HarborId cutscene = started.getFirst().def.id();
        // Save return locations before any player is moved.
        List<CompletableFuture<Void>> writes = new ArrayList<>();
        for (Playback pb : started) {
            UUID uuid = pb.player.getUniqueId();
            writes.add(write(uuid, c -> NpcRepository.saveRestore(c, uuid, pb.restore)));
        }
        if (progressSaved != null || started.getFirst().mode == PlaybackMode.REPLAY) {
            // Time out the combined wait, never the ordered restore write itself. Even a late
            // insert must finish before the deletion queued by finish() can run.
            if (progressSaved != null) writes.add(progressSaved);
            var _ =
                    CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new))
                            .orTimeout(15, TimeUnit.SECONDS)
                            .whenCompleteAsync(
                                    (v, ex) -> {
                                        if (ex == null) {
                                            ready.run();
                                        } else {
                                            log.warn("필수 컷씬 저장 대기 실패, 재시도합니다 ({})", cutscene, ex);
                                            failed.run();
                                        }
                                    },
                                    tasks.main());
            return;
        }
        // Optional scenes and group shows keep their original in-memory fallback.
        AtomicBoolean launched = new AtomicBoolean();
        Runnable launch =
                () -> {
                    if (launched.compareAndSet(false, true)) {
                        ready.run();
                    }
                };
        var _ =
                CompletableFuture.allOf(writes.toArray(CompletableFuture[]::new))
                        .whenCompleteAsync(
                                (v, ex) -> {
                                    if (ex != null) {
                                        log.warn(
                                                "컷씬 복구 정보 저장 실패, 메모리 정보로 진행합니다 ({})", cutscene, ex);
                                    }
                                    launch.run();
                                },
                                tasks.main());
        long timeoutTicks = Math.max(1, balance.cutsceneRestoreTimeoutMillis() / 50);
        var _ =
                tasks.later(
                        timeoutTicks,
                        () -> {
                            if (!launched.get()) {
                                log.warn(
                                        "컷씬 복구 정보 저장이 {}ms를 넘어 메모리 정보로 진행합니다 ({})",
                                        timeoutTicks * 50,
                                        cutscene);
                                launch.run();
                            }
                        });
    }
}
