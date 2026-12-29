package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.FleetService.Catch;

final class FleetPlay {
    private FleetPlay() {}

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
            FleetDock dock,
            String region)
            throws SQLException {
        Crew m = get(c, u, true);
        if (m == null
                || m.closing() > 0
                || (!TASKS.containsKey(task) && !task.equals("발굴") && !task.equals("해역")))
            return -1;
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
        boolean eligible = FleetContracts.mature(c, u, now);
        var bonus = FleetContracts.advance(c, m, u, day, task, n, fish, region, eligible);
        int start = week(day);
        if (task.equals("해역")) n = 0;
        int extra =
                eligible && task.equals("채집") && lv >= 3
                        ? (lv >= 9 ? 6 : 3)
                        : eligible && task.equals("요리") && lv >= 4 ? 3 : 0;
        long previous = extra == 0 ? 0 : count(c, id, start, start + 6, task);
        if (n > 0) increment(c, id, u, day, task, n);
        int gain = (int) (((previous + n) * extra) / 100 - (previous * extra) / 100);
        String buff = m.until() > now ? m.buff() : "";
        int requested =
                (n + gain) * (eligible && (buff.equals("순풍") || m.festival() > now) ? 2 : 1)
                        + bonus.regular();
        if (requested == 0 && bonus.special() == 0) return -1;
        long weekly = count(c, id, start, start + 6, "주간성장");
        int regular = (int) Math.min(requested, Math.max(0, FleetContracts.WEEK_LIMIT - weekly));
        if (regular > 0) increment(c, id, u, day, "주간성장", regular);
        int xp = regular + bonus.special();
        int coins = n * (eligible && buff.equals("만선") ? 2 : 1);
        int cargo = n * (eligible && buff.equals("보급") ? 2 : 1);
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
                n + bonus.regular() + bonus.special(),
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
        require(m.closing() == 0 || cmd.equals("채팅"), FleetText.text("paused"));
        String msg;
        switch (cmd) {
            case "채팅" -> {
                // A selected channel targets a fleet UUID. Reject stale selections under the crew
                // lock.
                require(
                        a.target() == null || id.equals(a.target()),
                        FleetText.text("channel_changed"));
                String text = (s + " " + d).trim();
                require(!text.isEmpty() && text.length() <= 100, FleetText.text("chat_length"));
                require(
                        num(
                                        c,
                                        "SELECT COUNT(*) FROM sanctions WHERE uuid=? AND type='MUTE' AND revoked=0 AND (expires_at IS NULL OR expires_at>CURRENT_TIMESTAMP(3))",
                                        u)
                                == 0,
                        FleetText.text("muted"));
                log(c, id, u, cmd, text);
                return new Reply("");
            }
            case "창고" -> {
                int n = quantity(d);
                require(lv >= 2, FleetText.text("store_level", lv));
                require(
                        (s.equals("입고") || s.equals("출고")) && n > 0 && n <= 64,
                        FleetText.text("quantity"));
                if (s.equals("입고")) {
                    require(m.cargo() >= n, FleetText.text("cargo", m.cargo()));
                    update(c, "UPDATE social_crew SET cargo=cargo-? WHERE uuid=?", n, u);
                    update(c, "UPDATE social_fleet SET stock=stock+? WHERE id=?", n, id);
                    msg = FleetText.text("stored", n, m.cargo() - n, m.stock() + n);
                } else {
                    require(m.rank() >= 1, FleetText.text("take_rank"));
                    require(mail != null, FleetText.text("mail_wait"));
                    require(m.stock() >= n, FleetText.text("stock", m.stock()));
                    long left = Math.max(0, cfg.daily() - earned(c, id, u, day, "출고"));
                    require(n <= left, FleetText.text("cap", cfg.daily(), left));
                    increment(c, id, u, day, "출고", n);
                    update(c, "UPDATE social_fleet SET stock=stock-? WHERE id=?", n, id);
                    Objects.requireNonNull(mail).accept(c);
                    msg = FleetText.text("worm", n);
                }
            }
            case "상점" -> {
                if (FleetRewards.GOODS.containsKey(s)) return FleetRewards.buy(c, a, lv, mail);
                require(
                        s.equals("미끼") || s.equals("깃발") || s.equals("액자"),
                        FleetText.text("shop_item"));
                int price = s.equals("미끼") ? 5 : s.equals("깃발") ? 30 : 20;
                require(m.coins() >= price, FleetText.text("short_coins", price, m.coins()));
                if (s.equals("미끼")) {
                    require(mail != null, FleetText.text("mail_wait"));
                    Objects.requireNonNull(mail).accept(c);
                    msg = FleetText.text("worm", 1);
                } else {
                    require(unlock(c, id, s, u), FleetText.text("owned"));
                    msg = FleetText.text("decor", s);
                }
                update(c, "UPDATE social_crew SET coins=coins-? WHERE uuid=?", price, u);
            }
            case "버프" -> {
                require(lv >= 3, FleetText.text("buff_level", lv));
                require(m.rank() >= 2, FleetText.text("buff_role"));
                require(BUFFS.contains(s), FleetText.text("buff_list"));
                require(
                        m.until() <= now && m.festival() <= now,
                        FleetText.text(
                                "active",
                                Math.max(
                                        1,
                                        (Math.max(m.until(), m.festival()) - now + 59999)
                                                / 60000)));
                require(
                        m.supplies() >= cfg.cost(),
                        FleetText.text("need_points", cfg.cost(), m.supplies()));
                update(
                        c,
                        "UPDATE social_fleet SET supplies=supplies-?, buff=?,buff_end=? WHERE id=?",
                        cfg.cost(),
                        s,
                        now + cfg.duration() * 60000L,
                        id);
                msg =
                        FleetText.text(
                                "boost_on",
                                s,
                                cfg.duration(),
                                FleetText.text(
                                        s.equals("순풍")
                                                ? "xp"
                                                : s.equals("만선") ? "coins" : "supplies"));
            }
            case "원정" -> {
                if (s.equals("참가")) {
                    String leader =
                            one(
                                    c,
                                    "SELECT t.leader FROM social_fleet_trip t JOIN social_crew p ON p.uuid=t.leader AND p.fleet=t.fleet WHERE t.fleet=? AND t.expiry>? AND p.grade>=2 FOR UPDATE",
                                    id,
                                    now);
                    require(!leader.isEmpty(), FleetText.text("no_trip"));
                    if (!d.isEmpty()) {
                        long expiry =
                                num(
                                        c,
                                        "SELECT expiry FROM social_fleet_trip WHERE fleet=? FOR UPDATE",
                                        id);
                        require(
                                d.equals(FleetRequests.token(id, expiry)),
                                FleetText.text("no_trip"));
                    }
                    require(!leader.equalsIgnoreCase(u.toString()), FleetText.text("own_trip"));
                    require(
                            wiki.creeper.harbor.core.group.GroupContact.allowed(
                                    c, u, UUID.fromString(leader)),
                            FleetText.text("unavailable"));
                    return new Reply("", -1, null, UUID.fromString(leader));
                }
                require(m.rank() >= 2, FleetText.text("trip_role"));
                if (s.equals("종료")) {
                    if (!d.isEmpty()) {
                        long expiry =
                                num(
                                        c,
                                        "SELECT expiry FROM social_fleet_trip WHERE fleet=? FOR UPDATE",
                                        id);
                        require(
                                d.equals(FleetRequests.token(id, expiry)),
                                FleetText.text("no_trip"));
                    }
                    require(
                            update(
                                            c,
                                            "DELETE FROM social_fleet_trip WHERE fleet=? AND expiry>?",
                                            id,
                                            now)
                                    > 0,
                            FleetText.text("no_trip"));
                    msg = FleetText.text("trip_end");
                } else {
                    require(
                            s.equals("모집") && !d.isBlank() && d.length() <= 24,
                            FleetText.text("trip_usage"));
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
                            FleetText.text("recruiting"));
                    msg = FleetText.text("trip_open", d);
                }
            }
            case "축제" -> {
                require(m.visitors() && m.rank() >= 3 && lv >= 5, FleetText.text("fest_req"));
                require(
                        m.until() <= now && m.festival() <= now,
                        FleetText.text(
                                "active",
                                Math.max(
                                        1,
                                        (Math.max(m.until(), m.festival()) - now + 59999)
                                                / 60000)));
                require(unlock(c, id, "festival/" + week(day), u), FleetText.text("fest_week"));
                update(c, "UPDATE social_fleet SET festival_end=? WHERE id=?", now + HOUR, id);
                msg = FleetText.text("fest_on");
            }
            default -> throw new Denied(FleetText.text("unknown"));
        }
        log(c, id, u, cmd, (s + " " + d).trim());
        return new Reply(msg);
    }
}
