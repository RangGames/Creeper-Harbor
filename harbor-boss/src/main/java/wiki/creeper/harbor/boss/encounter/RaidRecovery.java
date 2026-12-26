package wiki.creeper.harbor.boss.encounter;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.boss.data.BossProfile;

/** Same-server and cross-server raid returns share a single, success-only checkpoint. */
final class RaidRecovery {
    private RaidRecovery() {}

    static void restore(EncounterManager mgr, Player player) {
        var hp = mgr.api().players().get(player.getUniqueId());
        if (hp.isEmpty()) return;
        BossProfile.ReturnPoint point = hp.get().get(EncounterManager.PROFILE).returnPoint();
        if (point == null || !point.server().equals(mgr.serverId())) return;
        var _ = mgr.tasks().later(2, () -> attempt(mgr, player, point, 0));
    }

    private static boolean eligible(
            EncounterManager mgr, Player player, BossProfile.ReturnPoint point) {
        UUID id = player.getUniqueId();
        var players = mgr.api().players();
        return player.isOnline()
                && !players.frozen(id)
                && !mgr.inEncounter(id)
                && players.get(id)
                        .filter(h -> point.equals(h.get(EncounterManager.PROFILE).returnPoint()))
                        .isPresent();
    }

    private static void attempt(
            EncounterManager mgr, Player player, BossProfile.ReturnPoint point, int attempt) {
        if (!eligible(mgr, player, point)) return;
        var world =
                attempt == 0
                        ? mgr.items().world(point.world())
                        : mgr.items()
                                .world("harbor_main")
                                .or(() -> mgr.items().world(point.world()));
        if (world.isEmpty()) {
            retry(mgr, player, point, attempt);
            return;
        }
        Location from =
                attempt == 0
                        ? new Location(
                                world.get(),
                                point.x(),
                                point.y(),
                                point.z(),
                                point.yaw(),
                                point.pitch())
                        : world.get().getSpawnLocation();
        // Check the session and the target again after chunk loading; never move a later session.
        var _ =
                world.get()
                        .getChunkAtAsync(from)
                        .orTimeout(10, TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (chunk, err) -> {
                                    if (!eligible(mgr, player, point)) return;
                                    if (err == null && chunk != null && !player.isDead()) {
                                        var landing = ReturnLanding.near(from);
                                        if (landing.isPresent()) {
                                            var at = landing.get();
                                            if (player.isInsideVehicle()) player.leaveVehicle();
                                            if (player.teleport(at)
                                                    && player.getWorld().equals(at.getWorld())
                                                    && BossItems.loc(player).distanceSquared(at) < 1
                                                    && eligible(mgr, player, point)) {
                                                player.setFallDistance(0);
                                                var players = mgr.api().players();
                                                var hp = players.get(player);
                                                hp.set(
                                                        EncounterManager.PROFILE,
                                                        hp.get(EncounterManager.PROFILE)
                                                                .withReturn(null));
                                                players.saveSoon(player.getUniqueId());
                                                return;
                                            }
                                        }
                                    }
                                    retry(mgr, player, point, attempt);
                                },
                                mgr.tasks().main());
    }

    private static void retry(
            EncounterManager mgr, Player player, BossProfile.ReturnPoint point, int attempt) {
        if (attempt < 2) {
            var _ = mgr.tasks().later(20, () -> attempt(mgr, player, point, attempt + 1));
        } else {
            mgr.log().warn("레이드 귀환 위치를 유지합니다 · {}", player.getUniqueId());
            mgr.api().messages().send(player, "boss.instance.move_failed");
        }
    }
}
