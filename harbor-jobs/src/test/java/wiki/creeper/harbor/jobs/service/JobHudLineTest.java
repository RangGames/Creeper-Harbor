package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.GlyphText;

class JobHudLineTest {

    /** Client advances of the harbor:hud font's spaces and air icons. */
    private static double hudAdvance(char c) {
        if (c == '') return -0.5;
        if (c >= '' && c <= '') return -(1 << (c - ''));
        if (c >= '' && c <= '') return 15; // air icons, 14 wide
        throw new AssertionError("unexpected hud glyph " + (int) c);
    }

    /** Width of a line: text parts by GlyphText, harbor:hud parts by their advances. */
    private static double width(Component c) {
        double w = 0;
        if (c instanceof TextComponent t) {
            if (JobHudLine.FONT.equals(c.font())) {
                for (char ch : t.content().toCharArray()) w += hudAdvance(ch);
            } else {
                w += GlyphText.width(Component.text(t.content()).font(c.font()));
            }
        }
        for (Component child : c.children()) w += width(child);
        return w;
    }

    private static String text(Component c) {
        StringBuilder out = new StringBuilder();
        if (c instanceof TextComponent t && !JobHudLine.FONT.equals(c.font())) {
            out.append(t.content());
        }
        c.children().forEach(ch -> out.append(text(ch)));
        return out.toString();
    }

    @Test
    void zeroWide() {
        for (long[] v : new long[][] {{0, 10}, {98, 100}, {1234, 1234}, {5, 0}, {99999, 123456}}) {
            for (boolean capped : new boolean[] {false, true}) {
                assertEquals(
                        0.0, width(JobHudLine.of(v[0], v[1], capped)), 1e-9, v[0] + "/" + v[1]);
            }
        }
    }

    @Test
    void noNeedIsFullOnlyAtTheCap() {
        assertEquals("EXP 100%", text(JobHudLine.of(0, 0, true)));
        assertEquals("EXP 0%", text(JobHudLine.of(0, 0, false)));
    }

    @Test
    void numbersInTheSmallFont() {
        Component line = JobHudLine.of(1215, 1234, false);
        assertEquals("EXP 98% (1215/1234)", text(line));
        assertEquals(
                net.kyori.adventure.key.Key.key("minecraft", "default"),
                line.children().getFirst().font());
        Component numbers = line.children().get(1);
        assertEquals(GlyphText.SMALL_FONT, numbers.font());
        assertTrue(line.children().stream().allMatch(c -> JobHudLine.SMALL.equals(c.color())));
    }

    @Test
    void airTimerPreservesExpFontsAndAlignment() {
        Component line = JobHudLine.of(98, 100, false);
        assertEquals(line, JobHudLine.title(line, -1));
        for (int frame = 0; frame < JobHudLine.AIR_FRAMES; frame++) {
            Component title = JobHudLine.title(line, frame);
            assertNull(title.font());
            assertEquals(2, title.children().size());
            assertEquals(JobHudLine.air(frame), title.children().get(0));
            assertEquals(line, title.children().get(1));
            assertEquals(0.0, width(title), 1e-9);
        }
    }

    @Test
    void crossingTheLevelCapLeavesOnlyExpAndOptionalAir() {
        Component before = JobHudLine.of(99, 100, false);
        Component capped = JobHudLine.of(0, 0, true);
        for (int frame = -1; frame < JobHudLine.AIR_FRAMES; frame++) {
            Component first = JobHudLine.title(before, frame);
            Component last = JobHudLine.title(capped, frame);
            assertEquals("EXP 99% (99/100)", text(first));
            assertEquals("EXP 100%", text(last));
            assertEquals(0.0, width(first), 1e-9);
            assertEquals(0.0, width(last), 1e-9);
        }
    }

    @Test
    void airIconTakesNoWidth() {
        for (int frame = 0; frame < JobHudLine.AIR_FRAMES; frame++) {
            Component air = JobHudLine.air(frame);
            assertEquals((char) ('' + frame), ((TextComponent) air).content().charAt(0));
            assertEquals(0.0, width(air), 1e-9);
        }
    }
}
