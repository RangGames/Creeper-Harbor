package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FleetService.Catch;

/** Fleet row is locked by the caller before any progress or payment is written. */
final class FleetContracts {
    private FleetContracts() {}

    record Goal(String code, int amount, int reward) {}

    static final List<Goal> DAILY =
            List.of(
                    new Goal("어종", 10, 30),
                    new Goal("요리", 15, 30),
                    new Goal("채집", 20, 30),
                    new Goal("낚시", 25, 30),
                    new Goal("협동", 3, 50));
    static final List<Goal> WEEKLY =
            List.of(
                    new Goal("해역", 5, 200),
                    new Goal("토벌", 3, 300),
                    new Goal("발굴", 5, 200),
                    new Goal("어종", 24, 200),
                    new Goal("채집", 90, 200),
                    new Goal("요리", 45, 200),
                    new Goal("낚시", 120, 200));
    static final List<Goal> SPECIAL = List.of(new Goal("전설", 10, 500), new Goal("전시", 100, 1000));
    static final int WEEK_LIMIT = 1250;

    static List<Goal> draw(UUID id, int period, int active) {
        var deck = new ArrayList<>(period > 0 ? DAILY : WEEKLY);
        if (active < 2) deck.removeIf(g -> g.code.equals("협동"));
        Collections.shuffle(
                deck,
                new Random(
                        id.getLeastSignificantBits()
                                ^ id.getMostSignificantBits()
                                ^ ((long) period * 1000003)));
        return deck.subList(0, period > 0 ? 3 : 5).stream()
                .map(
                        g -> {
                            int target =
                                    switch (g.code) {
                                        case "협동" -> Math.min(active, 3);
                                        case "해역" -> Math.min(5, 2 + active);
                                        case "어종" ->
                                                Math.min(
                                                        g.amount,
                                                        Math.max(4, g.amount * (active + 1) / 4));
                                        default ->
                                                Math.max(
                                                        1,
                                                        (int)
                                                                Math.ceil(
                                                                        g.amount
                                                                                * Math.sqrt(
                                                                                        Math.min(
                                                                                                        active,
                                                                                                        18)
                                                                                                / 3.0)));
                                    };
                            return new Goal(g.code, target, g.reward);
                        })
                .toList();
    }

    record Row(int period, String code, int target, int progress, int reward) {}

    static List<Row> rows(Connection c, UUID id, int day, boolean lock) throws SQLException {
        var list = new ArrayList<Row>();
        try (var p =
                        prepare(
                                c,
                                "SELECT period,code,target,progress,reward FROM social_fleet_contract WHERE fleet=? AND period IN (?, ?, 0) ORDER BY period DESC,code"
                                        + (lock ? " FOR UPDATE" : ""),
                                id,
                                day,
                                -week(day));
                var r = p.executeQuery()) {
            while (r.next())
                list.add(
                        new Row(
                                r.getInt(1),
                                r.getString(2),
                                r.getInt(3),
                                r.getInt(4),
                                r.getInt(5)));
        }
        return list;
    }

    static List<Row> board(Connection c, UUID id, int day) throws SQLException {
        var rows = rows(c, id, day, true);
        if (rows.size() == 10) return rows;
        int active =
                Math.max(
                        1,
                        (int)
                                num(
                                        c,
                                        "SELECT COUNT(*) FROM social_crew WHERE fleet=? AND active_day BETWEEN ? AND ? FOR UPDATE",
                                        id,
                                        day - 6,
                                        day));
        for (int period : new int[] {day, -week(day), 0}) {
            if (rows.stream().anyMatch(r -> r.period == period)) continue;
            for (Goal g : period == 0 ? SPECIAL : draw(id, period, active)) {
                update(
                        c,
                        "INSERT INTO social_fleet_contract(fleet,period,code,target,reward) VALUES(?,?,?,?,?)",
                        id,
                        period,
                        g.code,
                        g.amount,
                        g.reward);
            }
        }
        return rows(c, id, day, true);
    }

    static String label(String code) {
        return switch (code) {
            case "어종" -> "서로 다른 어종 낚기";
            case "협동" -> "오늘 낚시한 선원 수";
            case "해역" -> "서로 다른 해역 방문";
            case "발굴" -> "무인도 발굴";
            case "전설" -> "전설·신화 낚기";
            case "전시" -> "공동 수족관 등록";
            default -> code;
        };
    }

    static boolean mature(Connection c, UUID actor, long now) throws SQLException {
        return num(c, "SELECT UNIX_TIMESTAMP(joined_at) FROM social_crew WHERE uuid=?", actor)
                        * 1000L
                <= now - 86400000L;
    }

    record Bonus(int regular, int special) {}

    static Bonus advance(
            Connection c,
            Crew m,
            UUID actor,
            int day,
            String task,
            int amount,
            @Nullable Catch fish,
            String region,
            boolean eligible)
            throws SQLException {
        UUID id = m.id();
        int regular = 0, special = 0;
        for (Row r : board(c, id, day)) {
            if (r.progress >= r.target) continue;
            int delta = amount;
            String distinct = "";
            switch (r.code) {
                case "해역" -> {
                    if (!task.equals("해역") || region.isBlank()) continue;
                    distinct = region;
                }
                case "협동" -> {
                    if (fish == null) continue;
                    distinct = actor.toString();
                }
                case "어종" -> {
                    if (fish == null) continue;
                    distinct = fish.species();
                }
                case "전설" -> {
                    if (fish == null || !fish.legendary()) continue;
                    delta = 1;
                }
                case "전시" -> {
                    if (fish == null) continue;
                    delta =
                            (int) num(c, "SELECT COUNT(*) FROM social_fleet_tank WHERE fleet=?", id)
                                    - r.progress;
                }
                default -> {
                    if (!task.equals(r.code)) continue;
                }
            }
            if (!distinct.isEmpty()) {
                if (update(
                                c,
                                "INSERT IGNORE INTO social_fleet_unique VALUES(?,?,?,?)",
                                id,
                                r.period,
                                r.code,
                                distinct)
                        == 0) continue;
                delta = 1;
            }
            delta = Math.min(delta, r.target - r.progress);
            if (delta <= 0) continue;
            update(
                    c,
                    "UPDATE social_fleet_contract SET progress=progress+? WHERE fleet=? AND period=? AND code=?",
                    delta,
                    id,
                    r.period,
                    r.code);
            if (eligible)
                update(
                        c,
                        "INSERT INTO social_fleet_work VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE amount=amount+VALUES(amount)",
                        id,
                        r.period,
                        r.code,
                        actor,
                        delta);
            if (r.progress + delta < r.target) continue;
            if (r.period == 0) special += r.reward;
            else regular += r.reward;
            update(
                    c,
                    "INSERT INTO social_fleet_wallet(uuid,tokens) SELECT w.actor,? + LEAST(w.amount,?) FROM social_fleet_work w JOIN social_crew m ON m.uuid=w.actor AND m.fleet=w.fleet WHERE w.fleet=? AND w.period=? AND w.code=? AND UNIX_TIMESTAMP(m.joined_at)<=? ON DUPLICATE KEY UPDATE tokens=tokens+VALUES(tokens)",
                    r.reward / 5,
                    r.reward / 5,
                    id,
                    r.period,
                    r.code,
                    System.currentTimeMillis() / 1000 - 86400);
            log(c, id, actor, "의뢰", label(r.code) + " 완료 · 보급점 +" + r.reward);
        }
        return new Bonus(regular, special);
    }
}
