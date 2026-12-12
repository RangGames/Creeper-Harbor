package wiki.creeper.harbor.mahjong.engine;

import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

/** Stronger levels end matches with more points against weaker ones (fixed seeds). */
class BotLevelTest {

    private static final int MATCHES = 160;

    /**
     * Average final points of {@code a} seats minus {@code b} seats (a on 0 and 2, then swapped).
     */
    private static double edge(BotLevel a, BotLevel b) {
        long sumA = 0;
        long sumB = 0;
        for (int m = 0; m < MATCHES; m++) {
            Game g = new Game(1000L + m, (c, s) -> {}, GameSettings.DEFAULT);
            boolean swap = m % 2 == 1;
            for (int s = 0; s < 4; s++) {
                g.setBotLevel(s, (s % 2 == 0) != swap ? a : b);
            }
            g.start();
            int ticks = 0;
            while (!g.over()) {
                g.tick();
                if (++ticks > 400_000) {
                    throw new AssertionError("match " + m + " hangs");
                }
            }
            for (int s = 0; s < 4; s++) {
                if (g.botLevel(s) == a) {
                    sumA += g.score(s);
                } else {
                    sumB += g.score(s);
                }
            }
        }
        double diff = (sumA - sumB) / (2.0 * MATCHES);
        System.out.printf("%s vs %s: %+.0f points per seat per match%n", a, b, diff);
        return diff;
    }

    @Test
    void hardBeatsEasy() {
        assertTrue(edge(BotLevel.HARD, BotLevel.EASY) > 3000);
    }

    @Test
    void normalBeatsEasy() {
        assertTrue(edge(BotLevel.NORMAL, BotLevel.EASY) > 1500);
    }

    @Test
    void hardBeatsNormal() {
        assertTrue(edge(BotLevel.HARD, BotLevel.NORMAL) > 0);
    }
}
