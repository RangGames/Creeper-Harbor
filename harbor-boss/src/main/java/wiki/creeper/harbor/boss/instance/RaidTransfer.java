package wiki.creeper.harbor.boss.instance;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.slf4j.Logger;
import wiki.creeper.harbor.boss.data.BossProfile;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.boss.encounter.BossItems;
import wiki.creeper.harbor.boss.encounter.EncounterManager;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.task.Tasks;

/** Save the outbound party's return positions before asking the proxy to move them. */
record RaidTransfer(HarborApi api, Tasks tasks, Logger log, BossItems items) {
    void move(List<UUID> roster, InstanceManager.SlotOffer offer) {
        // Save the location before leaving (where to return), move after the save finishes
        List<UUID> party = new ArrayList<>();
        for (UUID u : roster) {
            Player p = Bukkit.getPlayer(u);
            if (p == null) {
                continue;
            }
            party.add(u);
            Location at = BossItems.loc(p);
            BossProfile.ReturnPoint point =
                    new BossProfile.ReturnPoint(
                            api.infra().serverId(),
                            items.worldId(at.getWorld()),
                            at.getX(),
                            at.getY(),
                            at.getZ(),
                            at.getYaw(),
                            at.getPitch());
            HarborPlayer hp = api.players().get(p);
            hp.set(EncounterManager.PROFILE, hp.get(EncounterManager.PROFILE).withReturn(point));
        }
        if (party.isEmpty()) {
            return;
        }
        var season = api.players().get(party.getFirst()).map(HarborPlayer::season).orElse(null);
        Map<UUID, BossProfile> profiles = new HashMap<>();
        for (UUID u : party) {
            api.players().get(u).ifPresent(h -> profiles.put(u, h.get(EncounterManager.PROFILE)));
        }
        if (season == null) {
            return;
        }
        var _ =
                api.database()
                        .asyncVoid(
                                c -> {
                                    for (Map.Entry<UUID, BossProfile> e : profiles.entrySet()) {
                                        BossRepository.saveProfile(
                                                c, e.getKey(), season, e.getValue());
                                    }
                                })
                        .thenComposeAsync(
                                v ->
                                        // Hosted here: the party is already on this server and the
                                        // confirmed reservation teleports it into the cell
                                        offer.server().equals(api.infra().serverId())
                                                ? java.util.concurrent.CompletableFuture
                                                        .completedFuture(
                                                                new wiki.creeper.harbor.common.proxy
                                                                        .ProxyMessages.MoveResult(
                                                                        offer.requestId(),
                                                                        party.getFirst(),
                                                                        true,
                                                                        ""))
                                                : api.proxy()
                                                        .requestInstance(
                                                                party,
                                                                offer.server(),
                                                                offer.requestId()),
                                tasks.main())
                        .thenAcceptAsync(
                                r -> {
                                    if (!r.ok()) {
                                        log.warn(
                                                "인스턴스 이동 일부 실패 {}: {}",
                                                offer.requestId(),
                                                r.reason());
                                        for (UUID u : party) {
                                            Player online = Bukkit.getPlayer(u);
                                            if (online != null)
                                                api.messages()
                                                        .send(online, "boss.instance.move_failed");
                                        }
                                    }
                                },
                                tasks.main())
                        .exceptionally(
                                err -> {
                                    log.warn(
                                            "인스턴스 이동 요청 실패 {}: {}",
                                            offer.requestId(),
                                            String.valueOf(err.getMessage()));
                                    return null;
                                });
    }

    /** A player still in transit when the host closed the reservation has no arena to enter. */
    void returnLate(Player player) {
        UUID id = player.getUniqueId();
        var hp = api.players().get(id);
        if (hp.isEmpty() || api.players().frozen(id)) return;
        var point = hp.get().get(EncounterManager.PROFILE).returnPoint();
        if (point == null || point.server().equals(api.infra().serverId())) return;
        api.messages().send(player, "boss.instance.move_failed");
        var _ = api.proxy().requestMove(id, point.server(), "boss_return");
    }

    /** A raid hosted on the party's own server: back to where the player was before it. */
    void returnLocal(Player p) {
        HarborPlayer hp = api.players().get(p);
        BossProfile profile = hp.get(EncounterManager.PROFILE);
        BossProfile.ReturnPoint point = profile.returnPoint();
        if (point == null) {
            return;
        }
        items.world(point.world())
                .ifPresent(
                        w ->
                                BossItems.teleport(
                                        p,
                                        new Location(
                                                w,
                                                point.x(),
                                                point.y(),
                                                point.z(),
                                                point.yaw(),
                                                point.pitch())));
        BossProfile cleared = profile.withReturn(null);
        hp.set(EncounterManager.PROFILE, cleared);
        UUID uuid = p.getUniqueId();
        var season = hp.season();
        var _ = api.database().asyncVoid(c -> BossRepository.saveProfile(c, uuid, season, cleared));
    }
}
