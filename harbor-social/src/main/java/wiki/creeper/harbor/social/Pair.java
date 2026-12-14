package wiki.creeper.harbor.social;

import java.util.UUID;

/** Two players in a fixed order (by UUID string), the key of a friendship row and a 1:1 room. */
public record Pair(UUID a, UUID b) {

    public static Pair of(UUID x, UUID y) {
        return x.toString().compareTo(y.toString()) <= 0 ? new Pair(x, y) : new Pair(y, x);
    }

    /** The other player of the pair. */
    public UUID other(UUID self) {
        return a.equals(self) ? b : a;
    }

    /** Key of the 1:1 room of the pair. */
    public String dmKey() {
        return a + ":" + b;
    }
}
