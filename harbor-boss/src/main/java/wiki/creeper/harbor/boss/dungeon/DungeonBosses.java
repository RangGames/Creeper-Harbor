package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.boss.api.BossService.StartResult;
import wiki.creeper.harbor.boss.api.EncounterInfo;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.api.event.BossEncounterEndEvent;
import wiki.creeper.harbor.boss.api.event.DungeonEndEvent;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.dungeon.DungeonWorld.PlacedRoom;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;

/**
 * Boss rooms of a run (proposed, WoW-style): the room's boss (bosses/*.yml, arena mode dungeon) is
 * fought with the boss engine on the room's deck, centered on the arena marker. A clear clears the
 * room; a wipe (hull broken, time over, everyone gone) costs one shared life and the boss resets:
 * after a short pause it starts again from full health. Main thread only.
 */
public final class DungeonBosses implements Listener {

    /** Seconds between a wipe and the boss starting again. */
    static final int RESET_SECONDS = 10;

    private final DungeonManager mgr;

    DungeonBosses(DungeonManager mgr) {
        this.mgr = mgr;
    }

    private EncounterManager engine() {
        return mgr.encounters;
    }

    /** Starts the current room's boss (on entering the room, and after a wipe). */
    void start(DungeonRun run) {
        if (run.state != DungeonRun.State.RUNNING || run.roomCleared || run.encounter != null) {
            return;
        }
        PlacedRoom room = run.current();
        var bossId = room.def().boss();
        Optional<BossDef> def =
                bossId == null
                        ? Optional.empty()
                        : mgr.api.content().snapshot().get(BossDef.TYPE, bossId);
        Optional<DungeonWorld.PlacedMarker> arena = room.first(Kind.ARENA);
        if (def.isEmpty() || arena.isEmpty()) {
            mgr.log.warn("던전 보스 방 {}에 보스 정의나 경기장 표식이 없습니다", room.def().structure());
            mgr.abortRoom(run);
            return;
        }
        List<Player> party = new ArrayList<>();
        for (Player p : run.players()) {
            if (DungeonAccess.participating(run, p) && !engine().inEncounter(p.getUniqueId())) {
                party.add(p);
            }
        }
        if (party.isEmpty()) {
            // A wipe can finish while every member is inside the reconnect grace period.
            run.bossRetry = 1;
            return;
        }
        if (wiki.creeper.harbor.boss.encounter.AnchorDuty.requiresRod(def.get())
                && !wiki.creeper.harbor.boss.encounter.AnchorDuty.hasRod(party)) {
            // A party may have entered with a single rod. Let its owner reconnect before failing.
            boolean first = !run.waitingForRod();
            int previous = run.bossRetry;
            run.bossRetry =
                    run.rodWaitSeconds(
                            System.currentTimeMillis(), mgr.balance().leaveKeepSeconds());
            if (run.bossRetry == 0) {
                mgr.end(run, DungeonEndEvent.Result.FAILED, "dungeon.end.no_rod", false);
            } else if (first || (previous > 10 && run.bossRetry <= 10)) {
                mgr.broadcast(
                        run,
                        "dungeon.boss.rod_wait",
                        Placeholder.unparsed("seconds", Integer.toString(run.bossRetry)));
            }
            return;
        }
        run.resetBossWait();
        Player leader =
                party.stream()
                        .filter(p -> p.getUniqueId().equals(run.leader))
                        .findFirst()
                        .orElse(party.getFirst());
        Location center = arena.get().at().getBlock().getLocation().add(0.5, 0, 0.5);
        var result =
                engine().startInstance(
                                def.get(), run.cell, center, leader.getUniqueId(), party, Map.of());
        if (result != StartResult.STARTED) {
            if (!retryable(result)) {
                mgr.log.warn("던전 보스 {} 시작 실패: {}", def.get().id(), result);
                mgr.abortRoom(run);
                return;
            }
            mgr.broadcast(run, "dungeon.boss.retry");
            run.bossRetry = 5;
            return;
        }
        run.encounter =
                engine().encounterOf(leader.getUniqueId()).map(EncounterInfo::id).orElse(null);
        if (run.encounter == null) {
            mgr.abortRoom(run);
            return;
        }
        mgr.broadcast(run, "dungeon.boss.start", Placeholder.parsed("boss", def.get().name()));
    }

    /** Recover only from conditions that may change while members wait or rejoin. */
    static boolean retryable(StartResult result) {
        return switch (result) {
            case NO_SLOT, BUSY, COOLDOWN, PARTY_SIZE -> true;
            default -> false;
        };
    }

    /** Once per second: pending restarts after a wipe or a failed start. */
    void second(DungeonRun run) {
        UUID active = run.encounter;
        if (active != null && engine().encounter(active).isEmpty()) {
            // A cancelled departure has no BossEncounterEndEvent. No wipe and no free clear.
            run.encounter = null;
            run.bossRetry = 5;
            mgr.broadcast(run, "dungeon.boss.retry");
            return;
        }
        if (run.waitingForRod()) {
            // Check equipment before checking the deadline, including on the last eligible tick.
            start(run);
        } else if (run.bossRetry > 0 && --run.bossRetry == 0) {
            start(run);
        } else if (run.bossRetry > 0 && run.bossRetry <= 3) {
            mgr.actionbar(
                    run,
                    "dungeon.boss.reset_in",
                    Placeholder.unparsed("seconds", String.valueOf(run.bossRetry)));
        }
    }

    /** Run ended while its boss fight is on: end the fight too. */
    void abort(DungeonRun run) {
        UUID id = run.encounter;
        run.encounter = null;
        if (id != null) {
            engine().forceEnd(id, EncounterState.FAILED);
        }
    }

    @EventHandler
    public void onEnd(BossEncounterEndEvent event) {
        UUID id = event.encounter().id();
        for (DungeonRun run : List.copyOf(mgr.runs())) {
            if (!id.equals(run.encounter)) {
                continue;
            }
            run.encounter = null;
            if (run.state != DungeonRun.State.RUNNING) {
                return;
            }
            if (event.result() == EncounterState.ABORTED) {
                mgr.abortRoom(run);
                return;
            }
            if (event.cleared()) {
                mgr.broadcast(
                        run,
                        "dungeon.boss.defeated",
                        Placeholder.parsed(
                                "boss",
                                mgr.api
                                        .content()
                                        .snapshot()
                                        .get(BossDef.TYPE, event.boss().id())
                                        .map(BossDef::name)
                                        .orElse("왕궁의 수호자")));
                mgr.rooms.done(run);
                return;
            }
            run.lives--;
            if (run.lives <= 0) {
                mgr.end(
                        run,
                        wiki.creeper.harbor.boss.api.event.DungeonEndEvent.Result.FAILED,
                        "dungeon.end.no_lives",
                        false);
                return;
            }
            mgr.broadcast(
                    run,
                    "dungeon.boss.wipe",
                    Placeholder.unparsed("lives", String.valueOf(run.lives)),
                    Placeholder.unparsed("seconds", String.valueOf(RESET_SECONDS)));
            run.bossRetry = RESET_SECONDS;
            return;
        }
    }
}
