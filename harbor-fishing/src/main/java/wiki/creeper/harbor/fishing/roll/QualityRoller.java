package wiki.creeper.harbor.fishing.roll;

import java.util.random.RandomGenerator;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.fishing.content.FishingBalance;

/** Independent length and quality draws. Only stars are subject to the job cap. */
public final class QualityRoller {

    /** Result. capped means it hit the job cap. */
    public record Rolled(double sizeCm, Quality quality, boolean capped) {}

    private QualityRoller() {}

    public static Rolled roll(
            FishDef fish,
            double luck,
            Quality cap,
            FishingBalance balance,
            RandomGenerator random) {
        return roll(fish, luck, cap, balance, random, 0, 0);
    }

    /** Only direct angling supplies a rod bonus and a trophy chance. */
    public static Rolled roll(
            FishDef fish,
            double luck,
            Quality cap,
            FishingBalance balance,
            RandomGenerator random,
            double rodLuck,
            double trophyChance) {
        double quality = draw(luck, random);
        int stars = starsFor(quality, balance.qualityBounds());
        boolean capped = stars > cap.stars();
        double length = draw(luck + rodLuck, random);
        double size = ordinarySize(fish, length, balance.sizeWeights());
        if (trophyChance > 0
                && fish.sizeMax() > fish.sizeMin()
                && random.nextDouble() < trophyChance) {
            // Bias towards modest overshoots. Even the smallest trophy must beat the
            // normal maximum after rounding to the record's 0.1 cm precision.
            double first = Math.floor(fish.sizeMax() * 10) + 1;
            double last = Math.floor(recordLimit(fish) * 10);
            if (last >= first) {
                size = (first + Math.floor((last - first + 1) * length * length)) / 10;
            }
        }
        return new Rolled(
                Math.round(size * 10) / 10.0, Quality.of(Math.min(stars, cap.stars())), capped);
    }

    /** Invert the weighted CDF on the same tenths of a centimetre that the leaderboard stores. */
    private static double ordinarySize(FishDef fish, double quantile, double[] weights) {
        long min = Math.round(fish.sizeMin() * 10);
        long span = Math.round(fish.sizeMax() * 10) - min;
        if (span < weights.length) return (min + Math.round(span * quantile)) / 10.0;
        double total = 0;
        for (double weight : weights) total += weight;
        double offset = Math.min(quantile * total, Math.nextDown(total));
        double cumulative = 0;
        for (int i = 0; i < weights.length; i++) {
            double next = cumulative + weights[i];
            if (offset < next) {
                long start = Math.ceilDiv(span * i, weights.length);
                long end =
                        i == weights.length - 1
                                ? span + 1
                                : Math.ceilDiv(span * (i + 1), weights.length);
                double fraction = (offset - cumulative) / weights[i];
                return (min + Math.min(end - 1, start + (long) (fraction * (end - start)))) / 10.0;
            }
            cumulative = next;
        }
        throw new IllegalStateException("Invalid fish size quantile");
    }

    private static double draw(double luck, RandomGenerator random) {
        return Math.pow(random.nextDouble(), 1 / (1 + Math.max(0, luck)));
    }

    /** Hard validation limit for direct catches, including trophies (proposed). */
    public static double recordLimit(FishDef fish) {
        return fish.sizeMax() > fish.sizeMin() ? fish.sizeMax() * 1.20 : fish.sizeMax();
    }

    static int starsFor(double x, double[] bounds) {
        int stars = 1;
        for (double bound : bounds) {
            if (x >= bound) {
                stars++;
            }
        }
        return Math.min(stars, Quality.MAX);
    }
}
