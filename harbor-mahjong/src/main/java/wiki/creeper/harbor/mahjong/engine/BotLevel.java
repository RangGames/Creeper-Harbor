package wiki.creeper.harbor.mahjong.engine;

/** Bot strength. */
public enum BotLevel {
    /** Plays for speed only, makes mistakes, never folds, calls without a yaku. */
    EASY,
    /** The original datapack bot. */
    NORMAL,
    /**
     * Looks a draw ahead for good waits, reads safe tiles after a riichi, folds and pushes by
     * value.
     */
    HARD
}
