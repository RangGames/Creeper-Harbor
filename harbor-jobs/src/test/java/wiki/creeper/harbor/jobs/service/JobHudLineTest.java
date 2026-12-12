package wiki.creeper.harbor.jobs.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.junit.jupiter.api.Test;

class JobHudLineTest {

    /** Client advances of the harbor:hud font (bitmap rule (int) (0.5 + width * scale) + 1). */
    private static double advance(char c) {
        if (c == ' ') return 1;
        if (c == '') return -0.5;
        if (c >= '' && c <= '') return -(1 << (c - ''));
        if (c == '') return 1.5;
        if (c >= '\ue140' && c <= '\ue164') return 15; // air icons, 14 wide
        if (c >= '' && c <= '') return 4; // small digits, 5 texels at 0.5
        if (c == '' || c == '') return 2; // ( )
        if (c == '') return 3; // / with its blank column
        return 6; // big glyphs, 5 wide
    }

    private static String text(Component c) {
        StringBuilder out = new StringBuilder();
        if (c instanceof TextComponent t) out.append(t.content());
        c.children().forEach(ch -> out.append(text(ch)));
        return out.toString();
    }

    /** Glyph start x of every visible glyph, from the line start. */
    private static List<Double> starts(String s) {
        List<Double> out = new ArrayList<>();
        double x = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean space = c == ' ' || (c >= '' && c <= '');
            if (!space) out.add(x);
            x += advance(c);
        }
        return out;
    }

    private static double width(String s) {
        double w = 0;
        for (int i = 0; i < s.length(); i++) w += advance(s.charAt(i));
        return w;
    }

    @Test
    void zeroWide() {
        for (long[] v : new long[][] {{0, 10}, {98, 100}, {1234, 1234}, {5, 0}, {99999, 123456}}) {
            for (boolean capped : new boolean[] {false, true}) {
                assertEquals(
                        0.0,
                        width(text(JobHudLine.of(v[0], v[1], capped))),
                        1e-9,
                        v[0] + "/" + v[1]);
            }
        }
    }

    @Test
    void noNeedIsFullOnlyAtTheCap() {
        assertTrue(text(JobHudLine.of(0, 0, true)).startsWith("EXP 100%"));
        assertTrue(text(JobHudLine.of(0, 0, false)).startsWith("EXP 0%"));
    }

    @Test
    void matchesTheDesign() {
        // Design (GUI px from x 5): E 5, X 11, P 17, 9 24, 8 30, % 36, then small glyphs at
        // screen px 87 90 96 102 108 114 119 125 131 137 143 (blank first column of "/" at 114)
        List<Double> s = starts(text(JobHudLine.of(1215, 1234, false)));
        List<Double> want = new ArrayList<>(List.of(0.0, 6.0, 12.0, 19.0, 25.0, 31.0));
        for (int px : new int[] {87, 90, 96, 102, 108, 114, 119, 125, 131, 137, 143}) {
            want.add(px / 2.0 - 5);
        }
        assertEquals(want, s);
    }

    @Test
    void airIconTakesNoWidth() {
        for (int frame = 0; frame < JobHudLine.AIR_FRAMES; frame++) {
            String s = text(JobHudLine.air(frame));
            assertEquals((char) ('\ue140' + frame), s.charAt(0));
            assertEquals(0.0, width(s), 1e-9);
        }
    }
}
