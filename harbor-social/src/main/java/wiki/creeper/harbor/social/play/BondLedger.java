package wiki.creeper.harbor.social.play;

import java.sql.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.social.Pair;

/** All writes are serialized by the same ordered player locks as FriendStore. */
final class BondLedger {
    private BondLedger() {}

    static final List<Integer> THRESHOLDS = List.of(0, 20, 60, 140, 300);
    static final int DAILY = 20;

    record Task(int id, String key, int goal, int points, int limit) {}

    static final List<Task> TASKS =
            List.of(
                    new Task(1, "낚시", 10, 1, 20),
                    new Task(2, "식사", 1, 4, 1),
                    new Task(3, "협동낚시", 1, 5, 3),
                    new Task(4, "항해", 1, 4, 1),
                    new Task(5, "교류", 1, 2, 1));

    record Note(String key, int task, int gain, int total) {}

    record Prize(UUID owner, String ref, String kind) {}

    record Outcome(List<Note> lines, List<Prize> prizes) {
        Outcome(String message) {
            this(List.of(new Note(message, 0, 0, 0)), List.of());
        }

        static final Outcome NONE = new Outcome(List.of(), List.of());
    }

    static PreparedStatement prepare(Connection c, String sql, @Nullable Object... args)
            throws SQLException {
        var p = c.prepareStatement(sql);
        try {
            for (int i = 0; i < args.length; i++) p.setObject(i + 1, args[i]);
            return p;
        } catch (SQLException ex) {
            p.close();
            throw ex;
        }
    }

    static int write(Connection c, String sql, @Nullable Object... args) throws SQLException {
        try (var p = prepare(c, sql, args)) {
            return p.executeUpdate();
        }
    }

    static long value(Connection c, String sql, @Nullable Object... args) throws SQLException {
        try (var p = prepare(c, sql, args);
                var rs = p.executeQuery()) {
            return rs.next() ? rs.getLong(1) : 0;
        }
    }

    static int level(long points) {
        int lv = 1;
        while (lv < THRESHOLDS.size() && points >= THRESHOLDS.get(lv)) lv++;
        return lv;
    }

    static boolean blocked(Connection c, UUID a, UUID b) throws SQLException {
        return a.equals(b)
                || value(
                                c,
                                "SELECT 1 FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?)",
                                a,
                                b,
                                b,
                                a)
                        != 0;
    }

    static long points(Connection c, Pair pair) throws SQLException {
        return value(
                c,
                "SELECT MAX(points) FROM (SELECT points FROM social_friend WHERE a=? AND b=? UNION ALL SELECT points FROM social_bond WHERE a=? AND b=?) f",
                pair.a(),
                pair.b(),
                pair.a(),
                pair.b());
    }

    private static void lock(Connection c, UUID player) throws SQLException {
        if (value(c, "SELECT 1 FROM players WHERE uuid=? FOR UPDATE", player) == 0)
            throw new SQLException("Unknown companion account");
    }

    static boolean deliver(Connection c, Prize prize, SqlConsumer mail) throws SQLException {
        if (write(
                        c,
                        "UPDATE social_companion_reward SET sent=1 WHERE uuid=? AND ref_id=? AND sent=0",
                        prize.owner,
                        prize.ref)
                == 0) return false;
        mail.accept(c);
        return true;
    }

    private static void queue(
            Connection c, List<Prize> prizes, UUID player, String ref, String kind)
            throws SQLException {
        if (write(
                        c,
                        "INSERT IGNORE INTO social_companion_reward(uuid,ref_id,prize) VALUES(?,?,?)",
                        player,
                        ref,
                        kind)
                > 0) prizes.add(new Prize(player, ref, kind));
    }

    static List<Prize> pending(Connection c, UUID player) throws SQLException {
        List<Prize> prizes = new ArrayList<>();
        try (var p =
                        prepare(
                                c,
                                "SELECT ref_id,prize FROM social_companion_reward WHERE uuid=? AND sent=0",
                                player);
                var r = p.executeQuery()) {
            while (r.next()) prizes.add(new Prize(player, r.getString(1), r.getString(2)));
        }
        return prizes;
    }

    private static void rewardIfReady(
            Connection c, List<Prize> prizes, UUID player, int day, Task task) throws SQLException {
        if (value(
                        c,
                        "SELECT 1 FROM social_companion_quest WHERE uuid=? AND day_id=? AND task=? AND chosen AND progress>=?",
                        player,
                        day,
                        task.id,
                        task.goal)
                > 0) queue(c, prizes, player, "quest:" + day + ":" + task.id, "quest");
    }

    static Outcome select(Connection c, UUID player, int day, int slot) throws SQLException {
        if (slot < 1 || slot > TASKS.size()) return new Outcome("invalid");
        lock(c, player);
        if (value(
                        c,
                        "SELECT 1 FROM social_companion_quest WHERE uuid=? AND day_id=? AND task=? AND chosen",
                        player,
                        day,
                        slot)
                > 0) return new Outcome("duplicate");
        if (value(
                        c,
                        "SELECT COUNT(*) FROM social_companion_quest WHERE uuid=? AND day_id=? AND chosen",
                        player,
                        day)
                >= 2) return new Outcome("full");
        Task task = TASKS.get(slot - 1);
        write(
                c,
                "INSERT INTO social_companion_quest(uuid,day_id,task,chosen) VALUES(?,?,?,1) ON DUPLICATE KEY UPDATE chosen=1",
                player,
                day,
                slot);
        List<Prize> prizes = new ArrayList<>();
        rewardIfReady(c, prizes, player, day, task);
        return new Outcome(
                List.of(new Note(prizes.isEmpty() ? "selected" : "completed", slot, 0, 0)), prizes);
    }

    private static void progress(
            Connection c, List<Prize> prizes, UUID player, int day, Task task, @Nullable UUID event)
            throws SQLException {
        if (event != null) {
            if (write(
                            c,
                            "INSERT IGNORE INTO social_companion_catch(uuid,catch_id,day_id) VALUES(?,?,?)",
                            player,
                            event,
                            day)
                    == 0) return;
            if (value(
                            c,
                            "SELECT COUNT(*) FROM social_companion_catch WHERE uuid=? AND day_id=?",
                            player,
                            day)
                    <= 3) queue(c, prizes, player, "catch:" + event, "catch");
        }
        write(
                c,
                "INSERT INTO social_companion_quest(uuid,day_id,task,progress) VALUES(?,?,?,1) ON DUPLICATE KEY UPDATE progress=LEAST(progress+1,?)",
                player,
                day,
                task.id,
                task.goal);
        rewardIfReady(c, prizes, player, day, task);
    }

    // Serialize the whole crew in the same UUID order as two-player activities.
    static Map<Pair, Outcome> haul(Connection c, List<UUID> crew, String detail, int day, long now)
            throws SQLException {
        var ids = crew.stream().distinct().sorted(Comparator.comparing(UUID::toString)).toList();
        if (ids.size() < 2 || ids.size() > TeamHaul.CAPACITY || ids.size() != crew.size())
            return Map.of();
        for (UUID id : ids) lock(c, id);
        Map<Pair, Outcome> result = new LinkedHashMap<>();
        for (int i = 0; i < ids.size(); i++) {
            UUID a = ids.get(i);
            if (value(c, "SELECT 1 FROM social_companion_optout WHERE uuid=?", a) > 0)
                return Map.of();
            for (int j = i + 1; j < ids.size(); j++) {
                UUID b = ids.get(j);
                if (blocked(c, a, b)) return Map.of();
                result.put(Pair.of(a, b), Outcome.NONE);
            }
        }
        for (var entry : result.entrySet()) {
            Pair pair = entry.getKey();
            entry.setValue(credit(c, pair.a(), pair.b(), "협동낚시", detail, day, now));
        }
        return result;
    }

    static Outcome credit(
            Connection c,
            UUID actor,
            UUID partner,
            String activity,
            String detail,
            int day,
            long now)
            throws SQLException {
        Task task = TASKS.stream().filter(t -> t.key.equals(activity)).findFirst().orElse(null);
        if (task == null || actor.equals(partner)) return Outcome.NONE;
        var pair = Pair.of(actor, partner);
        UUID a = pair.a(), b = pair.b();
        lock(c, a);
        lock(c, b);
        if (blocked(c, a, b)
                || value(
                                c,
                                "SELECT 1 FROM social_companion_optout WHERE uuid IN (?,?) LIMIT 1",
                                a,
                                b)
                        > 0) return Outcome.NONE;
        UUID event = null;
        if (task.id == 3) {
            int split = detail.indexOf('|');
            if (split != 36) return Outcome.NONE;
            try {
                event = UUID.fromString(detail.substring(0, split));
            } catch (IllegalArgumentException badEvent) {
                return Outcome.NONE;
            }
            detail = detail.substring(split + 1);
        }
        int count =
                (int)
                        value(
                                c,
                                "SELECT amount FROM social_bond_day WHERE a=? AND b=? AND day_id=? AND task=?",
                                a,
                                b,
                                day,
                                task.id);
        if (event == null && count >= task.limit) {
            if (task.id != 1
                    || value(
                                    c,
                                    "SELECT progress FROM social_companion_quest WHERE uuid=? AND day_id=? AND task=?",
                                    actor,
                                    day,
                                    task.id)
                            >= task.goal) return Outcome.NONE;
        }
        int earned =
                (int)
                        value(
                                c,
                                "SELECT SUM(points) FROM social_bond_day WHERE a=? AND b=? AND day_id=?",
                                a,
                                b,
                                day);
        int gain = count >= task.limit ? 0 : Math.min(task.points, Math.max(0, DAILY - earned));
        if (detail.codePointCount(0, detail.length()) > 255)
            detail = detail.substring(0, detail.offsetByCodePoints(0, 255));
        if (write(
                        c,
                        "INSERT IGNORE INTO social_bond_memory(a,b,day_id,task,detail,catch_id) VALUES(?,?,?,?,?,?)",
                        a,
                        b,
                        day,
                        task.id,
                        detail,
                        event)
                == 0) return Outcome.NONE;
        write(
                c,
                "INSERT INTO social_bond_day(a,b,day_id,task,amount,points,touched) VALUES(?,?,?,?,1,?,?) ON DUPLICATE KEY UPDATE amount=amount+1,points=points+VALUES(points),touched=VALUES(touched)",
                a,
                b,
                day,
                task.id,
                gain,
                now);
        var prizes = new ArrayList<Prize>();
        progress(c, prizes, actor, day, task, event);
        if (task.id != 1) progress(c, prizes, partner, day, task, event);
        // Hearts may update friendship points without locking either player.
        long oldFriend =
                value(c, "SELECT points FROM social_friend WHERE a=? AND b=? FOR UPDATE", a, b);
        long before =
                Math.max(
                        oldFriend,
                        value(
                                c,
                                "SELECT points FROM social_bond WHERE a=? AND b=? FOR UPDATE",
                                a,
                                b));
        long total = before + gain;
        write(
                c,
                "INSERT INTO social_bond(a,b,points) VALUES(?,?,?) ON DUPLICATE KEY UPDATE points=VALUES(points)",
                a,
                b,
                total);
        write(c, "UPDATE social_friend SET points=? WHERE a=? AND b=?", total, a, b);
        var lines = new ArrayList<Note>();
        int lv = level(total);
        if (level(before) < lv) lines.add(new Note("levelup", lv, 0, 0));
        else if (gain > 0 && (task.id != 1 || earned + gain == DAILY))
            lines.add(new Note("gained", 0, gain, earned + gain));
        for (UUID player : List.of(a, b)) {
            if (lv >= 4) queue(c, prizes, player, "decor", "decor");
            if (lv >= 5)
                write(
                        c,
                        "INSERT IGNORE INTO titles(uuid,title_id,season,ref_id) VALUES(?,'harbor:title/sea_soulmate',0,'companion:5')",
                        player);
        }
        return new Outcome(lines, prizes);
    }
}
