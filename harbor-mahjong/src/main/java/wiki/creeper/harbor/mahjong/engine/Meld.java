package wiki.creeper.harbor.mahjong.engine;

/**
 * A called (or concealed-kan) set.
 *
 * @param type kind of set (its code is the shader's meld type)
 * @param tile lowest tile of a chi, otherwise the tile
 * @param from seat the tile came from (the owner for a concealed kan)
 */
public record Meld(Type type, int tile, int from) {

    public enum Type {
        CHI(1),
        PON(2),
        /** Open kan: called from a discard, or added to a pon. */
        OPEN_KAN(3),
        CONCEALED_KAN(4);

        public final int code;

        Type(int code) {
            this.code = code;
        }
    }

    public boolean kan() {
        return type == Type.OPEN_KAN || type == Type.CONCEALED_KAN;
    }

    /** Whether it opens the hand (a concealed kan does not). */
    public boolean open() {
        return type != Type.CONCEALED_KAN;
    }

    /** Adds the meld's tiles to a count array (a kan counts four). */
    public void addTo(int[] counts) {
        switch (type) {
            case CHI -> {
                counts[tile]++;
                counts[tile + 1]++;
                counts[tile + 2]++;
            }
            case PON -> counts[tile] += 3;
            case OPEN_KAN, CONCEALED_KAN -> counts[tile] += 4;
        }
    }
}
