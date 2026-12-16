package wiki.creeper.harbor.social.gather;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.PlayerComponent;

/** Immutable per-player activity. Expired positions are dropped on load and harvest. */
public record Activity(
        Map<String, Long> sites, long fish, long cook, long gather, long explore, long collect) {
    public Activity {
        sites = Map.copyOf(sites);
    }

    static final Activity EMPTY = new Activity(Map.of(), 0, 0, 0, 0, 0);
    public static final PlayerComponent<Activity> DATA =
            new PlayerComponent<>(
                    "gathering",
                    (c, id, season) -> {
                        try (var s =
                                c.prepareStatement(
                                        "SELECT sites,fishing,cooking,gathering,exploring,collecting FROM social_gathering WHERE uuid=?")) {
                            s.setObject(1, id);
                            try (var rs = s.executeQuery()) {
                                if (!rs.next()) return EMPTY;
                                return new Activity(
                                        decode(rs.getString(1), System.currentTimeMillis()),
                                        rs.getLong(2),
                                        rs.getLong(3),
                                        rs.getLong(4),
                                        rs.getLong(5),
                                        rs.getLong(6));
                            }
                        }
                    },
                    (c, id, season, a) -> {
                        try (var s =
                                c.prepareStatement(
                                        "INSERT INTO social_gathering(uuid,sites,fishing,cooking,gathering,exploring,collecting) VALUES(?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE sites=VALUES(sites), fishing=VALUES(fishing), cooking=VALUES(cooking), gathering=VALUES(gathering), exploring=VALUES(exploring), collecting=VALUES(collecting)")) {
                            s.setObject(1, id);
                            s.setString(2, a.encode());
                            s.setLong(3, a.fish);
                            s.setLong(4, a.cook);
                            s.setLong(5, a.gather);
                            s.setLong(6, a.explore);
                            s.setLong(7, a.collect);
                            s.executeUpdate();
                        }
                    });

    String encode() {
        var out = new StringBuilder();
        sites.forEach((pos, time) -> out.append(pos).append('=').append(time).append(';'));
        return out.toString();
    }

    static Map<String, Long> decode(String raw, long now) {
        Map<String, Long> result = new HashMap<>();
        for (String entry : raw.split(";", -1)) {
            int i = entry.indexOf('=');
            if (i < 1) continue;
            long until = Long.parseLong(entry.substring(i + 1));
            if (until > now) result.put(entry.substring(0, i), until);
        }
        return result;
    }

    boolean ready(String pos, long now) {
        return sites.getOrDefault(pos, 0L) <= now;
    }

    Activity harvest(String pos, long now, long until) {
        var next = new HashMap<>(sites);
        next.values().removeIf(t -> t <= now);
        next.put(pos, until);
        return new Activity(next, fish, cook, gather + 1, explore, collect);
    }

    public static void record(
            HarborApi api, UUID id, int fish, int cook, int explore, int collect) {
        api.players()
                .get(id)
                .ifPresent(
                        hp -> {
                            var a = hp.get(DATA);
                            hp.set(
                                    DATA,
                                    new Activity(
                                            a.sites,
                                            a.fish + fish,
                                            a.cook + cook,
                                            a.gather,
                                            a.explore + explore,
                                            a.collect + collect));
                        });
    }

    public void facts(Map<String, String> out) {
        out.put("fish", Long.toString(fish));
        out.put("cook", Long.toString(cook));
        out.put("gather", Long.toString(gather));
        out.put("explore", Long.toString(explore));
        out.put("collect", Long.toString(collect));
    }
}
