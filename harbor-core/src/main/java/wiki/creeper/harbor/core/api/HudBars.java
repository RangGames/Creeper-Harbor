package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * Ids of the HUD's own boss bars (proposed): bars whose titles the pack's text shader moves
 * elsewhere (Harbor-Jobs EXP line, Harbor-Social status HUD). Such a bar is drawn invisible and is
 * kept behind every other boss bar, so real bars stay at the top of the screen: its owner removes
 * and adds it again whenever another bar is added. A HUD bar id has a fixed upper half, so owners
 * can tell each other's bars apart and do not keep re-adding behind one another.
 */
public final class HudBars {

    private static final long MARK = 0x4842_5544L; // "HBUD"

    private HudBars() {}

    /** A new id for a HUD bar. */
    public static UUID newId() {
        ThreadLocalRandom r = ThreadLocalRandom.current();
        return new UUID((MARK << 32) | (r.nextLong() & 0xFFFF_FFFFL), r.nextLong());
    }

    /** Whether the bar is a HUD bar (made by {@link #newId}). */
    public static boolean isHud(UUID id) {
        return (id.getMostSignificantBits() >>> 32) == MARK;
    }
}
