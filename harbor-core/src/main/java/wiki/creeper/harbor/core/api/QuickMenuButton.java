package wiki.creeper.harbor.core.api;

import java.util.Map;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import wiki.creeper.harbor.common.content.type.QuickMenu;

/** Shared button artwork for the quick actions registry and live dialogs. */
public final class QuickMenuButton {
    private QuickMenuButton() {}

    /** Font with the button pictures and icons (and, by reference, the space glyphs). */
    private static final Key SKIN_FONT = Key.key("harbor", "quick_menu");

    private record Skin(char wide, char left, char right) {
        String glyphs(int width) {
            // Each bitmap glyph advances one extra pixel. Remove that gap at the seam.
            return width == QuickMenu.COMPACT_WIDTH
                    ? left + GlyphText.space(-1) + right
                    : String.valueOf(wide);
        }
    }

    private static final Map<String, Skin> SKINS =
            Map.of(
                    "green", new Skin('\uE300', '\uE340', '\uE342'),
                    "blue", new Skin('\uE301', '\uE343', '\uE345'),
                    "slate", new Skin('\uE302', '\uE346', '\uE348'),
                    "beige", new Skin('\uE303', '\uE349', '\uE34B'));

    /** Icons (16x16, drawn in the picture's icon cell): glyph and advance (ink width + 1). */
    private record Icon(char glyph, int advance) {}

    private static final Map<String, Icon> ICONS =
            Map.ofEntries(
                    Map.entry("creeper", new Icon('\uE310', 13)),
                    Map.entry("squid", new Icon('\uE311', 14)),
                    Map.entry("boat", new Icon('\uE312', 17)),
                    Map.entry("book", new Icon('\uE313', 16)),
                    Map.entry("fish", new Icon('\uE314', 17)),
                    Map.entry("paper", new Icon('\uE315', 16)),
                    Map.entry("quill", new Icon('\uE316', 16)),
                    Map.entry("map", new Icon('\uE317', 16)),
                    Map.entry("rod", new Icon('\uE318', 17)),
                    Map.entry("spyglass", new Icon('\uE319', 16)),
                    Map.entry("chest", new Icon('\uE31A', 16)),
                    Map.entry("nautilus", new Icon('\uE31B', 16)),
                    Map.entry("daily", new Icon('\uE31C', 14)),
                    Map.entry("collection", new Icon('\uE31D', 16)),
                    Map.entry("harvest", new Icon('\uE31E', 17)),
                    Map.entry("cooking", new Icon('\uE31F', 17)),
                    Map.entry("anvil", new Icon('\uE320', 16)),
                    Map.entry("bag", new Icon('\uE321', 15)),
                    Map.entry("market", new Icon('\uE322', 15)),
                    Map.entry("pier", new Icon('\uE323', 15)),
                    Map.entry("calendar", new Icon('\uE324', 16)),
                    Map.entry("social", new Icon('\uE325', 16)),
                    Map.entry("exit", new Icon('\uE326', 13)),
                    Map.entry("scale", new Icon('\uE327', 16)),
                    Map.entry("mail", new Icon('\uE328', 16)),
                    Map.entry("party", new Icon('\uE329', 16)),
                    Map.entry("fleet", new Icon('\uE32A', 16)),
                    Map.entry("commands", new Icon('\uE32B', 16)));

    /** Left edge of the icon cell's inside within the button picture. */
    private static final int ICON_X = 6;

    /** Where a pictured button's label starts within the button: just right of the icon cell. */
    private static final int TEXT_X = 28;

    /**
     * Maximum padded label width. Vanilla centres the label, so a fixed width puts its start at a
     * fixed place whatever the text is, and the text can then be left-aligned.
     */
    private static final int LABEL_WIDTH = 100;

    /**
     * A button label, with its picture and icon when it has them. Vanilla draws the label centered
     * on the button ({@code x + width / 2 - textWidth / 2}) over the button sprite, so the pictures
     * go in front of the text as glyphs that move to the button's left edge, draw, and move on to
     * {@link #TEXT_X}, where the text starts (left-aligned). Space after the text pads the whole
     * label to at most {@link #LABEL_WIDTH}, short enough not to be scrolled. No hover highlight
     * shows through a picture.
     */
    public static Component render(Component text, int width, String skinName, String iconName) {
        Skin skin = SKINS.get(skinName);
        Icon icon = ICONS.get(iconName);
        if (skin == null && icon == null) {
            return text;
        }
        // Pad to a stable width so the left edge stays fixed for both skin sizes.
        int labelWidth = Math.min(LABEL_WIDTH, width - 12);
        int lead = labelWidth / 2 - width / 2;
        StringBuilder glyphs = new StringBuilder(GlyphText.space(lead));
        int pen = 0; // relative to the button's left edge
        // The HUD shader moves pure white near the hotbar. Use the same off-white for
        // the compact caption and artwork so neither can move independently of the button.
        boolean compact = width == QuickMenu.COMPACT_WIDTH;
        var paint = compact ? TextColor.color(0xFFFFFE) : NamedTextColor.WHITE;
        if (skin != null) {
            glyphs.append(skin.glyphs(width));
            pen = width + 1;
            if (compact) {
                text = text.colorIfAbsent(paint).shadowColor(ShadowColor.none());
            }
        }
        if (icon != null) {
            glyphs.append(GlyphText.space(ICON_X - pen)).append(icon.glyph());
            pen = ICON_X + icon.advance();
        }
        glyphs.append(GlyphText.space(TEXT_X - pen));
        // Pen after the text, and where the label has to end, both from the button's left edge
        float textEnd = TEXT_X + GlyphText.width(text);
        int labelEnd = labelWidth - lead;
        return Component.text()
                .append(
                        Component.text(glyphs.toString(), paint)
                                .font(SKIN_FONT)
                                .shadowColor(ShadowColor.none()))
                .append(text)
                .append(Component.text(GlyphText.space(labelEnd - textEnd)).font(SKIN_FONT))
                .build();
    }
}
