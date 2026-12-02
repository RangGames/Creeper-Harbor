package wiki.creeper.harbor.boss.logic;

/**
 * Dungeon oxygen step (pure logic, once per second). Same rule as World's ash trench oxygen: −1 per
 * second under water (×{@code noHelmetMult} without a diving helmet), refills out of water or in an
 * air pocket.
 */
public final class OxygenGauge {

    private OxygenGauge() {}

    /**
     * @param current oxygen seconds now
     * @param underwater whether the player's head is under water
     * @param pocket whether the player is inside an air pocket
     * @param helmet whether the player wears a diving helmet
     * @return oxygen after one second, in [0, max]
     */
    public static double step(
            double current,
            double max,
            boolean underwater,
            boolean pocket,
            boolean helmet,
            double recover,
            double noHelmetMult) {
        if (!underwater || pocket) {
            return Math.min(max, current + recover);
        }
        double use = helmet ? 1.0 : noHelmetMult;
        return Math.max(0, Math.min(max, current - use));
    }
}
