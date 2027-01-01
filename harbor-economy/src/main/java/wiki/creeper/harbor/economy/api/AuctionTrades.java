package wiki.creeper.harbor.economy.api;

import java.time.Instant;
import java.util.List;

/** Public sales for one active listing. Prices and totals are whole gold, before fees. */
public record AuctionTrades(
        String itemId,
        Instant asOf,
        int days,
        boolean comparable,
        List<Sale> sales,
        List<Bucket> series,
        List<String> lore) {
    public AuctionTrades(
            String itemId,
            Instant asOf,
            int days,
            boolean comparable,
            List<Sale> sales,
            List<Bucket> series) {
        this(itemId, asOf, days, comparable, sales, series, List.of());
    }

    public AuctionTrades withLore(List<String> lines) {
        return new AuctionTrades(itemId, asOf, days, comparable, sales, series, List.copyOf(lines));
    }

    public record Sale(Instant soldAt, int amount, long price) {}

    /** Zero is the most recent 24 hours. Omit empty buckets. */
    public record Bucket(
            int daysAgo,
            long trades,
            long volume,
            long total,
            long minUnitCents,
            long maxUnitCents) {}
}
