package wiki.creeper.harbor.boss.logic;

/**
 * One player's harpoon combo for the shader HUD (proposed): hits within {@code window} ticks of
 * each other chain, the rank (1 D … 6 SS) follows the chain length. Uses no server API.
 */
public final class ComboMeter {

    private final int window;
    private final int[] rankHits;
    private int count;
    private long lastHit = Long.MIN_VALUE / 2;
    private int rank;
    private long rankAt = Long.MIN_VALUE / 2;
    private int bestRank;
    private double lastDamage;

    /**
     * @param window ticks a combo stays alive after a hit
     * @param rankHits hits needed for each rank (ascending, D first)
     */
    public ComboMeter(int window, int[] rankHits) {
        this.window = Math.max(1, window);
        this.rankHits = rankHits.clone();
    }

    /**
     * A hit landed.
     *
     * @return true when the rank changed
     */
    public boolean hit(long tick, double damage) {
        if (tick - lastHit > window) {
            count = 0;
        }
        count++;
        lastHit = tick;
        lastDamage = damage;
        int r = rankOf(count);
        bestRank = Math.max(bestRank, r);
        if (r != rank) {
            rank = r;
            rankAt = tick;
            return true;
        }
        return false;
    }

    /** Drops a combo that ran out (some time after the HUD faded it). */
    public void expire(long tick) {
        if (count > 0 && tick - lastHit > window + 40) {
            count = 0;
            rank = 0;
        }
    }

    public int rankOf(int hits) {
        int r = 0;
        for (int i = 0; i < rankHits.length; i++) {
            if (hits >= rankHits[i]) {
                r = i + 1;
            }
        }
        return r;
    }

    public int count() {
        return count;
    }

    public int rank() {
        return rank;
    }

    public long lastHit() {
        return lastHit;
    }

    public long rankAt() {
        return rankAt;
    }

    /** Highest rank this fight (result card). */
    public int bestRank() {
        return bestRank;
    }

    public double lastDamage() {
        return lastDamage;
    }

    public int window() {
        return window;
    }
}
