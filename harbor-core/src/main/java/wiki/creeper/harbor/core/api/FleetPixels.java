package wiki.creeper.harbor.core.api;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.format.TextDecoration;
import wiki.creeper.harbor.common.pack.ChatHeadPack;

public final class FleetPixels {
    public record FleetBadgeChanged() {}

    public static final wiki.creeper.harbor.common.redis.Channel<FleetBadgeChanged> CHANGES =
            new wiki.creeper.harbor.common.redis.Channel<>(
                    "harbor:social", FleetBadgeChanged.class);

    // Explicit positive advances survive chat compaction and alternate space widths.
    private static final Key SPACING = Key.key("harbor:status");
    private static final Component ADVANCE = Component.text("\uE301").font(SPACING);
    private static final Component GAP = Component.text("\uE302\uE301").font(SPACING);

    private FleetPixels() {}

    /** Match the solid 8px sample to the same brightness bands as the chat badge. */
    public static Component swatch(int rgb) {
        char glyph = (char) (0xE711 + ChatHeadPack.band(rgb));
        return Component.text(String.valueOf(glyph), TextColor.color(ChatHeadPack.tint(rgb)))
                .font(Key.key("harbor:fleet"))
                .shadowColor(ShadowColor.none());
    }

    public static Component render(String grid) {
        if (grid.length() != 384
                || !grid.matches("(?:[0-9A-F]{6}|------){64}")
                || grid.equals("------".repeat(64))) return Component.empty();
        var out =
                Component.text()
                        .font(Key.key(ChatHeadPack.font(8)))
                        .shadowColor(ShadowColor.none())
                        .decoration(TextDecoration.BOLD, false)
                        .decoration(TextDecoration.ITALIC, false);
        for (int x = 0; x < 8; x++) {
            int last = 7;
            while (last >= 0 && grid.charAt((last * 8 + x) * 6) == '-') last--;
            if (last < 0) {
                out.append(ADVANCE);
                continue;
            }
            for (int y = 0; y <= last; y++) {
                int i = (y * 8 + x) * 6;
                if (grid.charAt(i) == '-') continue;
                int rgb = Integer.parseInt(grid, i, i + 6, 16);
                out.append(
                        Component.text(
                                ""
                                        + ChatHeadPack.row(y, ChatHeadPack.band(rgb))
                                        + (y == last
                                                ? ChatHeadPack.BACK_END
                                                : ChatHeadPack.BACK_IN),
                                TextColor.color(ChatHeadPack.tint(rgb))));
            }
        }
        return Component.empty().append(out.build()).append(GAP);
    }
}
