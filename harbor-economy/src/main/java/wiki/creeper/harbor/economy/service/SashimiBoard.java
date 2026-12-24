package wiki.creeper.harbor.economy.service;

import java.time.Duration;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.title.Title;

/** A subtitle draws a 288 x 128 GUI-pixel board, independent of the camera and world light. */
final class SashimiBoard {
    private static final Key FONT = Key.key("harbor", "sashimi");
    private static final Title.Times TIMES =
            Title.Times.times(Duration.ZERO, Duration.ofMillis(900), Duration.ZERO);
    private final StringBuilder glyphs = new StringBuilder();
    private int pen;

    private void move(int x) {
        glyphs.append((char) (0xe800 + x - pen));
        pen = x;
    }

    // Each sprite has a transparent registration pixel on its right edge.
    private void layer(int code, int x, int width) {
        move(Math.round(x * .4f));
        glyphs.append((char) code);
        pen += width * 2 / 5 + 1;
    }

    static String frame(Sashimi s) {
        var b = new SashimiBoard();
        int art = s.style.art();
        int edge = 197 - 3 * s.used;
        int x = edge - 3 * s.width;
        b.layer(0xe000 + art * 32 + s.used, 0, 225);
        b.layer(0xe280 + s.count, 225, 135);
        for (int i = 0; i < s.count; i++)
            b.layer(0xe300 + art * 9 + s.slice(i) - 1, 250 + 24 * i, 40);
        if (!s.complete()) {
            int band = art * 3 + s.count;
            int frame = Math.min(38, Math.round(s.depth() * .345f));
            b.layer(0xe100 + 9 * (s.target() - 1) + s.width - 1, 0, 180);
            b.layer(0xe150 + s.target() - 1, edge - 32, 40);
            b.layer(0xe160 + band, 200, 20);
            b.layer(0xe170 + band, x - 20, 25);
            b.layer(0xe200 + frame, x - 20, 50);
            b.layer(0xe240 + frame, 200, 25);
        }
        b.move(144);
        return b.glyphs.toString();
    }

    static Title title(Sashimi s) {
        return Title.title(
                Component.empty(),
                Component.text(frame(s)).font(FONT).shadowColor(ShadowColor.none()),
                TIMES);
    }

    private SashimiBoard() {}
}
