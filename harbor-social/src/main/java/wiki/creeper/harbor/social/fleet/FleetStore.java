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
        if (dock == null) throw new Denied("출항 후 항구에서 이용해 주세요.");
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
        require(
                num(c, "SELECT expiry FROM social_fleet_wait WHERE uuid=? FOR UPDATE", who) <= now,
                "탈퇴 대기 시간이 남았습니다.");
        require(
                one(c, "SELECT fleet FROM social_crew WHERE uuid=? FOR UPDATE", who).isEmpty(),
                "이미 소속된 선단이 있어요.");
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
        require(validName(a.arg), "한글·영문·숫자·밑줄 2~10자로 지어 주세요.");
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
                "선단이 가득 찼어요.");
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
            require(!key.isEmpty(), "선단 이름을 확인해 주세요.");
            UUID id = UUID.fromString(key);
            if (!cmd.equals("가입")) {
                require(
                        num(c, "SELECT visitors FROM social_fleet WHERE id=?", id) > 0,
                        "비공개 부두입니다.");
                if (cmd.equals("방문")) return new Reply("", -1, id, null);
                require(
                        num(c, "SELECT COUNT(*) FROM social_crew WHERE fleet=? AND uuid=?", id, u)
                                == 0,
                        "다른 선단만 응원할 수 있어요.");
                require(
                        update(
                                        c,
                                        "INSERT IGNORE INTO social_fleet_like VALUES(?,?,?)",
                                        id,
                                        u,
                                        week(day))
                                == 1,
                        "이번 주에 이미 응원했어요.");
                return new Reply("응원을 보냈습니다.");
            }
            available(c, u, now);
            String mode =
                    one(c, "SELECT admission FROM social_fleet WHERE id=? AND dissolve_at=0", id);
            require(!mode.isEmpty(), "해산을 준비 중인 선단입니다.");
            if (!mode.equals("자유")
                    && num(
                                    c,
                                    "SELECT expiry FROM social_fleet_request WHERE fleet=? AND uuid=? AND invite=1",
                                    id,
                                    u)
                            <= now) {
                require(mode.equals("승인"), "초대가 필요합니다.");
                update(
                        c,
                        "INSERT INTO social_fleet_request VALUES(?,?,0,?) ON DUPLICATE KEY UPDATE expiry=VALUES(expiry)",
                        id,
                        u,
                        now + 24 * HOUR);
                return new Reply("가입 신청을 보냈어요. 24시간 동안 유효합니다.");
            }
            join(c, a, id, u);
            return new Reply("견습 선원으로 가입했습니다.", sync(c, id, cfg, dock), null, null);
        }
        Crew m = get(c, u, true);
        if (m == null) throw new Denied("먼저 선단에 가입하세요.");
        UUID id = m.id;
        int rank = m.rank, lv = level(m.xp, cfg.step);
        boolean refresh = false;
        String msg = "처리했습니다.";
        if (cmd.equals("부두")) return new Reply("", -1, id, null);
        switch (cmd) {
            case "초대", "승인", "거절" -> {
                if (rank < 3 || t == null || m.closing != 0)
                    throw new Denied("부선장 이상만 모집할 수 있습니다.");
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
                            "초대할 수 없습니다.");
                    update(
                            c,
                            "INSERT INTO social_fleet_request VALUES(?,?,1,?) ON DUPLICATE KEY UPDATE expiry=VALUES(expiry)",
                            id,
                            t,
                            now + 24 * HOUR);
                    msg = "초대를 보냈습니다. /선단 가입 " + m.name;
                } else {
                    require(
                            update(
                                            c,
                                            "DELETE FROM social_fleet_request WHERE fleet=? AND uuid=? AND invite=0 AND expiry>?",
                                            id,
                                            t,
                                            now)
                                    == 1,
                            "유효한 가입 신청이 없어요.");
                    if (cmd.equals("승인")) {
                        join(c, a, id, t);
                        refresh = true;
                    }
                }
            }
            case "탈퇴", "추방", "직책", "위임", "승계" -> {
                if (cmd.equals("탈퇴")) {
                    require(rank != 4, "먼저 선장을 위임하세요.");
                    require(s.equals("확인"), "기여도·개인 선단 주화·보급품은 사라집니다. /선단 탈퇴 확인");
                    remove(c, a, id, u);
                } else if (cmd.equals("승계")) {
                    require(
                            rank == 3 && s.equals("확인") && m.closing == 0,
                            "부선장만 /선단 승계 확인 으로 승계할 수 있어요.");
                    require(
                            update(
                                            c,
                                            "UPDATE social_crew SET grade=3 WHERE fleet=? AND grade=4 AND active_day<=?",
                                            id,
                                            day - 30)
                                    == 1,
                            "선장이 30일 이상 미접속한 경우에만 가능합니다.");
                    update(c, "UPDATE social_crew SET grade=4 WHERE uuid=?", u);
                } else {
                    if (t == null || u.equals(t)) throw new Denied("다른 선원을 지정해 주세요.");
                    int other =
                            (int)
                                            num(
                                                    c,
                                                    "SELECT grade+1 FROM social_crew WHERE uuid=? AND fleet=? FOR UPDATE",
                                                    t,
                                                    id)
                                    - 1;
                    require(other >= 0 && canManage(rank, other), "해당 선원에 대한 권한이 없습니다.");
                    if (cmd.equals("추방")) {
                        require(!d.isBlank(), "추방 사유를 적어 주세요.");
                        remove(c, a, id, t);
                    } else if (cmd.equals("위임")) {
                        require(rank == 4 && d.equals("확인") && m.closing == 0, "/선단 위임 닉네임 확인");
                        update(c, "UPDATE social_crew SET grade=3 WHERE uuid=?", u);
                        update(c, "UPDATE social_crew SET grade=4 WHERE uuid=?", t);
                    } else {
                        int next = RANKS.indexOf(d);
                        require(next >= 0 && next < rank, "직책은 견습·선원·항해사·부선장 중 본인보다 아래로 지정하세요.");
                        update(c, "UPDATE social_crew SET grade=? WHERE uuid=?", next, t);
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
                require(rank >= 3, "부선장 이상의 권한이 필요해요.");
                switch (cmd) {
                    case "공지", "소개" -> {
                        String text = (s + " " + d).trim();
                        require(!text.isEmpty() && text.length() <= 60, "1~60자로 입력해 주세요.");
                        update(
                                c,
                                "UPDATE social_fleet SET "
                                        + (cmd.equals("공지") ? "notice" : "intro")
                                        + "=? WHERE id=?",
                                text,
                                id);
                    }
                    case "모집" -> {
                        require(List.of("자유", "승인", "초대").contains(s), "자유·승인·초대 중 선택하세요.");
                        update(c, "UPDATE social_fleet SET admission=? WHERE id=?", s, id);
                    }
                    case "공개" -> {
                        require(List.of("켜기", "끄기").contains(s), "켜기 또는 끄기를 선택하세요.");
                        update(
                                c,
                                "UPDATE social_fleet SET visitors=? WHERE id=?",
                                s.equals("켜기"),
                                id);
                        refresh = true;
                    }
                    default -> {
                        require(
                                validBadge(s) && id.toString().equals(d),
                                "소속이 바뀌었습니다. 편집기를 다시 여세요.");
                        update(c, "UPDATE social_fleet SET badge=? WHERE id=?", s, id);
                        msg = "선단 문양을 저장했습니다.";
                    }
                }
            }
            case "해산" -> {
                require(rank == 4, "선장만 해산할 수 있어요.");
                if (s.equals("예약") && m.closing == 0) {
                    update(
                            c,
                            "UPDATE social_fleet SET dissolve_at=? WHERE id=?",
                            now + 24 * HOUR,
                            id);
                    msg = "24시간 뒤 /선단 해산 확정 가능. 공동 자산은 동결됩니다.";
                } else if (s.equals("취소"))
                    update(c, "UPDATE social_fleet SET dissolve_at=0 WHERE id=?", id);
                else {
                    require(
                            s.equals("확정") && m.closing > 0 && m.closing <= now,
                            "/선단 해산 예약 후 24시간 유예 · 취소 또는 확정");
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
