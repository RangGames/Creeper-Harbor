package wiki.creeper.harbor.mahjong.engine;

/**
 * Table rules a host can change between matches, as bit flags.
 *
 * @param flags the {@code F_*} bits that are on
 */
public record Rules(int flags) {

    /** Half game (east and south rounds) instead of east only. */
    public static final int F_SOUTH = 1;

    /** All simples counts with open melds. */
    public static final int F_KUITAN = 1 << 1;

    /** Ura dora on a riichi win. */
    public static final int F_URA = 1 << 2;

    public static final int F_IPPATSU = 1 << 3;

    /** Abortive draws: nine terminals, four winds, four riichi, four kans, triple ron. */
    public static final int F_ABORTIVE = 1 << 4;

    /** Nagashi mangan at an exhaustive draw. */
    public static final int F_NAGASHI = 1 << 5;

    /** Renhou (ron before the first own draw) as yakuman. */
    public static final int F_RENHOU = 1 << 6;

    /** Several players may ron the same tile (otherwise the first after the discarder). */
    public static final int F_DOUBLE_RON = 1 << 7;

    /**
     * Thirteen-wait kokushi, single-wait suuankou, pure nine gates and big four winds count twice.
     */
    public static final int F_DOUBLE_YAKUMAN = 1 << 8;

    /** Half game: west rounds while nobody has 30000 after south 4. */
    public static final int F_WEST = 1 << 9;

    /** One red five per suit (a dora each). */
    public static final int F_RED = 1 << 10;

    /** Points one must reach for the match to end after the last round (west extension). */
    public static final int TARGET = 30000;

    /** The usual rules of online riichi (east game). */
    public static final Rules DEFAULT =
            new Rules(
                    F_KUITAN
                            | F_URA
                            | F_IPPATSU
                            | F_ABORTIVE
                            | F_NAGASHI
                            | F_DOUBLE_RON
                            | F_DOUBLE_YAKUMAN
                            | F_WEST
                            | F_RED);

    /** Ranked matches: a half game with the usual rules. */
    public static final Rules RANKED = new Rules(DEFAULT.flags | F_SOUTH);

    public boolean has(int flag) {
        return (flags & flag) != 0;
    }

    public Rules toggle(int flag) {
        return new Rules(flags ^ flag);
    }

    public boolean south() {
        return has(F_SOUTH);
    }

    public boolean kuitan() {
        return has(F_KUITAN);
    }

    public boolean ura() {
        return has(F_URA);
    }

    public boolean ippatsu() {
        return has(F_IPPATSU);
    }

    public boolean abortive() {
        return has(F_ABORTIVE);
    }

    /** Index of the last regular round (3 = east 4, 7 = south 4). */
    public int lastRound() {
        return south() ? 7 : 3;
    }
}
