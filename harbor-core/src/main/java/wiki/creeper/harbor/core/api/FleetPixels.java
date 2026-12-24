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

    private FleetPixels() {}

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
                // A vanilla space advances four pixels. Rewind three for one transparent column.
                out.append(Component.space().font(Key.key("minecraft:default")))
                        .append(Component.text("" + ChatHeadPack.BACK_IN + ChatHeadPack.BACK_END));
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
        return Component.empty().append(out.build()).append(Component.space());
    }
}
