package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.object.ObjectContents;

/**
 * Builds the Sora Talk HUD's boss bar title (read by text.vsh and position_tex_color.vsh {@code
 * hbTalk}): the paper panel at the bottom right of the screen, the header and the last {@link
 * #LINES} lines of the room. Like the status HUD the title is zero wide, so the client starts it at
 * the screen centre; each part is moved into its own lane ({@code -1048576 + 256 * lane} GUI pixels
 * from there), drawn, and moved back by its width. The lane tells the shader what the part is.
 */
final class TalkHudLine {

    /** Font of the pen moves (the status HUD's space glyphs) and of the panel glyph. */
    private static final Key SPACE_FONT = Key.key("harbor", "status");

    private static final Key PANEL_FONT = Key.key("harbor", "talk_hud");

    /** Message lines on the panel. */
    static final int LINES = 9;

    /**
     * Width of the text area (GUI px): 3 px inside the panel's inner paper on both sides; left
     * lines start {@link TalkLayout#INDENT} in, past the head.
     */
    static final double WIDTH = 133;

    private static final int PANEL = 0;
    private static final int HEADER = 1;
    private static final int LINE = 2;
    private static final int HEAD = LINE + LINES;

    private static final double BASE = -1048576;
    private static final int LANE = 256;

    /**
     * Advance of the panel glyph (156 x 121 picture drawn 16 px tall): round(156 * 16 / 121) + 1.
     * It is the first part, so the pen is exact everywhere else even if this is off by a pixel.
     */
    private static final double PANEL_ADVANCE = 22;

    /** Advance of a player head text object (proposed; heads are the last parts). */
    private static final double HEAD_ADVANCE = 8;

    private TalkHudLine() {}

    static Component compose(Component header, double headerWidth, List<TalkLayout.Line> lines) {
        TextComponent.Builder out = Component.text();
        part(
                out,
                PANEL,
                0,
                Component.text("", NamedTextColor.WHITE).font(PANEL_FONT),
                PANEL_ADVANCE);
        part(out, HEADER, 0, header, headerWidth);
        // Lines fill the panel from the bottom, like a chat
        int first = LINES - lines.size();
        List<Integer> headRows = new ArrayList<>();
        List<UUID> heads = new ArrayList<>();
        for (int i = 0; i < lines.size(); i++) {
            TalkLayout.Line line = lines.get(i);
            int row = first + i;
            double x =
                    switch (line.align()) {
                        case LEFT -> TalkLayout.INDENT;
                        case RIGHT -> WIDTH - line.width();
                        case CENTER -> (WIDTH - line.width()) / 2;
                    };
            part(out, LINE + row, x, line.text(), line.width());
            UUID head = line.head();
            if (head != null) {
                headRows.add(row);
                heads.add(head);
            }
        }
        for (int i = 0; i < heads.size(); i++) {
            part(
                    out,
                    HEAD + headRows.get(i),
                    0,
                    Component.object(ObjectContents.playerHead(heads.get(i)))
                            .color(NamedTextColor.WHITE),
                    HEAD_ADVANCE);
        }
        return out.build();
    }

    /** The last lines of a laid out room (oldest first). */
    static List<TalkLayout.Line> window(List<TalkLayout.Line> all) {
        return all.size() <= LINES ? all : all.subList(all.size() - LINES, all.size());
    }

    private static void part(
            TextComponent.Builder out, int lane, double dx, Component content, double width) {
        double x = BASE + (double) lane * LANE + dx;
        out.append(Component.text(move(x)).font(SPACE_FONT));
        out.append(content.shadowColor(ShadowColor.none()));
        out.append(Component.text(move(-(x + width))).font(SPACE_FONT));
    }

    /**
     * Space glyphs of harbor:status moving the pen by {@code px}, rounded to half a pixel: U+E300+k
     * moves right by 2^(k-1) px, U+E320+k left (k = 0..22).
     */
    static String move(double px) {
        long halves = Math.round(Math.abs(px) * 2);
        char base = px < 0 ? '' : '';
        StringBuilder sb = new StringBuilder();
        for (int k = 22; k >= 0; k--) {
            if ((halves & (1L << k)) != 0) {
                sb.append((char) (base + k));
            }
        }
        return sb.toString();
    }
}
