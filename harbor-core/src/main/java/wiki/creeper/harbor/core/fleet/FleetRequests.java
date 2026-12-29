package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.group.GroupButtons;

/** A pending application and an invitation are different decisions, each bound to its expiry. */
final class FleetRequests {
    private FleetRequests() {}

    static final Set<String> INBOX = Set.of("초대장", "내신청", "신청", "보낸초대");
    static final Set<String> GUEST = Set.of("가입", "수락", "초대거절", "신청취소");
    static final Set<String> OFFICER = Set.of("초대", "승인", "거절", "초대취소");

    static String token(UUID id, long expires) {
        return id + "_" + expires;
    }

    static long expiry(Connection c, UUID fleet, UUID guest, boolean invite) throws SQLException {
        return num(
                c,
                "SELECT expiry FROM social_fleet_request WHERE fleet=? AND uuid=? AND invite=? FOR UPDATE",
                fleet,
                guest,
                invite);
    }

    private static void consume(Connection c, Action a, UUID id, UUID player, boolean invite)
            throws SQLException {
        long expiry = expiry(c, id, player, invite);
        require(
                expiry > a.now() && (a.detail().isEmpty() || a.detail().equals(token(id, expiry))),
                FleetText.text("stale"));
        require(
                update(
                                c,
                                "DELETE FROM social_fleet_request WHERE fleet=? AND uuid=? AND invite=? AND expiry=?",
                                id,
                                player,
                                invite,
                                expiry)
                        == 1,
                FleetText.text("stale"));
    }

    private static void addRequest(Connection c, Action a, UUID id, UUID guest, boolean invite)
            throws SQLException {
        require(
                expiry(c, id, guest, invite) <= a.now(),
                FleetText.text(invite ? "already_invited" : "already_applied"));
        update(
                c,
                "INSERT INTO social_fleet_request (fleet,uuid,invite,expiry) VALUES(?,?,?,?) ON DUPLICATE KEY UPDATE expiry=VALUES(expiry)",
                id,
                guest,
                invite,
                a.now() + 24 * HOUR);
    }

    static String single(Connection c, Action a) throws SQLException {
        if (!a.arg().isEmpty()) return a.arg();
        var rows =
                lines(
                        c,
                        "SELECT f.name FROM social_fleet_request r JOIN social_fleet f ON r.fleet=f.id WHERE r.uuid=? AND r.invite=1 AND r.expiry>? AND NOT f.closed AND f.dissolve_at=0 LIMIT 2",
                        a.who(),
                        a.now());
        require(!rows.isEmpty(), FleetText.text("empty_3"));
        require(rows.size() == 1, FleetText.text("multiple"));
        return rows.getFirst();
    }

    static Reply guest(Connection c, Action a, UUID id, String name, FleetDock dock)
            throws SQLException {
        UUID u = a.who();
        if (a.cmd().equals("초대거절") || a.cmd().equals("신청취소")) {
            boolean invite = a.cmd().equals("초대거절");
            consume(c, a, id, u, invite);
            return new Reply(FleetText.text(invite ? "invite_declined" : "withdrawn", name));
        }
        available(c, u, a.now());
        String mode =
                one(
                        c,
                        "SELECT admission FROM social_fleet WHERE id=? AND NOT closed AND dissolve_at=0 FOR UPDATE",
                        id);
        require(!mode.isEmpty(), FleetText.text("closing"));
        if (a.cmd().equals("수락")) {
            consume(c, a, id, u, true);
        } else if (!mode.equals("자유") && expiry(c, id, u, true) <= a.now()) {
            require(mode.equals("승인"), FleetText.text("invite_only"));
            checkSpace(c, id, a.rules());
            addRequest(c, a, id, u, false);
            return new Reply(FleetText.text("applied", name));
        }
        join(c, a, id, u);
        return new Reply(FleetText.text("joined", name), sync(c, id, a.rules(), dock), null, null);
    }

    static Reply officer(Connection c, Action a, Crew m, FleetDock dock) throws SQLException {
        UUID id = m.id(), u = a.who(), t = a.target();
        if (m.rank() < 3 || t == null || m.closing() != 0)
            throw new Denied(FleetText.text("recruit_rank"));
        if (u.equals(t)) throw new Denied(FleetText.text("other"));
        String msg;
        long plot = -1;
        if (a.cmd().equals("초대") || a.cmd().equals("승인")) {
            require(
                    wiki.creeper.harbor.core.group.GroupContact.allowed(c, u, t),
                    FleetText.text("invite_error"));
        }
        if (a.cmd().equals("초대")) {
            available(c, t, a.now());
            checkSpace(c, id, a.rules());
            addRequest(c, a, id, t, true);
            msg = FleetText.text("sent", a.arg());
        } else {
            boolean cancel = a.cmd().equals("초대취소");
            consume(c, a, id, t, cancel);
            if (a.cmd().equals("승인")) {
                join(c, a, id, t);
                msg = FleetText.text("accepted", a.arg());
                plot = sync(c, id, a.rules(), dock);
            } else msg = FleetText.text(cancel ? "invite_cancelled" : "rejected", a.arg());
        }
        log(c, id, u, a.cmd(), a.arg());
        return new Reply(msg, plot, null, null);
    }

    record Incoming(String command, int count, String name, String ticket) {
        net.kyori.adventure.text.Component message() {
            boolean invite = command.equals("초대장");
            var link =
                    FleetText.line(invite ? "waiting_invites" : "waiting_requests", count)
                            .clickEvent(GroupButtons.run("선단 " + command));
            return count == 1
                    ? FleetScreen.buttons(
                            net.kyori.adventure.text.Component.empty()
                                    .append(link)
                                    .appendSpace()
                                    .append(FleetText.plain(name)),
                            command,
                            name,
                            ticket)
                    : link;
        }
    }

    /** Mint buttons on this backend, since the previous server owns its Paper callbacks. */
    static @Nullable Incoming pending(Connection c, UUID player, @Nullable Crew crew, long now)
            throws SQLException {
        if (crew != null && (crew.rank() < 3 || crew.closing() != 0)) return null;
        String sql =
                crew == null
                        ? "SELECT COUNT(*) OVER(),f.name,r.fleet,r.expiry FROM social_fleet_request r JOIN social_fleet f ON f.id=r.fleet WHERE r.uuid=? AND r.invite AND r.expiry>? AND NOT f.closed AND f.dissolve_at=0 LIMIT 1"
                        : "SELECT COUNT(*) OVER(),p.name,r.fleet,r.expiry FROM social_fleet_request r JOIN players p ON r.uuid=p.uuid WHERE r.fleet=? AND NOT r.invite AND r.expiry>? LIMIT 1";
        try (var ps = prepare(c, sql, crew == null ? player : crew.id(), now);
                var row = ps.executeQuery()) {
            if (!row.next()) return null;
            return new Incoming(
                    crew == null ? "초대장" : "신청",
                    row.getInt(1),
                    row.getString(2),
                    token(row.getObject(3, UUID.class), row.getLong(4)));
        }
    }

    record Request(String name, UUID fleet, UUID guest, long expires, String captain)
            implements FleetViews.Entry {
        String ticket() {
            return token(fleet, expires);
        }
    }

    static FleetViews.View inbox(Connection c, Action a, @Nullable Crew m, int offset)
            throws SQLException {
        boolean officers = a.cmd().equals("신청") || a.cmd().equals("보낸초대");
        boolean invite = a.cmd().equals("초대장") || a.cmd().equals("보낸초대");
        if (officers && (m == null || m.rank() < 3))
            throw new Denied(FleetText.text("applications"));
        String sql =
                officers
                        ? "SELECT p.name,r.fleet,r.uuid,r.expiry,'' FROM social_fleet_request r JOIN players p ON p.uuid=r.uuid WHERE r.fleet=?"
                        : """
                          SELECT f.name,r.fleet,r.uuid,r.expiry,COALESCE(p.name,'')
                          FROM social_fleet_request r JOIN social_fleet f ON f.id=r.fleet
                          LEFT JOIN social_crew captain ON captain.fleet=f.id AND captain.grade=4
                          LEFT JOIN players p ON captain.uuid=p.uuid
                          WHERE r.uuid=? AND NOT f.closed AND f.dissolve_at=0
                          """;
        List<FleetViews.Entry> entries = new ArrayList<>();
        try (var ps =
                        prepare(
                                c,
                                sql
                                        + " AND r.invite=? AND r.expiry>? ORDER BY r.expiry,1 LIMIT 11 OFFSET ?",
                                officers ? Objects.requireNonNull(m).id() : a.who(),
                                invite,
                                a.now(),
                                offset);
                var rows = ps.executeQuery()) {
            while (rows.next()) {
                entries.add(
                        new Request(
                                rows.getString(1),
                                rows.getObject(2, UUID.class),
                                rows.getObject(3, UUID.class),
                                rows.getLong(4),
                                rows.getString(5)));
            }
        }
        return FleetViews.View.choices(m, entries);
    }
}
