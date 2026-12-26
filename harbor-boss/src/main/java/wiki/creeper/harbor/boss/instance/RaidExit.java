package wiki.creeper.harbor.boss.instance;

import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/** The pier stays reserved through the result screen, until return is requested for each member. */
final class RaidExit {
    private final HarborApi api;
    private final Tasks tasks;
    private final EncounterManager encounters;
    private final RaidLandings landings;
    private final RaidTransfer transfer;
    private final Logger log;
    private final Map<UUID, UUID> returning = new HashMap<>();

    RaidExit(
            HarborApi api,
            Tasks tasks,
            EncounterManager encounters,
            RaidLandings landings,
            RaidTransfer transfer,
            Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.encounters = encounters;
        this.landings = landings;
        this.transfer = transfer;
        this.log = log;
    }

    boolean pending(UUID id) {
        return returning.containsKey(id);
    }

    static int rejoinSeconds(int configured, int heldTicks) {
        return Math.max(0, Math.min(configured, Math.ceilDiv(heldTicks, 20)));
    }

    /** Use the same ordered Redis connection for quit and end. A stale SET cannot follow DEL. */
    void quit(UUID player) {
        var balance = encounters.balance();
        int ttl = rejoinSeconds(balance.rejoinTtlSeconds(), balance.slotHoldTicks());
        if (ttl == 0 || pending(player) || Bukkit.isStopping()) return;
        try {
            var _ =
                    api.redis()
                            .connection()
                            .async()
                            .set(
                                    InstanceManager.REJOIN_PREFIX + player,
                                    api.infra().serverId(),
                                    io.lettuce.core.SetArgs.Builder.ex(ttl))
                            .exceptionally(
                                    error -> {
                                        log.warn("레이드 재접속 등록에 실패했습니다", error);
                                        return "";
                                    });
        } catch (RuntimeException error) {
            log.warn("레이드 재접속 연결에 실패했습니다", error);
        }
    }

    void clearRejoins(Collection<UUID> members) {
        if (members.isEmpty()) return;
        String[] keys =
                members.stream()
                        .map(id -> InstanceManager.REJOIN_PREFIX + id)
                        .toArray(String[]::new);
        try {
            var _ =
                    api.redis()
                            .connection()
                            .async()
                            .del(keys)
                            .exceptionally(
                                    error -> {
                                        log.warn("레이드 재접속 예약을 해제하지 못했습니다", error);
                                        return 0L;
                                    });
        } catch (RuntimeException error) {
            log.warn("레이드 재접속 연결에 실패했습니다", error);
        }
    }

    void ended(UUID encounter, Map<UUID, String> origins, Collection<UUID> members) {
        clearRejoins(members);
        for (UUID id : members) {
            if (returning.putIfAbsent(id, encounter) != null) continue;
            var _ =
                    tasks.later(
                            200,
                            () -> {
                                if (!returning.remove(id, encounter) || encounters.inEncounter(id))
                                    return;
                                landings.release(id);
                                var p = Bukkit.getPlayer(id);
                                if (p == null || !p.isOnline()) return;
                                String origin = origins.get(id);
                                if (api.infra().serverId().equals(origin))
                                    encounters.returnFromRaid(p);
                                else transfer.sendHome(p, origin, 0);
                            });
            var player = Bukkit.getPlayer(id);
            if (player != null && player.isOnline()) {
                landings.returnToPier(player);
                api.messages().send(player, "boss.instance.returning");
            }
        }
    }
}
