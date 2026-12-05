package wiki.creeper.harbor.boss.logic;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

/**
 * Glyph puzzle state (pure logic): the mural shows the glyphs in a per-run order and the party has
 * to press them in that order. A wrong press resets the progress.
 */
public final class GlyphSequence {

    /** Result of one press. */
    public enum Press {
        /** Correct glyph, more to go. */
        CORRECT,
        /** Correct glyph and the sequence is complete. */
        SOLVED,
        /** Wrong glyph: progress back to the start. */
        WRONG,
        /**
         * Already lit glyph pressed again while unlit glyphs remain, or a double press (ignored).
         */
        REPEAT
    }

    private final List<Integer> order;
    private int progress;

    public GlyphSequence(List<Integer> order) {
        if (order.isEmpty()) {
            throw new IllegalArgumentException("빈 문양 순서");
        }
        this.order = List.copyOf(order);
    }

    /** Shuffled order of the given glyph numbers (seeded, so a run can be reproduced). */
    public static GlyphSequence shuffled(List<Integer> glyphs, long seed) {
        List<Integer> order = new ArrayList<>(glyphs);
        Collections.sort(order);
        Collections.shuffle(order, new Random(seed));
        return new GlyphSequence(order);
    }

    public List<Integer> order() {
        return order;
    }

    /** Number of glyphs already lit. */
    public int progress() {
        return progress;
    }

    public boolean solved() {
        return progress >= order.size();
    }

    /** Whether the glyph is already lit in this attempt. */
    public boolean lit(int glyph) {
        return order.subList(0, progress).contains(glyph);
    }

    public Press press(int glyph) {
        if (solved()) {
            return Press.REPEAT;
        }
        // The expected glyph first: a longer order may use a glyph again (DungeonPlan.glyphOrder)
        if (order.get(progress) == glyph) {
            progress++;
            return solved() ? Press.SOLVED : Press.CORRECT;
        }
        // Once the expected glyph is itself lit (the repeated part of a longer order) every glyph
        // is lit, so a lit glyph is a real mistake there; only a double press of the glyph just
        // pressed stays ignored. Otherwise no press could ever fail and replay the order.
        boolean repeating = lit(order.get(progress));
        if (lit(glyph) && (!repeating || order.get(progress - 1) == glyph)) {
            return Press.REPEAT;
        }
        progress = 0;
        return Press.WRONG;
    }

    public void reset() {
        progress = 0;
    }
}
