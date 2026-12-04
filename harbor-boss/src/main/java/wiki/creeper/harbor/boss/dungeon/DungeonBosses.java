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
import wiki.creeper.harbor.boss.api.EncounterInfo;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.api.event.BossEncounterEndEvent;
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
        if (run.state != DungeonRun.State.RUNNING || run.roomCleared) {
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
            mgr.log.warn("던전 보스 방 {}에 보스 정의나 경기장 표식이 없어 건너뜁니다", room.def().structure());
            mgr.rooms.done(run);
            return;
        }
        List<Player> party = new ArrayList<>();
        for (Player p : run.players()) {
            if (!engine().inEncounter(p.getUniqueId())) {
                party.add(p);
            }
        }
        if (party.isEmpty()) {
            return;
        }
        Player leader =
                party.stream()
                        .filter(p -> p.getUniqueId().equals(run.leader))
                        .findFirst()
                        .orElse(party.getFirst());
        Location center = arena.get().at().getBlock().getLocation().add(0.5, 0, 0.5);
        var result =
                engine().startInstance(def.get(), 0, center, leader.getUniqueId(), party, Map.of());
        if (result != wiki.creeper.harbor.boss.api.BossService.StartResult.STARTED) {
            mgr.log.warn("던전 보스 {} 시작 실패: {}", def.get().id(), result);
            mgr.broadcast(run, "dungeon.boss.retry");
            run.bossRetry = 5;
            return;
        }
        run.encounter =
                engine().encounterOf(leader.getUniqueId()).map(EncounterInfo::id).orElse(null);
        mgr.broadcast(run, "dungeon.boss.start", Placeholder.parsed("boss", def.get().name()));
    }

    /** Once per second: pending restarts after a wipe or a failed start. */
    void second(DungeonRun run) {
        if (run.bossRetry > 0 && --run.bossRetry == 0) {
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
            if (event.cleared()) {
                mgr.broadcast(
                        run,
                        "dungeon.boss.defeated",
                        Placeholder.parsed("boss", run.current().def().name()));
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
