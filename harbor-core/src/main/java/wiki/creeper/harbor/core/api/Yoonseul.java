package wiki.creeper.harbor.core.api;

import java.sql.*;
import java.util.*;
import wiki.creeper.harbor.common.content.type.FishDef;

public final class Yoonseul {
    private Yoonseul() {}

    public static String model(FishDef d) {
        return d.model().replace("harbor:fish/", "harbor:fish/yoonseul/");
    }

    public static FishDef skin(FishDef f) {
        return new FishDef(
                f.id(),
                f.no(),
                "✦ " + f.name(),
                f.lore(),
                f.grade(),
                f.region(),
                f.area(),
                f.time(),
                f.weather(),
                f.moon(),
                f.bait(),
                f.jobTierMin(),
                f.unlockFlag(),
                f.sizeMin(),
                f.sizeMax(),
                f.basePrice(),
                f.weight(),
                f.releaseOnly(),
                model(f),
                f.season(),
                f.tags(),
                f.extra(),
                f.hintText());
    }

    public record Discovery(String name, long time, boolean personal) {}

    public static Map<String, Discovery> history(Connection c, UUID player) throws SQLException {
        Map<String, Discovery> rows = new HashMap<>();
        try (var ps =
                c.prepareStatement(
                        "SELECT f.species,f.catcher,f.found_ms,p.owner FROM yoonseul_first f LEFT JOIN yoonseul_personal p ON p.species=f.species AND p.owner=?")) {
            ps.setString(1, player.toString());
            try (var rs = ps.executeQuery()) {
                while (rs.next())
                    rows.put(
                            rs.getString(1),
                            new Discovery(rs.getString(2), rs.getLong(3), rs.getString(4) != null));
            }
        }
        return Map.copyOf(rows);
    }

    public record Found(boolean server, boolean personal) {}

    public static Found discover(Connection c, HarborItem.Fish fish) throws SQLException {
        String id = fish.species().toString();
        boolean first, personal;
        try (var ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO yoonseul_first(species,owner,catcher,found_ms) VALUES(?,?,?,?)")) {
            ps.setString(1, id);
            ps.setString(2, fish.catcher().uuid().toString());
            ps.setString(3, fish.catcher().name());
            ps.setLong(4, fish.caughtAt().toEpochMilli());
            first = ps.executeUpdate() == 1;
        }
        try (var ps =
                c.prepareStatement(
                        "INSERT IGNORE INTO yoonseul_personal(owner,species,found_ms) VALUES(?,?,?)")) {
            ps.setString(1, fish.catcher().uuid().toString());
            ps.setString(2, id);
            ps.setLong(3, fish.caughtAt().toEpochMilli());
            personal = ps.executeUpdate() == 1;
        }
        return new Found(first, personal);
    }
}
