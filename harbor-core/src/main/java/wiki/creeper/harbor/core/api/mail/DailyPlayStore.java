package wiki.creeper.harbor.core.api.mail;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;

/** One row per account and game day. Progress, ledger and mailbox share the transaction. */
public final class DailyPlayStore {
    private DailyPlayStore() {}

    public record Span(LocalDate day, long start, long end) {}

    public static List<Span> spans(
            long start, long end, java.time.ZoneId zone, java.time.LocalTime reset) {
        List<Span> result = new ArrayList<>();
        var at = java.time.Instant.ofEpochMilli(start).atZone(zone);
        LocalDate day =
                at.toLocalTime().isBefore(reset) ? at.toLocalDate().minusDays(1) : at.toLocalDate();
        while (true) {
            long next = day.plusDays(1).atTime(reset).atZone(zone).toInstant().toEpochMilli();
            result.add(new Span(day, start, Math.min(next, end)));
            if (next > end) return result;
            start = next;
            day = day.plusDays(1);
        }
    }

    public record Tier(int minute, long gold, String name, int count, String data) {}

    public record Grant(Tier tier, LedgerEntry entry, long balance) {}

    public record Receipt(LocalDate day, long elapsed, int claimed, List<Grant> grants) {}

    public static Receipt settle(
            Connection c,
            LedgerWriter writer,
            UUID id,
            int season,
            LocalDate day,
            long start,
            long end,
            List<Tier> tiers)
            throws SQLException {
        try (var q =
                c.prepareStatement(
                        "INSERT INTO daily_play(uuid,game_day) VALUES(?,?) ON DUPLICATE KEY UPDATE elapsed_ms=elapsed_ms")) {
            q.setString(1, id.toString());
            q.setDate(2, java.sql.Date.valueOf(day));
            q.executeUpdate();
        }
        long elapsed, through;
        int claimed;
        try (var q =
                c.prepareStatement(
                        "SELECT elapsed_ms,through_ms,claimed FROM daily_play WHERE uuid=? AND game_day=? FOR UPDATE")) {
            q.setString(1, id.toString());
            q.setDate(2, java.sql.Date.valueOf(day));
            try (var rs = q.executeQuery()) {
                if (!rs.next()) throw new SQLException("Missing daily play row");
                through = rs.getLong(2);
                elapsed = rs.getLong(1) + Math.max(0, end - Math.max(start, through));
                claimed = rs.getInt(3);
            }
        }
        List<Grant> grants = new ArrayList<>();
        for (int i = 0; i < tiers.size(); i++) {
            Tier t = tiers.get(i);
            if (elapsed < t.minute() * 60000L || (claimed & (1 << i)) != 0) continue;
            String ref = "daily:" + day + ":" + i;
            LedgerEntry entry =
                    new LedgerEntry(id, Currency.GOLD, t.gold(), LedgerReason.DAILY_PLAY, ref);
            long balance = writer.apply(c, entry);
            if (!MailRows.insert(
                    c,
                    id,
                    season,
                    "item",
                    java.util.Base64.getDecoder().decode(t.data()),
                    0,
                    "daily_play",
                    ref,
                    false,
                    null)) throw new SQLException("Duplicate daily mail");
            grants.add(new Grant(t, entry, balance));
            claimed |= 1 << i;
        }
        try (var q =
                c.prepareStatement(
                        "UPDATE daily_play SET elapsed_ms=?, through_ms=?, claimed=? WHERE uuid=? AND game_day=?")) {
            q.setLong(1, elapsed);
            q.setLong(2, Math.max(through, end));
            q.setInt(3, claimed);
            q.setString(4, id.toString());
            q.setDate(5, java.sql.Date.valueOf(day));
            q.executeUpdate();
        }
        return new Receipt(day, elapsed, claimed, List.copyOf(grants));
    }
}
