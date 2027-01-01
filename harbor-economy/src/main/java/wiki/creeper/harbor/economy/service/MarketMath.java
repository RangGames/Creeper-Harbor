package wiki.creeper.harbor.economy.service;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.OptionalLong;
import java.util.SplittableRandom;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.economy.content.EconomyBalance;

/** Market formulas (no server API; unit tested). */
public final class MarketMath {

    private MarketMath() {}

    /** Shared by sale settlement, the in-game board and public reference prices. */
    public static OptionalLong unitPrice(
            FishDef fish, Quality quality, double coef, double multiplier, EconomyBalance b) {
        var cents =
                unitCents(
                        fish, quality, (fish.sizeMin() + fish.sizeMax()) / 2, coef, multiplier, b);
        return cents.isEmpty() ? OptionalLong.empty() : OptionalLong.of(cents.getAsLong() / 100);
    }

    /** Relative length keeps the midpoint at the existing reference price. */
    public static OptionalLong unitCents(
            FishDef fish,
            Quality quality,
            double size,
            double coef,
            double multiplier,
            EconomyBalance b) {
        if (!fish.sellable() || fish.releaseOnly() || !Double.isFinite(size))
            return OptionalLong.empty();
        double span = fish.sizeMax() - fish.sizeMin();
        double spread = Math.clamp(b.balance().number("economy.size_spread", 0.25), 0, 1);
        double factor = 1;
        if (span > 0) {
            double position = Math.clamp((size - fish.sizeMin()) / span, 0, 1);
            factor += spread * (2 * position - 1);
            if (size > fish.sizeMax() && fish.sizeMax() > 0)
                factor +=
                        spread * Math.clamp((size - fish.sizeMax()) / (fish.sizeMax() * 0.2), 0, 1);
        }
        double region = b.regionFactor(fish.region().id().name());
        if (!Double.isFinite(coef)
                || !Double.isFinite(multiplier)
                || !Double.isFinite(factor)
                || !Double.isFinite(region)) return OptionalLong.empty();
        java.math.BigDecimal price =
                java.math.BigDecimal.valueOf(fish.basePrice())
                        .multiply(java.math.BigDecimal.valueOf(b.qualityMult(quality)))
                        .multiply(java.math.BigDecimal.valueOf(coef))
                        .multiply(java.math.BigDecimal.valueOf(multiplier))
                        .multiply(java.math.BigDecimal.valueOf(region))
                        .multiply(
                                java.math.BigDecimal.valueOf(factor)
                                        .setScale(12, java.math.RoundingMode.HALF_UP));
        if (fish.grade() == Grade.LEGENDARY)
            price = price.min(java.math.BigDecimal.valueOf(b.legendCap()));
        if (price.signum() <= 0
                || price.compareTo(java.math.BigDecimal.valueOf(Long.MAX_VALUE / 100 / 4096)) > 0)
            return OptionalLong.empty();
        return OptionalLong.of(
                price.movePointRight(2)
                        .setScale(0, java.math.RoundingMode.HALF_UP)
                        .longValueExact());
    }

    public static List<Long> referenceCents(
            FishDef fish, double sizeCm, double coef, EconomyBalance balance) {
        List<Long> result = new ArrayList<>(Quality.MAX);
        for (int stars = Quality.MIN; stars <= Quality.MAX; stars++) {
            var amount = unitCents(fish, Quality.of(stars), sizeCm, coef, 1, balance);
            if (amount.isEmpty()) return List.of();
            result.add(amount.getAsLong());
        }
        return List.copyOf(result);
    }

    public static List<Long> prices(
            FishDef fish, double coef, double multiplier, EconomyBalance b) {
        List<Long> prices = new ArrayList<>(Quality.MAX);
        for (int stars = Quality.MIN; stars <= Quality.MAX; stars++) {
            unitPrice(fish, Quality.of(stars), coef, multiplier, b).ifPresent(prices::add);
        }
        return List.copyOf(prices);
    }

    /**
     * Reserve room for hourly demand even when sales are zero. Zero swing restores legacy pricing.
     */
    public static double coefficient(
            String id, Instant hour, long sales, double s0, EconomyBalance balance) {
        double swing = balance.demandSwing();
        double gap = 1 - sales / Math.max(1e-9, s0);
        double slope = balance.marketK();
        if (gap > 0 && swing > 0) {
            slope = Math.min(slope, balance.marketMax() - 1 - swing);
        }
        // Use the stored market hour so restarts, forecasts and bulk quotes agree.
        long seed =
                ((long) id.hashCode() << 32) ^ hour.truncatedTo(ChronoUnit.HOURS).getEpochSecond();
        double demand = swing * new SplittableRandom(seed).nextDouble(-1.0, 1.0);
        return Math.clamp(1 + slope * gap + demand, balance.marketMin(), balance.marketMax());
    }

    /**
     * Expected appearance share: the grade's share of base weights in that region × the species'
     * share of weights within the grade. Legendary and mythic are 0 (not in normal rolls).
     *
     * @param gradeWeights grade base weights (60 · 25 · 10 · 4)
     */
    public static double expectedShare(
            FishDef fish, Iterable<FishDef> regionFish, Map<Grade, Double> gradeWeights) {
        double gradeTotal = 0;
        double sameGradeWeight = 0;
        java.util.EnumSet<Grade> present = java.util.EnumSet.noneOf(Grade.class);
        for (FishDef f : regionFish) {
            present.add(f.grade());
            if (f.grade() == fish.grade()) {
                sameGradeWeight += f.weight();
            }
        }
        for (Grade g : present) {
            gradeTotal += gradeWeights.getOrDefault(g, 0.0);
        }
        double gradeShare =
                gradeTotal <= 0 ? 0 : gradeWeights.getOrDefault(fish.grade(), 0.0) / gradeTotal;
        return sameGradeWeight <= 0 ? 0 : gradeShare * fish.weight() / sameGradeWeight;
    }

    /**
     * Next-hour forecast next_coef (docs 20 7.4 step 5): subtracts the sales that will drop out of
     * the window in the next hour and assumes the sales pace of the last hour continues.
     *
     * @param leaving sales of the hour that drops out of the 24-hour window at the next hour mark
     * @param lastHour sales in the last hour
     */
    public static double forecast(
            String id,
            Instant hour,
            long sales,
            long leaving,
            long lastHour,
            double s0,
            EconomyBalance balance) {
        return coefficient(
                id,
                hour.plus(1, ChronoUnit.HOURS),
                Math.max(0, sales - leaving + lastHour),
                s0,
                balance);
    }

    /**
     * Bulk-sale slippage (docs 20 7.4, proposed): when selling more of one species than the
     * threshold, uses the average of the current M and "the M after this sale is reflected" instead
     * of M. Economy line "Bulk Trade" (bulk_sell_slip −0.15/rank) reduces the drop.
     *
     * @param sales current 24-hour sales volume S
     * @param count number of fish in this batch
     * @param slip sum of bulk_sell_slip modifiers (default 0; more negative means a smaller drop)
     */
    public static double bulkCoefficient(
            String id,
            Instant hour,
            double current,
            long sales,
            int count,
            double s0,
            double slip,
            EconomyBalance balance) {
        if (count <= balance.bulkThreshold() || s0 <= 0) {
            return current;
        }
        double after = coefficient(id, hour, sales + count, s0, balance);
        if (after >= current) {
            return current;
        }
        double average = (current + after) / 2;
        double factor = Math.clamp(1 + slip, 0.0, 1.0);
        return current - (current - average) * factor;
    }
}
