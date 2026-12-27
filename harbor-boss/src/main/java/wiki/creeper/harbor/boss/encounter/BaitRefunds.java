package wiki.creeper.harbor.boss.encounter;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.data.BossRepository;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.season.api.SeasonServices;

/**
 * Summon bait refunds: pending refund rows for encounters that took the bait but ended early or
 * were ABORTED, including restart recovery inside the closing transaction.
 */
final class BaitRefunds {

    private final EncounterManager mgr;
    private final HarborApi api;
    private final Set<UUID> resolving = new HashSet<>();

    BaitRefunds(EncounterManager mgr) {
        this.mgr = mgr;
        this.api = mgr.api();
    }

    /**
     * Restart recovery: inside the transaction that closes the encounter as ABORTED, inserts the
     * bait for the summoner as pending (not inserted again if already there). Done separately, a
     * failure after closing but before the refund would remove the basis for a retry (the RUNNING
     * row). Blocking, so call it on a DB thread.
     *
     * @return the summoner if a refund was inserted, otherwise null
     */
    @Nullable UUID refundBaitInTx(Connection c, BossRepository.Aborted a) throws SQLException {
        UUID leader = a.leader();
        String item = a.summonItem();
        if (leader == null || item == null) {
            return null;
        }
        ItemId id;
        try {
            id = new ItemId(HarborId.parse(item));
        } catch (IllegalArgumentException e) {
            mgr.log().warn("환급할 미끼 ID 형식이 틀렸습니다: {}", item);
            return null;
        }
        if (BaitCharge.paid(c, a.id(), 0)) return null;
        BaitCharge.refund(c, a.id(), leader, id);
        return leader;
    }

    /**
     * Retry only after the old encounter is detached; the inventory save itself may have failed.
     */
    void refundIfTaken(Encounter e) {
        if (!e.baitTaken) return;
        var _ =
                mgr.tasks()
                        .later(
                                1,
                                () -> {
                                    Player p = Bukkit.getPlayer(e.leader);
                                    if (p != null) mgr.rewards().deliverPending(p, false);
                                });
    }

    /** Announces and delivers a refund inserted by the restart recovery transaction (if online). */
    void notifyRefund(UUID leader) {
        Player p = Bukkit.getPlayer(leader);
        if (p != null) {
            api.messages().send(p, "boss.reward.bait_refund");
            mgr.rewards().deliverPending(p, false);
        }
    }

    @SuppressWarnings("ReferenceEquality") // Session identity, not just matching UUIDs.
    static boolean writable(HarborApi api, Player player) {
        UUID id = player.getUniqueId();
        return player.isOnline()
                && Bukkit.getPlayer(id) == player
                && api.players().get(id).isPresent()
                && !api.players().frozen(id);
    }

    /** Join, manual claim or a new summon retries a persisted, otherwise orphaned charge. */
    void resume(Player player, boolean notifyEmpty, Runnable deliver) {
        UUID owner = player.getUniqueId();
        if (!writable(api, player)) return;
        if (!BaitCharge.pending(player) || mgr.inEncounter(owner)) {
            deliver.run();
            return;
        }
        BaitCharge charge;
        try {
            charge = BaitCharge.read(player);
        } catch (IllegalArgumentException error) {
            mgr.log().warn("보스 미끼 차감 기록 확인 실패 {}", owner, error);
            deliver.run();
            return;
        }
        int season = SeasonServices.clock().current().value();
        if (!resolving.add(owner)) return;
        // A failed first save may have left the original bait in storage. Never create a refund
        // until the inventory without it, together with this exact charge, has committed.
        var recovery =
                api.players()
                        .saveNow(owner)
                        .thenCompose(
                                ignored -> api.database().async(c -> charge.resolve(c, season)));
        api.players().holdSession(owner, recovery);
        var _ =
                recovery.whenCompleteAsync(
                        (result, error) -> {
                            resolving.remove(owner);
                            if (error != null) {
                                mgr.log().warn("보스 미끼 환급 재시도 대기 {}", charge.encounter(), error);
                            }
                            if (!writable(api, player)) return;
                            if (error != null) {
                                if (notifyEmpty)
                                    api.messages().send(player, "boss.reward.unavailable");
                                return;
                            }
                            if (result != BaitCharge.Resolution.RUNNING) {
                                charge.clear(player);
                                api.players().saveSoon(owner);
                            }
                            if (result == BaitCharge.Resolution.REFUNDED) {
                                api.messages().send(player, "boss.reward.bait_refund");
                            }
                            deliver.run();
                        },
                        mgr.tasks().main());
    }
}
