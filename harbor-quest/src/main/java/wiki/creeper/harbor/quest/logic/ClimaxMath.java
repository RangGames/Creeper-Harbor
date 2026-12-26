package wiki.creeper.harbor.quest.logic;

import wiki.creeper.harbor.quest.content.ProgressRules;

/**
 * Climax unlock check (docs 20 6.4): donation rate ≥ threshold + ch. 7 clears ≥ max(minimum capped
 * by population, active players × ratio).
 */
public final class ClimaxMath {

    private ClimaxMath() {}

    public static int requiredClears(ProgressRules rules, long activePlayers) {
        long byRatio = (long) Math.ceil(activePlayers * rules.clearRatio());
        // A tiny season can still finish if everyone completes the chapter. An empty season
        // never opens automatically, even if old recap data exists.
        long floor =
                activePlayers > 0 ? Math.min(rules.minClears(), activePlayers) : rules.minClears();
        return (int) Math.min(Integer.MAX_VALUE, Math.max(floor, byRatio));
    }

    public static boolean ready(
            ProgressRules rules, double donationRate, long clears, long activePlayers) {
        return activePlayers > 0
                && donationRate + 1e-9 >= rules.donationRate()
                && clears >= requiredClears(rules, activePlayers);
    }
}
