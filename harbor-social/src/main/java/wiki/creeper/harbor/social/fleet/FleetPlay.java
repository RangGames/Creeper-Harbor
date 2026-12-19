package wiki.creeper.harbor.social.fleet;

import static wiki.creeper.harbor.social.fleet.FleetRules.*;
import static wiki.creeper.harbor.social.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;

final class FleetPlay {
    private FleetPlay() {}

    record Catch(String species, String label, double cm) {}

    static final List<String> BUFFS = List.of("순풍", "만선", "보급");

    static int quantity(String s) {
        return s.matches("[1-9][0-9]?") ? Integer.parseInt(s) : 0;
    }

    static long count(Connection c, UUID id, int start, int end, String task) throws SQLException {
        return num(
                c,
                "SELECT SUM(amount) FROM social_fleet_count WHERE fleet=? AND day_id BETWEEN ? AND ? AND task=? FOR UPDATE",
                id,
                start,
                end,
                task);
    }

    static void increment(Connection c, UUID id, UUID u, int day, String task, int n)
            throws SQLException {
        update(
                c,
                "INSERT INTO social_fleet_count VALUES(?,?,?,?,?) ON DUPLICATE KEY UPDATE amount=amount+VALUES(amount)",
                id,
                u,
                day,
                task,
                n);
    }

    static long earned(Connection c, UUID id, UUID u, int day, String task) throws SQLException {
        return num(
                c,
                "SELECT amount FROM social_fleet_count WHERE fleet=? AND actor=? AND day_id=? AND task=? FOR UPDATE",
                id,
                u,
                day,
                task);
    }

    static boolean unlock(Connection c, UUID id, String key, UUID u) throws SQLException {
        return update(c, "INSERT IGNORE INTO social_fleet_unlock VALUES(?,?,?)", id, key, u) == 1;
    }

    static long earn(
            Connection c,
            UUID u,
            String task,
            int amount,
            int day,
            long now,
            Params cfg,
            @Nullable Catch fish,
            FleetDock dock)
            throws SQLException {
        Crew m = get(c, u, true);
        if (m == null || m.closing() > 0 || !TASKS.containsKey(task) || dock == null) return -1;
        UUID id = m.id();
        int lv = level(m.xp(), cfg.step());
        if (lv >= 4 && fish != null) {
            update(
                    c,
                    "INSERT INTO social_fleet_tank(fleet,species,label,first_owner,best_owner,cm) VALUES(?,?,?,?,?,?) ON DUPLICATE KEY UPDATE best_owner=IF(cm<VALUES(cm),VALUES(best_owner),best_owner),caught_at=IF(cm<VALUES(cm),CURRENT_TIMESTAMP,caught_at),cm=GREATEST(cm,VALUES(cm))",
                    id,
                    fish.species(),
                    fish.label(),
                    u,
                    u,
                    fish.cm());
        }
        int n = Math.min(amount, cfg.cap() - (int) earned(c, id, u, day, task));
        if (n <= 0) return -1;
        increment(c, id, u, day, task, n);
        int start = week(day);
        int bonus = 0;
        if (count(c, id, start, start + 6, task) >= TASKS.get(task)
                && unlock(c, id, "week/" + start + "/" + task, u)) {
            bonus = 25;
            log(c, id, u, "의뢰", task + " 완료 · 경험치와 보급점 +25");
        }
        String buff = m.until() > now ? m.buff() : "";
        int xp = n * (buff.equals("순풍") || m.festival() > now ? 2 : 1) + bonus;
        int coins = n * (buff.equals("만선") ? 2 : 1);
        int cargo = n * (buff.equals("보급") ? 2 : 1);
        update(
                c,
                "UPDATE social_crew SET credit=credit+?, coins=coins+?,cargo=cargo+?,active_day=? WHERE uuid=?",
                n,
                coins,
                cargo,
                day,
                u);
        update(
                c,
                "UPDATE social_fleet SET xp=xp+?,supplies=supplies+? WHERE id=?",
                xp,
                n + bonus,
                id);
        if (level(m.xp() + xp, cfg.step()) == lv) return -1;
        log(c, id, u, "성장", "Lv." + level(m.xp() + xp, cfg.step()));
        return sync(c, id, cfg, dock);
    }

    static Reply act(Connection c, Action a, Crew m, int lv, @Nullable SqlConsumer mail)
            throws SQLException {
        UUID id = m.id(), u = a.who();
        String cmd = a.cmd(), s = a.arg(), d = a.detail();
        int day = a.day();
        long now = a.now();
        Params cfg = a.rules();
        require(m.closing() == 0 || cmd.equals("채팅"), "해산 예약 중입니다.");
        String msg = "처리했습니다.";
        switch (cmd) {
            case "채팅" -> {
                String text = (s + " " + d).trim();
                require(!text.isEmpty() && text.length() <= 100, "메시지를 1~100자로 적어 주세요.");
                log(c, id, u, cmd, text);
                return new Reply("");
            }
            case "창고" -> {
                int n = quantity(d);
                require(lv >= 2 && n > 0 && n <= 64, "Lv.2부터 /선단 창고 입고|출고 1~64");
                if (s.equals("입고")) {
                    require(m.cargo() >= n, "개인 보급품이 부족해요.");
                    update(c, "UPDATE social_crew SET cargo=cargo-? WHERE uuid=?", n, u);
                    update(c, "UPDATE social_fleet SET stock=stock+? WHERE id=?", n, id);
                    msg = "공동 창고에 보급품 " + n + "개를 맡겼어요.";
                } else {
                    require(
                            s.equals("출고") && m.rank() >= 1 && mail != null,
                            "선원 이상만 출고할 수 있습니다. 우편함이 필요해요.");
                    require(m.stock() >= n, "공동 보급품이 부족해요.");
                    require(
                            earned(c, id, u, day, "출고") + n <= cfg.daily(),
                            "하루 출고 한도는 " + cfg.daily() + "개입니다.");
                    increment(c, id, u, day, "출고", n);
                    update(c, "UPDATE social_fleet SET stock=stock-? WHERE id=?", n, id);
                    Objects.requireNonNull(mail).accept(c);
                    msg = "지렁이 아이템을 " + n + "개 얻었습니다. (/우편함)";
                }
            }
            case "상점" -> {
                require(
                        s.equals("미끼") || s.equals("깃발") || s.equals("액자"),
                        "미끼 5주화 · 깃발 30주화 · 액자 20주화");
                int price = s.equals("미끼") ? 5 : s.equals("깃발") ? 30 : 20;
                require(m.coins() >= price, "개인 선단 주화가 부족해요.");
                if (s.equals("미끼")) {
                    require(mail != null, "우편함을 이용할 수 없습니다.");
                    Objects.requireNonNull(mail).accept(c);
                    msg = "지렁이 아이템을 1개 얻었습니다. (/우편함)";
                } else {
                    require(unlock(c, id, s, u), "이미 보유한 장식입니다.");
                    msg = "선단 " + s + " 장식을 열었습니다. (/선단 깃발)";
                }
                update(c, "UPDATE social_crew SET coins=coins-? WHERE uuid=?", price, u);
            }
            case "버프" -> {
                require(
                        lv >= 3 && m.rank() >= 2 && BUFFS.contains(s),
                        "Lv.3부터 항해사 이상 · 순풍(경험치) 만선(주화) 보급(보급품) 2배");
                require(m.until() <= now && m.festival() <= now, "진행 중인 버프나 축제가 있습니다.");
                require(m.supplies() >= cfg.cost(), "보급점이 부족합니다.");
                update(
                        c,
                        "UPDATE social_fleet SET supplies=supplies-?, buff=?,buff_end=? WHERE id=?",
                        cfg.cost(),
                        s,
                        now + cfg.duration() * 60000L,
                        id);
                msg = s + " 버프를 " + cfg.duration() + "분간 적용합니다.";
            }
            case "원정" -> {
                if (s.equals("참가")) {
                    String leader =
                            one(
                                    c,
                                    "SELECT leader FROM social_fleet_trip WHERE fleet=? AND expiry>?",
                                    id,
                                    now);
                    require(!leader.isEmpty(), "모집 중인 원정이 없습니다.");
                    require(
                            num(
                                            c,
                                            "SELECT COUNT(*) FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?)",
                                            leader,
                                            u,
                                            u,
                                            leader)
                                    == 0,
                            "이 원정에 참가할 수 없습니다.");
                    return new Reply("", -1, null, UUID.fromString(leader));
                }
                require(m.rank() >= 2, "항해사 이상만 모집·종료할 수 있습니다.");
                if (s.equals("종료")) update(c, "DELETE FROM social_fleet_trip WHERE fleet=?", id);
                else {
                    require(s.equals("모집") && !d.isBlank() && d.length() <= 24, "/선단 원정 모집 목적지");
                    update(c, "DELETE FROM social_fleet_trip WHERE fleet=? AND expiry<=?", id, now);
                    require(
                            update(
                                            c,
                                            "INSERT IGNORE INTO social_fleet_trip VALUES(?,?,?,?)",
                                            id,
                                            u,
                                            d,
                                            now + 600000)
                                    == 1,
                            "이미 원정을 모집 중입니다.");
                    msg = d + " 원정을 10분 동안 모집합니다. /선단 원정 참가";
                }
            }
            case "축제" -> {
                require(m.visitors() && m.rank() >= 3 && lv >= 5, "Lv.5 공개 선단의 부선장 이상만 가능합니다.");
                require(m.until() <= now && m.festival() <= now, "진행 중인 버프나 축제가 있습니다.");
                require(unlock(c, id, "festival/" + week(day), u), "이번 주 축제를 이미 개최했습니다.");
                update(c, "UPDATE social_fleet SET festival_end=? WHERE id=?", now + HOUR, id);
                msg = "한 시간 동안 선단 경험치가 2배입니다. 공개 목록에서 방문할 수 있어요.";
            }
            default -> throw new Denied("/선단 도움말 에서 사용법을 확인하세요.");
        }
        log(c, id, u, cmd, (s + " " + d).trim());
        return new Reply(msg);
    }
}
