package wiki.creeper.harbor.core.api;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.model.Quality;

/**
 * Quality as the pack's star pictures, the same ones the fish tooltip shows (the {@code harbor:ui}
 * font's filled and empty star, drawn in their own colors without a text shadow), or as ★☆ text
 * while the pack is off ({@link ItemModels#enabled}). For a MiniMessage line pass it with {@code
 * Placeholder.component}.
 */
public final class QualityStars {

    /** Font of the pack's UI glyphs and its two stars (assets/harbor/font/ui.json). */
    private static final Key UI_FONT = Key.key("harbor", "ui");

    private static final String STAR_FULL = "";
    private static final String STAR_EMPTY = "";

    private QualityStars() {}

    public static Component of(Quality quality, Balance balance) {
        if (!ItemModels.enabled(balance)) {
            return Component.text(quality.display(), NamedTextColor.YELLOW);
        }
        return Component.text(
                        STAR_FULL.repeat(quality.stars())
                                + STAR_EMPTY.repeat(Quality.MAX - quality.stars()))
                .font(UI_FONT)
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none());
    }
}
