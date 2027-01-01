package wiki.creeper.harbor.economy.service;

import java.sql.*;
import java.util.*;
import org.bukkit.Bukkit;

/** Season benefits and the shared five-minute rotation for the UI and the public API. */
final class AuctionPass {
    private AuctionPass() {}

    static final int SECONDS = 300;

    record Benefits(int slots, double listingRate, double saleRate) {}

    static Benefits apply(int tier, int slots, double listing, double sale) {
        return switch (tier) {
            case 2 -> new Benefits(slots + 5, 0, 0);
            case 1 -> new Benefits(slots + 3, 0, sale / 2);
            default -> new Benefits(slots, listing, sale);
        };
    }

    // Shop depends transitively on Economy. Resolve its public service through its owning loader.
    static int online(UUID player) {
        var manager = Bukkit.getServicesManager();
        for (var type : manager.getKnownServices()) {
            if (!type.getName().equals("wiki.creeper.harbor.shop.api.SeasonPassService")) continue;
            var service = manager.load(type);
            if (service == null) break;
            try {
                return (int) type.getMethod("premium", UUID.class).invoke(service, player);
            } catch (ReflectiveOperationException e) {
                Bukkit.getLogger()
                        .warning("Season pass lookup failed: " + e.getClass().getSimpleName());
                return -1;
            }
        }
        return Bukkit.getPluginManager().isPluginEnabled("Harbor-Shop") ? -1 : 0;
    }

    record Candidate(long id, String seller, int tier) {}

    // Input is ordered by listing id. A seller has one turn regardless of inventory size.
    static Map<Long, Integer> rotate(List<Candidate> rows, long window) {
        Map<Long, Integer> picks = new LinkedHashMap<>();
        for (int tier = 2; tier >= 1; tier--) {
            Map<String, List<Long>> grouped = new LinkedHashMap<>();
            for (var r : rows)
                if (r.tier() == tier)
                    grouped.computeIfAbsent(r.seller(), k -> new ArrayList<>()).add(r.id());
            var sellers = new ArrayList<>(grouped.values());
            int n = sellers.size();
            int take = Math.min(3, n);
            for (int i = 0; i < take; i++) {
                long turn = window * take + i;
                var ids = sellers.get(Math.floorMod(turn, n));
                picks.put(ids.get(Math.floorMod(Math.floorDiv(turn, n), ids.size())), tier);
            }
        }
        return Collections.unmodifiableMap(picks);
    }

    static Map<Long, Integer> select(
            Connection c, int season, String filter, List<String> args, long window)
            throws SQLException {
        String sql =
                "SELECT a.id,a.seller,p.premium FROM (SELECT id,seller"
                        + filter
                        + ") a JOIN season_pass p ON p.uuid=a.seller AND p.season=? AND p.premium IN (1,2) ORDER BY a.id DESC";
        var candidates = new ArrayList<Candidate>();
        try (var ps = c.prepareStatement(sql)) {
            ps.setInt(args.size() + 1, season);
            for (int i = 0; i < args.size(); i++) ps.setString(i + 1, args.get(i));
            try (var rs = ps.executeQuery()) {
                while (rs.next())
                    candidates.add(new Candidate(rs.getLong(1), rs.getString(2), rs.getInt(3)));
            }
        } catch (SQLException e) {
            if (e.getErrorCode() != 1146) throw e; // Servers without the optional Shop schema.
        }
        return rotate(candidates, window);
    }

    static String order(Map<Long, Integer> picks) {
        if (picks.isEmpty()) return "";
        StringBuilder order = new StringBuilder("CASE id ");
        int rank = 0;
        for (long id : picks.keySet())
            order.append(" WHEN ").append(id).append(" THEN ").append(rank++);
        return order.append(" ELSE 6 END, ").toString();
    }
}
