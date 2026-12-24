package wiki.creeper.harbor.npc;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.OfflineAdmin;
import wiki.creeper.harbor.npc.api.ReputationSource;
import wiki.creeper.harbor.npc.data.NpcRepository;
import wiki.creeper.harbor.npc.entity.NpcManager;
import wiki.creeper.harbor.npc.logic.AffinityMath;
import wiki.creeper.harbor.npc.logic.ReputationMath;
import wiki.creeper.harbor.npc.reputation.ReputationManager;

record OfflineNpc(HarborApi api, NpcManager npcs, ReputationManager reputation)
        implements OfflineAdmin {
    @Override
    public @Nullable Edit prepare(String[] a) {
        if (a.length < 4 || !a[0].equals("npc")) return null;
        if (a[1].equals("rep")) return reputationEdit(a);
        if (!a[1].equals("affinity")) return null;
        var def =
                HarborId.tryParse(a[3].replaceFirst("^minecraft:", ""))
                        .filter(key -> key.hasPrefix(NpcId.PREFIX))
                        .map(NpcId::new)
                        .filter(n -> npcs.def(n).isPresent());
        if (def.isEmpty()) return (c, id, season, ledger) -> "등록된 NPC가 아닙니다.";
        String npc = def.get().toString();
        return (c, id, season, ledger) -> {
            int points = 0;
            try (var ps =
                    c.prepareStatement(
                            "SELECT points FROM npc_affinity WHERE uuid=? AND season=? AND npc_id=? FOR UPDATE")) {
                ps.setString(1, id.toString());
                ps.setInt(2, season);
                ps.setString(3, npc);
                try (var rs = ps.executeQuery()) {
                    if (rs.next()) points = rs.getInt(1);
                }
            }
            if (a[4].equals("get")) return npc + " · 호감도 " + points;
            int amount = Integer.parseInt(a[5]);
            int next = AffinityMath.apply(a[4].equals("set") ? 0 : points, amount);
            try (var ps =
                    c.prepareStatement(
                            "INSERT INTO npc_affinity(uuid,season,npc_id,points) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE points=VALUES(points)")) {
                ps.setString(1, id.toString());
                ps.setInt(2, season);
                ps.setString(3, npc);
                ps.setInt(4, next);
                ps.executeUpdate();
            }
            return npc + " · 호감도 " + points + " → " + next;
        };
    }

    private Edit reputationEdit(String[] a) {
        var tiers = reputation.tiers();
        var day = api.time().gameDay();
        return (c, id, season, ledger) -> {
            int old;
            try (var ps =
                    c.prepareStatement(
                            "SELECT reputation FROM player_season WHERE uuid=? AND season=? FOR UPDATE")) {
                ps.setString(1, id.toString());
                ps.setInt(2, season);
                try (var rs = ps.executeQuery()) {
                    if (!rs.next()) return "이번 시즌 기록이 없습니다.";
                    old = rs.getInt(1);
                }
            }
            if (a[3].equals("get"))
                return "평판 " + old + " · 최고 " + NpcRepository.loadBest(c, id) + "단계";
            int amount = Integer.parseInt(a[4]);
            int next = ReputationMath.apply(old, amount);
            if (old != next) {
                if (!NpcRepository.insertReputation(
                        c,
                        id,
                        new SeasonId(season),
                        ReputationSource.ADMIN,
                        amount,
                        "admin:" + UUID.randomUUID(),
                        day)) throw new java.sql.SQLException("Duplicate reputation entry");
                try (var ps =
                        c.prepareStatement(
                                "UPDATE player_season SET reputation=? WHERE uuid=? AND season=?")) {
                    ps.setInt(1, next);
                    ps.setString(2, id.toString());
                    ps.setInt(3, season);
                    ps.executeUpdate();
                }
                NpcRepository.raiseBest(c, id, ReputationMath.tierFor(next, tiers));
            }
            return "평판 " + old + " → " + next;
        };
    }
}
