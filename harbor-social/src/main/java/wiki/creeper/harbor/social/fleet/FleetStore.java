package wiki.creeper.harbor.social.fleet;

import static wiki.creeper.harbor.social.fleet.FleetRules.*;

import java.sql.*;
import java.util.*;
import java.util.concurrent.TimeUnit;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;

final class FleetStore {
    private FleetStore() {}

    static final long HOUR = TimeUnit.HOURS.toMillis(1);

    record Params(int step, int cooldown, int cap, int daily, int duration, int cost) {}

    record Crew(
            UUID id,
            String name,
            int rank,
            long xp,
            long coins,
            long credit,
            int cargo,
            long stock,
            long supplies,
            String badge,
            String notice,
            String intro,
            String policy,
            boolean visitors,
            String buff,
            long until,
            long festival,
            long closing) {}

    record Action(
            UUID who,
            String cmd,
            String arg,
            String detail,
            @Nullable UUID target,
            int day,
            long now,
            Params rules) {}

    record Reply(String text, long refresh, @Nullable UUID visit, @Nullable UUID leader) {
        Reply(String text) {
            this(text, -1, null, null);
        }
    }

    static final class Denied extends RuntimeException {
        Denied(String message) {
            super(message);
        }
    }

    static void require(boolean ok, String message) {
        if (!ok) throw new Denied(message);
    }

    static PreparedStatement prepare(Connection c, String sql, Object... values)
            throws SQLException {
        var p = c.prepareStatement(sql);
        try {
            for (int i = 0; i < values.length; i++) p.setObject(i + 1, values[i]);
            return p;
        } catch (SQLException ex) {
            p.close();
            throw ex;
        }
    }

    static int update(Connection c, String sql, Object... v) throws SQLException {
        try (var ps = prepare(c, sql, v)) {
            return ps.executeUpdate();
        }
    }

    static List<String> lines(Connection c, String sql, Object... v) throws SQLException {
        try (var ps = prepare(c, sql, v);
                var rs = ps.executeQuery()) {
            var list = new ArrayList<String>();
            while (rs.next()) list.add(rs.getString(1));
            return list;
        }
    }

    static String one(Connection c, String sql, Object... v) throws SQLException {
        var rows = lines(c, sql, v);
        return rows.isEmpty() ? "" : rows.getFirst();
    }

    static long num(Connection c, String sql, Object... v) throws SQLException {
        String s = one(c, sql, v);
        return s == null || s.isEmpty() ? 0 : Long.parseLong(s);
    }

    static @Nullable Crew get(Connection c, UUID uuid, boolean lock) throws SQLException {
        String id = one(c, "SELECT fleet FROM social_crew WHERE uuid=?", uuid);
        if (id.isEmpty()) return null;
        if (lock) one(c, "SELECT id FROM social_fleet WHERE id=? FOR UPDATE", id);
        try (var ps =
                        prepare(
                                c,
                                "SELECT f.id,f.name,m.grade,f.xp,m.coins,m.credit,m.cargo,f.stock,f.supplies,f.badge,f.notice,f.intro,f.admission,f.visitors,f.buff,f.buff_end,f.festival_end,f.dissolve_at FROM social_fleet f JOIN social_crew m ON m.fleet=f.id WHERE f.id=? AND m.uuid=? AND NOT f.closed"
                                        + (lock ? " FOR UPDATE" : ""),
                                id,
                                uuid);
                var r = ps.executeQuery()) {
            if (!r.next()) return null;
            return new Crew(
                    r.getObject(1, UUID.class),
                    r.getString(2),
                    r.getInt(3),
                    r.getLong(4),
                    r.getLong(5),
                    r.getLong(6),
                    r.getInt(7),
                    r.getLong(8),
                    r.getLong(9),
                    r.getString(10),
                    r.getString(11),
                    r.getString(12),
                    r.getString(13),
                    r.getBoolean(14),
                    r.getString(15),
                    r.getLong(16),
                    r.getLong(17),
                    r.getLong(18));
        }
    }

    static void log(Connection c, UUID fleet, UUID who, String kind, String text)
            throws SQLException {
        update(
                c,
                "INSERT INTO social_fleet_log(fleet,actor,kind,detail) VALUES(?,?,?,?)",
                fleet,
                who,
                kind,
                text);
    }

    static long sync(Connection c, UUID id, Params cfg, @Nullable FleetDock dock)
            throws SQLException {
        if (dock == null) throw new Denied(FleetText.text("harbor"));
        Map<UUID, Boolean> members = new HashMap<>();
        try (var ps =
                        prepare(
                                c,
                                "SELECT uuid,grade FROM social_crew WHERE fleet=? FOR UPDATE",
                                id);
                var r = ps.executeQuery()) {
            while (r.next()) members.put(r.getObject(1, UUID.class), r.getInt(2) > 0);
        }
        try (var ps =
                        prepare(
                                c,
                                "SELECT name,xp,visitors,closed FROM social_fleet WHERE id=? FOR UPDATE",
                                id);
                var r = ps.executeQuery()) {
            if (!r.next()) throw new SQLException("Missing fleet");
            String name = r.getString(1);
            int level = level(r.getLong(2), cfg.step());
            String policy = r.getBoolean(4) ? "PRIVATE" : r.getBoolean(3) ? "PUBLIC" : "MEMBERS";
            return dock.write(c, id, name, size(level), policy, members);
        }
    }

    static void available(Connection c, UUID who, long now) throws SQLException {
        long until = num(c, "SELECT expiry FROM social_fleet_wait WHERE uuid=? FOR UPDATE", who);
        if (until > now) throw new Denied(FleetText.text("wait", 1 + (until - now - 1) / 60000));
        require(
                one(c, "SELECT fleet FROM social_crew WHERE uuid=? FOR UPDATE", who).isEmpty(),
                FleetText.text("member"));
    }

    static void add(Connection c, UUID id, UUID who, int grade, int day) throws SQLException {
        update(
                c,
                "INSERT INTO social_crew(uuid,fleet,grade,active_day) VALUES(?,?,?,?)",
                who,
                id,
                grade,
                day);
        update(c, "DELETE FROM social_fleet_request WHERE uuid=?", who);
        log(c, id, who, "가입", grade == 4 ? "선단 창설" : "선단 가입");
    }

    static long found(Connection c, Action a, UUID id, FleetDock dock) throws SQLException {
        available(c, a.who, a.now);
        require(validName(a.arg), FleetText.text("name"));
        update(c, "INSERT INTO social_fleet(id,name) VALUES(?,?)", id, a.arg);
        add(c, id, a.who, 4, a.day);
        return sync(c, id, a.rules, dock);
    }

    static void join(Connection c, Action a, UUID id, UUID who) throws SQLException {
        available(c, who, a.now);
        long xp = num(c, "SELECT xp FROM social_fleet WHERE id=? AND NOT closed FOR UPDATE", id);
        int limit = LIMITS.get(level(xp, a.rules.step) - 1);
        require(
                lines(c, "SELECT uuid FROM social_crew WHERE fleet=? FOR UPDATE", id).size()
                        < limit,
                FleetText.text("full", limit));
        add(c, id, who, 0, a.day);
    }

    static void remove(Connection c, Action a, UUID id, UUID who) throws SQLException {
        update(c, "DELETE FROM social_crew WHERE fleet=? AND uuid=?", id, who);
        update(c, "DELETE FROM social_fleet_trip WHERE fleet=? AND leader=?", id, who);
        update(c, "DELETE FROM social_fleet_request WHERE fleet=? AND uuid=?", id, who);
        update(
                c,
                "INSERT INTO social_fleet_wait(uuid,expiry) VALUES(?,?) ON DUPLICATE KEY UPDATE expiry=VALUES(expiry)",
                who,
                a.now + HOUR * a.rules.cooldown);
    }

    static Reply act(Connection c, Action a, @Nullable FleetDock dock, @Nullable SqlConsumer mail)
            throws SQLException {
        UUID u = a.who, t = a.target;
        String cmd = a.cmd, s = a.arg, d = a.detail;
        int day = a.day;
        long now = a.now;
        Params cfg = a.rules;
        if (cmd.equals("가입") || cmd.equals("방문") || cmd.equals("응원")) {
            String key =
                    one(c, "SELECT id FROM social_fleet WHERE name=? AND NOT closed FOR UPDATE", s);
            require(!key.isEmpty(), FleetText.text("no_name", s));
            UUID id = UUID.fromString(key);
            if (!cmd.equals("가입")) {
                require(
                        num(c, "SELECT visitors FROM social_fleet WHERE id=?", id) > 0,
                        FleetText.text("private_dock"));
                if (cmd.equals("방문")) return new Reply("", -1, id, null);
                require(
                        num(c, "SELECT COUNT(*) FROM social_crew WHERE fleet=? AND uuid=?", id, u)
                                == 0,
                        FleetText.text("own_like"));
                require(
                        update(
                                        c,
                                        "INSERT IGNORE INTO social_fleet_like VALUES(?,?,?)",
                                        id,
                                        u,
                                        week(day))
                                == 1,
                        FleetText.text("liked"));
                return new Reply(FleetText.text("like", s));
            }
            available(c, u, now);
            String mode =
                    one(c, "SELECT admission FROM social_fleet WHERE id=? AND dissolve_at=0", id);
            require(!mode.isEmpty(), FleetText.text("closing"));
            if (!mode.equals("자유")
                    && num(
                                    c,
                                    "SELECT expiry FROM social_fleet_request WHERE fleet=? AND uuid=? AND invite=1",
                                    id,
                                    u)
                            <= now) {
                require(mode.equals("승인"), FleetText.text("invite_only"));
                update(
                        c,
                        "INSERT INTO social_fleet_request VALUES(?,?,0,?) ON DUPLICATE KEY UPDATE expiry=VALUES(expiry)",
                        id,
                        u,
                        now + 24 * HOUR);
                return new Reply(FleetText.text("applied", s));
            }
            join(c, a, id, u);
            return new Reply(FleetText.text("joined", s), sync(c, id, cfg, dock), null, null);
        }
        Crew m = get(c, u, true);
        if (m == null) throw new Denied(FleetText.text("not_member"));
        UUID id = m.id;
        int rank = m.rank, lv = level(m.xp, cfg.step);
        boolean refresh = false;
        String msg;
        if (cmd.equals("부두")) return new Reply("", -1, id, null);
        switch (cmd) {
            case "초대", "승인", "거절" -> {
                if (rank < 3 || t == null || m.closing != 0)
                    throw new Denied(FleetText.text("recruit_rank"));
                if (cmd.equals("초대")) {
                    available(c, t, now);
                    require(
                            num(
                                            c,
                                            "SELECT COUNT(*) FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?)",
                                            u,
                                            t,
                                            t,
                                            u)
                                    == 0,
                            FleetText.text("invite_error"));
                    update(
                            c,
                            "INSERT INTO social_fleet_request VALUES(?,?,1,?) ON DUPLICATE KEY UPDATE expiry=VALUES(expiry)",
                            id,
                            t,
                            now + 24 * HOUR);
                    msg = FleetText.text("sent", s);
                } else {
                    require(
                            update(
                                            c,
                                            "DELETE FROM social_fleet_request WHERE fleet=? AND uuid=? AND invite=0 AND expiry>?",
                                            id,
                                            t,
                                            now)
                                    == 1,
                            FleetText.text("expired", s));
                    if (cmd.equals("승인")) {
                        join(c, a, id, t);
                        msg = FleetText.text("accepted", s);
                        refresh = true;
                    } else msg = FleetText.text("rejected", s);
                }
            }
            case "탈퇴", "추방", "직책", "위임", "승계" -> {
                if (cmd.equals("탈퇴")) {
                    require(rank != 4, FleetText.text("leader_leave"));
                    require(s.equals("확인"), FleetText.text("leave_warn", cfg.cooldown()));
                    remove(c, a, id, u);
                    msg = FleetText.text("left", m.name, cfg.cooldown());
                } else if (cmd.equals("승계")) {
                    require(
                            rank == 3 && s.equals("확인") && m.closing == 0,
                            FleetText.text("succession"));
                    require(
                            update(
                                            c,
                                            "UPDATE social_crew SET grade=3 WHERE fleet=? AND grade=4 AND active_day<=?",
                                            id,
                                            day - 30)
                                    == 1,
                            FleetText.text("recent"));
                    update(c, "UPDATE social_crew SET grade=4 WHERE uuid=?", u);
                    msg = FleetText.text("succeeded");
                } else {
                    if (t == null || u.equals(t)) throw new Denied(FleetText.text("other"));
                    int other =
                            (int)
                                            num(
                                                    c,
                                                    "SELECT grade+1 FROM social_crew WHERE uuid=? AND fleet=? FOR UPDATE",
                                                    t,
                                                    id)
                                    - 1;
                    require(other >= 0 && canManage(rank, other), FleetText.text("manage"));
                    if (cmd.equals("추방")) {
                        require(!d.isBlank(), FleetText.text("reason", s));
                        remove(c, a, id, t);
                        msg = FleetText.text("removed", s);
                    } else if (cmd.equals("위임")) {
                        require(
                                rank == 4 && d.equals("확인") && m.closing == 0,
                                FleetText.text("transfer", s));
                        update(c, "UPDATE social_crew SET grade=3 WHERE uuid=?", u);
                        update(c, "UPDATE social_crew SET grade=4 WHERE uuid=?", t);
                        msg = FleetText.text("handed", s);
                    } else {
                        int next = RANKS.indexOf(d);
                        require(next >= 0 && next < rank, FleetText.text("rank", s));
                        update(c, "UPDATE social_crew SET grade=? WHERE uuid=?", next, t);
                        msg = FleetText.text("ranked", s, d);
                        if (next < 2)
                            update(
                                    c,
                                    "DELETE FROM social_fleet_trip WHERE fleet=? AND leader=?",
                                    id,
                                    t);
                    }
                }
                refresh = true;
            }
            case "공지", "소개", "모집", "공개", "문양저장" -> {
                require(rank >= 3, FleetText.text("officer"));
                switch (cmd) {
                    case "공지", "소개" -> {
                        msg = FleetText.text("published", cmd);
                        String text = (s + " " + d).trim();
                        require(
                                !text.isEmpty() && text.length() <= 60,
                                FleetText.text("length", cmd, text.length()));
                        update(
                                c,
                                "UPDATE social_fleet SET "
                                        + (cmd.equals("공지") ? "notice" : "intro")
                                        + "=? WHERE id=?",
                                text,
                                id);
                    }
                    case "모집" -> {
                        msg = FleetText.text("mode", s);
                        require(List.of("자유", "승인", "초대").contains(s), FleetText.text("admission"));
                        update(c, "UPDATE social_fleet SET admission=? WHERE id=?", s, id);
                    }
                    case "공개" -> {
                        msg =
                                s.equals("켜기")
                                        ? FleetText.text("opened", m.name)
                                        : FleetText.text("closed");
                        require(List.of("켜기", "끄기").contains(s), FleetText.text("visibility"));
                        update(
                                c,
                                "UPDATE social_fleet SET visitors=? WHERE id=?",
                                s.equals("켜기"),
                                id);
                        refresh = true;
                    }
                    default -> {
                        require(validBadge(s) && id.toString().equals(d), FleetText.text("reopen"));
                        update(c, "UPDATE social_fleet SET badge=? WHERE id=?", s, id);
                        msg = FleetText.text("saved");
                    }
                }
            }
            case "해산" -> {
                require(rank == 4, FleetText.text("leader_only"));
                if (s.equals("예약") && m.closing == 0) {
                    update(
                            c,
                            "UPDATE social_fleet SET dissolve_at=? WHERE id=?",
                            now + 24 * HOUR,
                            id);
                    msg = FleetText.text("reserved");
                } else if (s.equals("취소")) {
                    require(m.closing > 0, FleetText.text("no_reservation"));
                    update(c, "UPDATE social_fleet SET dissolve_at=0 WHERE id=?", id);
                    msg = FleetText.text("cancelled");
                } else {
                    require(
                            s.equals("확정") && m.closing > 0 && m.closing <= now,
                            FleetText.text("dissolve"));
                    msg = FleetText.text("dissolved", m.name);
                    for (String member :
                            lines(c, "SELECT uuid FROM social_crew WHERE fleet=? FOR UPDATE", id))
                        remove(c, a, id, UUID.fromString(member));
                    update(c, "UPDATE social_fleet SET closed=1,visitors=0 WHERE id=?", id);
                    refresh = true;
                }
            }
            default -> {
                return FleetPlay.act(c, a, m, lv, mail);
            }
        }
        log(c, id, u, cmd, cmd.equals("문양저장") ? "문양 변경" : (s + " " + d).trim());
        return new Reply(msg, refresh ? sync(c, id, cfg, dock) : -1, null, null);
    }
}
