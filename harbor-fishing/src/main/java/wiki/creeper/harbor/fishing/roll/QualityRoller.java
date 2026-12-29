package wiki.creeper.harbor.fishing.roll;

import java.util.random.RandomGenerator;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Quality;

/** Independent length and quality draws. Only stars are subject to the job cap. */
public final class QualityRoller {

    /** Result. capped means it hit the job cap. */
    public record Rolled(double sizeCm, Quality quality, boolean capped) {}

    private QualityRoller() {}

    public static Rolled roll(
            FishDef fish, double luck, Quality cap, double[] bounds, RandomGenerator random) {
        return roll(fish, luck, cap, bounds, random, 0, 0);
    }

    /** Only direct angling supplies a rod bonus and a trophy chance. */
    public static Rolled roll(
            FishDef fish,
            double luck,
            Quality cap,
            double[] bounds,
            RandomGenerator random,
            double rodLuck,
            double trophyChance) {
        double quality = draw(luck, random);
        int stars = starsFor(quality, bounds);
        boolean capped = stars > cap.stars();
        double length = draw(luck + rodLuck, random);
        double size = fish.sizeMin() + (fish.sizeMax() - fish.sizeMin()) * length;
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
