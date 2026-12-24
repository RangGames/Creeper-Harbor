package wiki.creeper.harbor.fishing;

import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.OfflineAdmin;

record OfflineFishing(HarborApi api) implements OfflineAdmin {
    @Override
    public @Nullable Edit prepare(String[] a) {
        if (a.length < 4 || !a[0].equals("fishing") || !a[1].equals("pity")) return null;
        var fish =
                HarborId.tryParse(a[3].replaceFirst("^minecraft:", ""))
                        .flatMap(key -> api.content().snapshot().get(FishDef.TYPE, key));
        if (fish.isEmpty()) return (c, id, season, ledger) -> "등록된 어종이 아닙니다.";
        String key = fish.get().id().toString();
        return (c, id, season, ledger) -> {
            if (a.length == 6) {
                try (var ps =
                        c.prepareStatement(
                                "INSERT INTO pity_counter(uuid,season,fish_id,casts) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE casts=VALUES(casts)")) {
                    ps.setString(1, id.toString());
                    ps.setInt(2, season);
                    ps.setString(3, key);
                    ps.setInt(4, Integer.parseInt(a[5]));
                    ps.executeUpdate();
                }
            }
            try (var ps =
                    c.prepareStatement(
                            "SELECT casts FROM pity_counter WHERE uuid=? AND season=? AND fish_id=?")) {
                ps.setString(1, id.toString());
                ps.setInt(2, season);
                ps.setString(3, key);
                try (var rs = ps.executeQuery()) {
                    return key + " · 천장 카운터 " + (rs.next() ? rs.getInt(1) : 0);
                }
            }
        };
    }
}
