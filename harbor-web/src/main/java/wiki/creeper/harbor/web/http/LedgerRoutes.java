package wiki.creeper.harbor.web.http;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerReason;

/**
 * Admin ledger routes (proposed, token scope {@value #SCOPE}): network-wide ledger search and
 * per-player or per-reason totals for a period, read-only from the Common ledger table. Times take
 * an ISO instant, a local date or date-time (server time zone) or a relative span such as {@code
 * 24h}, {@code 7d} or {@code 30m}.
 */
public final class LedgerRoutes {

    static final String SCOPE = "ledger";

    static final List<String> CURRENCIES = List.of("gold", "mulbineul", "all");
    static final List<String> GROUPS = List.of("player", "reason");
    static final List<String> ORDERS = List.of("net", "gained", "spent", "count");

    private static final Pattern RELATIVE = Pattern.compile("(\\d{1,5})([mhd])");

    private LedgerRoutes() {}

    public static void register(Router router, Calls calls) {
        router.get(
                "ledger",
                "[ledger] 원장 검색 (?player=&currency=gold|mulbineul|all&reason=a,b&since=&until=&min_abs=&before_id=&limit=100, 최대 1000. 새것부터)",
                SCOPE,
                r ->
                        search(
                                calls,
                                r.query("player", ""),
                                r.queryChoice("currency", "all", CURRENCIES),
                                reasons(r.query("reason", "")),
                                time(r.query("since", ""), "since"),
                                time(r.query("until", ""), "until"),
                                r.queryLong("min_abs", 0, 0, Long.MAX_VALUE),
                                r.queryLong("before_id", 0, 0, Long.MAX_VALUE),
                                r.queryInt("limit", 100, 1, 1000)));
        router.get(
                "ledger/summary",
                "[ledger] 기간 합계 (?group=player|reason&order=net|gained|spent|count&currency=gold&reason=&since=24h&until=&limit=20, 최대 200)",
                SCOPE,
                r ->
                        summary(
                                calls,
                                r.queryChoice("group", "player", GROUPS),
                                r.queryChoice("order", "net", ORDERS),
                                r.queryChoice("currency", "gold", CURRENCIES),
                                reasons(r.query("reason", "")),
                                orDefault(time(r.query("since", "24h"), "since")),
                                time(r.query("until", ""), "until"),
                                r.queryInt("limit", 20, 1, 200)));
        router.get(
                "ledger/reasons",
                "[ledger] 원장 사유 목록",
                SCOPE,
                r -> {
                    List<String> out = new ArrayList<>();
                    for (LedgerReason reason : LedgerReason.values()) {
                        out.add(reason.name().toLowerCase(Locale.ROOT));
                    }
                    return out;
                });
    }

    private static Instant orDefault(@Nullable Instant t) {
        return t == null ? Instant.now().minus(Duration.ofHours(24)) : t;
    }

    /** Comma-separated reason keys (case-insensitive) → upper-case enum names. */
    static List<String> reasons(String raw) throws Router.ApiException {
        List<String> out = new ArrayList<>();
        if (raw.isBlank()) {
            return out;
        }
        List<String> allowed = new ArrayList<>();
        for (LedgerReason r : LedgerReason.values()) {
            allowed.add(r.name().toLowerCase(Locale.ROOT));
        }
        for (String part : raw.split(",", -1)) {
            String key = part.strip().toLowerCase(Locale.ROOT);
            if (key.isEmpty()) {
                continue;
            }
            if (!allowed.contains(key)) {
                throw Router.ApiException.badParameter("reason", "없는 원장 사유입니다: " + key, allowed);
            }
            out.add(key.toUpperCase(Locale.ROOT));
        }
        return out;
    }

    /** Empty → null; relative span, ISO instant, local date-time or date (server zone). */
    static @Nullable Instant time(String raw, String name) throws Router.ApiException {
        String v = raw.strip();
        if (v.isEmpty()) {
            return null;
        }
        Matcher m = RELATIVE.matcher(v);
        if (m.matches()) {
            long n = Long.parseLong(m.group(1));
            Duration d =
                    switch (m.group(2)) {
                        case "m" -> Duration.ofMinutes(n);
                        case "h" -> Duration.ofHours(n);
                        default -> Duration.ofDays(n);
                    };
            return Instant.now().minus(d);
        }
        ZoneId zone = ZoneId.systemDefault();
        try {
            return Instant.parse(v);
        } catch (DateTimeParseException ignored) {
            // try the next form
        }
        try {
            return LocalDateTime.parse(v).atZone(zone).toInstant();
        } catch (DateTimeParseException ignored) {
            // try the next form
        }
        try {
            return LocalDate.parse(v).atStartOfDay(zone).toInstant();
        } catch (DateTimeParseException e) {
            throw Router.ApiException.badParameter(
                    name,
                    name
                            + "는 24h·7d·30m 같은 기간, 2026-12-04, 2026-12-04T18:00 또는 ISO 시각이어야 합니다: "
                            + v,
                    List.of());
        }
    }

    // ------------------------------------------------------------------ search

    private static Object search(
            Calls calls,
            String player,
            String currency,
            List<String> reasons,
            @Nullable Instant since,
            @Nullable Instant until,
            long minAbs,
            long beforeId,
            int limit)
            throws Router.ApiException {
        UUID uuid = player.isBlank() ? null : CoreRoutes.resolve(calls, player);
        StringBuilder sql =
                new StringBuilder(
                        "SELECT l.id, l.uuid, COALESCE(p.name, ''), l.currency, l.delta, l.balance_after, "
                                + "l.reason, l.ref_id, UNIX_TIMESTAMP(l.created_at),l.cent_delta,l.balance_cents FROM ledger l "
                                + "LEFT JOIN players p ON p.uuid = l.uuid WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        filters(sql, args, uuid, currency, reasons, since, until);
        if (minAbs > 0) {
            sql.append(" AND ABS(l.delta + l.cent_delta / 100.00) >= ?");
            args.add(minAbs);
        }
        if (beforeId > 0) {
            sql.append(" AND l.id < ?");
            args.add(beforeId);
        }
        sql.append(" ORDER BY l.id DESC LIMIT ?");
        args.add(limit);
        var snapshot = calls.api().content().snapshot();
        List<Map<String, Object>> items =
                calls.db(
                        c -> {
                            List<Map<String, Object>> out = new ArrayList<>();
                            try (PreparedStatement ps = prepare(c, sql.toString(), args);
                                    ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    Map<String, Object> m = new LinkedHashMap<>();
                                    m.put("id", rs.getLong(1));
                                    m.put("uuid", rs.getString(2));
                                    m.put("name", rs.getString(3));
                                    m.put("currency", rs.getString(4).toLowerCase(Locale.ROOT));
                                    var delta =
                                            wiki.creeper.harbor.common.ledger.Gold.decimal(
                                                    rs.getLong(5), rs.getInt(10));
                                    m.put("delta", rs.getInt(10) == 0 ? rs.getLong(5) : delta);
                                    m.put(
                                            "balance_after",
                                            rs.getInt(11) == 0
                                                    ? rs.getLong(6)
                                                    : wiki.creeper.harbor.common.ledger.Gold
                                                            .decimal(rs.getLong(6), rs.getInt(11)));
                                    m.put("reason", rs.getString(7).toLowerCase(Locale.ROOT));
                                    String ref = rs.getString(8);
                                    LedgerDescriptions.add(
                                            m,
                                            snapshot,
                                            rs.getString(4),
                                            delta,
                                            rs.getString(7),
                                            ref);
                                    if (ref != null) {
                                        m.put("ref_id", ref);
                                    }
                                    m.put("created_at", epoch(rs.getBigDecimal(9)));
                                    out.add(m);
                                }
                            }
                            return out;
                        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("items", items);
        out.put("next_before_id", items.size() == limit ? items.getLast().get("id") : null);
        return out;
    }

    // ------------------------------------------------------------------ summary

    private static Object summary(
            Calls calls,
            String group,
            String order,
            String currency,
            List<String> reasons,
            Instant since,
            @Nullable Instant until,
            int limit)
            throws Router.ApiException {
        boolean byPlayer = group.equals("player");
        StringBuilder sql =
                new StringBuilder(
                        byPlayer
                                ? "SELECT l.uuid, COALESCE(p.name, ''), "
                                : "SELECT l.reason, '', ");
        sql.append(
                "SUM(GREATEST(l.delta + l.cent_delta / 100.00, 0)), "
                        + "SUM(GREATEST(-l.delta - l.cent_delta / 100.00, 0)), "
                        + "SUM(l.delta + l.cent_delta / 100.00), COUNT(*), UNIX_TIMESTAMP(MAX(l.created_at)) FROM ledger l "
                        + "LEFT JOIN players p ON p.uuid = l.uuid WHERE 1 = 1");
        List<Object> args = new ArrayList<>();
        filters(sql, args, null, currency, reasons, since, until);
        sql.append(byPlayer ? " GROUP BY l.uuid, p.name" : " GROUP BY l.reason");
        sql.append(
                switch (order) {
                    case "gained" -> " ORDER BY 3 DESC";
                    case "spent" -> " ORDER BY 4 DESC";
                    case "count" -> " ORDER BY 6 DESC";
                    default -> " ORDER BY 5 DESC";
                });
        sql.append(" LIMIT ?");
        args.add(limit);
        List<Map<String, Object>> rows =
                calls.db(
                        c -> {
                            List<Map<String, Object>> out = new ArrayList<>();
                            try (PreparedStatement ps = prepare(c, sql.toString(), args);
                                    ResultSet rs = ps.executeQuery()) {
                                while (rs.next()) {
                                    Map<String, Object> m = new LinkedHashMap<>();
                                    if (byPlayer) {
                                        m.put("uuid", rs.getString(1));
                                        m.put("name", rs.getString(2));
                                    } else {
                                        m.put("reason", rs.getString(1).toLowerCase(Locale.ROOT));
                                        m.put(
                                                "reason_label",
                                                LedgerDescriptions.label(rs.getString(1)));
                                    }
                                    m.put("gained", rs.getBigDecimal(3).setScale(2));
                                    m.put("spent", rs.getBigDecimal(4).setScale(2));
                                    m.put("net", rs.getBigDecimal(5).setScale(2));
                                    m.put("count", rs.getLong(6));
                                    java.math.BigDecimal last = rs.getBigDecimal(7);
                                    if (last != null) {
                                        m.put("last_at", epoch(last));
                                    }
                                    out.add(m);
                                }
                            }
                            return out;
                        });
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("group", group);
        out.put("currency", currency);
        out.put("since", since.toString());
        out.put("until", until == null ? null : until.toString());
        out.put("rows", rows);
        return out;
    }

    // ------------------------------------------------------------------ SQL

    private static void filters(
            StringBuilder sql,
            List<Object> args,
            @Nullable UUID uuid,
            String currency,
            List<String> reasons,
            @Nullable Instant since,
            @Nullable Instant until) {
        if (uuid != null) {
            sql.append(" AND l.uuid = ?");
            args.add(uuid.toString());
        }
        if (!currency.equals("all")) {
            sql.append(" AND l.currency = ?");
            args.add(currency.toUpperCase(Locale.ROOT));
        }
        if (!reasons.isEmpty()) {
            sql.append(" AND l.reason IN (");
            for (int i = 0; i < reasons.size(); i++) {
                sql.append(i == 0 ? "?" : ", ?");
                args.add(reasons.get(i));
            }
            sql.append(")");
        }
        if (since != null) {
            sql.append(" AND l.created_at >= FROM_UNIXTIME(?)");
            args.add(seconds(since));
        }
        if (until != null) {
            sql.append(" AND l.created_at < FROM_UNIXTIME(?)");
            args.add(seconds(until));
        }
    }

    /**
     * Times go through epoch seconds on the DB side (UNIX_TIMESTAMP · FROM_UNIXTIME): the DB keeps
     * TIMESTAMP wall-clock values in its own session time zone, which is not the server JVM zone,
     * so reading them with getTimestamp shifted every time by the zone difference.
     */
    private static java.math.BigDecimal seconds(Instant t) {
        return java.math.BigDecimal.valueOf(t.toEpochMilli()).movePointLeft(3);
    }

    private static String epoch(java.math.BigDecimal seconds) {
        return Instant.ofEpochMilli(seconds.movePointRight(3).longValue()).toString();
    }

    private static PreparedStatement prepare(Connection c, String sql, List<Object> args)
            throws SQLException {
        PreparedStatement ps = c.prepareStatement(sql);
        for (int i = 0; i < args.size(); i++) {
            ps.setObject(i + 1, args.get(i));
        }
        return ps;
    }
}
