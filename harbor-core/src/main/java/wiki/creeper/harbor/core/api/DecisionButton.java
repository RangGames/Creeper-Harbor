package wiki.creeper.harbor.core.api;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;

/** Full-size button faces for explicit decisions, leaving the native click targets intact. */
public final class DecisionButton {
    private static final Key FONT = Key.key("harbor:decision");

    // text.vsh discards non-black glyphs with every channel below 64 as shadows.
    private static final TextColor YES = TextColor.color(0x194510);
    private static final TextColor NO = TextColor.color(0x421515);

    private DecisionButton() {}

    public static Component choice(Component label, int width) {
        String text = PlainTextComponentSerializer.plainText().serialize(label).strip();
        return switch (text) {
            case "예", "네", "수락", "수락하기", "승인", "동의", "찬성", "허용", "사용하기", "켜기", "참여하기", "동의하기" ->
                    face(label, width, true);
            case "아니오", "아니요", "거절", "거절하기", "거부", "비동의", "반대", "거부하기", "끄기", "사용 안 함", "동의하지 않음" ->
                    face(label, width, false);
            default -> label;
        };
    }

    public static Component face(Component label, int width, boolean positive) {
        float text = GlyphText.width(label);
        if (width < 16 || width > 1024 || text > width - 12 || text == 0) return label;
        // A constant, even advance keeps both edges aligned despite half-pixel letters.
        int advance = Math.min(80, width - 12) & ~1;
        int lead = advance / 2 - width / 2;
        int start = (int) Math.floor((width - text) / 2);
        int code = positive ? 0xE401 : 0xE411;
        StringBuilder skin = new StringBuilder(GlyphText.space(lead));
        skin.append((char) code);
        int middle = width - 8;
        for (int part : new int[] {32, 8, 1}) {
            code++;
            skin.append((GlyphText.space(-1) + (char) code).repeat(middle / part));
            middle %= part;
        }
        skin.append(GlyphText.space(-1))
                .append((char) (code + 1))
                .append(GlyphText.space(start - width - 1));
        return Component.text()
                .shadowColor(ShadowColor.none())
                .append(Component.text(skin.toString(), TextColor.color(0xFFFFFE)).font(FONT))
                .append(ink(label, positive ? YES : NO))
                .append(Component.text(GlyphText.space(advance - lead - start - text)).font(FONT))
                .build();
    }

    private static Component ink(Component label, TextColor color) {
        if (label.font() != null) return label;
        return label.color(color)
                .children(label.children().stream().map(c -> ink(c, color)).toList());
    }
}
