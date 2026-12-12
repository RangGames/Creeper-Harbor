package wiki.creeper.harbor.mahjong.engine;

/**
 * Timeouts in ticks; they only apply while two or more humans are seated (a lone human may think as
 * long as they like, as in the original).
 */
public record GameSettings(int reactTicks, int turnTicks, int resultTicks) {
    public static final GameSettings DEFAULT = new GameSettings(160, 600, 400);
}
