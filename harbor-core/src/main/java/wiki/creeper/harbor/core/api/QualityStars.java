package wiki.creeper.harbor.core.api;

import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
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
    static final Key UI_FONT = Key.key("harbor", "ui");

    private static final String STAR_FULL = "";
    private static final String STAR_EMPTY = "";

    private QualityStars() {}

    public static Component of(Quality quality, Balance balance) {
        if (!ItemModels.enabled(balance)) {
            return Component.text(quality.display(), NamedTextColor.YELLOW);
        }
        return icons(
                STAR_FULL.repeat(quality.stars())
                        + STAR_EMPTY.repeat(Quality.MAX - quality.stars()));
    }

    public static boolean enabled(HarborApi api) {
        return ItemModels.enabled(api.content().snapshot().single(Balance.TYPE));
    }

    public static Component full(boolean pack) {
        return pack ? icons(STAR_FULL) : Component.text("★");
    }

    /** Only process authored quality markers before interpolating names and player text. */
    public static String template(String raw) {
        return raw.indexOf('★') < 0
                ? raw
                : raw.replaceAll("★(?=[1-5]|<stars>|<quality>)", "<quality_star>");
    }

    public static TagResolver placeholder(HarborApi api, String name, String value) {
        return Placeholder.component(name, decorate(Component.text(value), enabled(api)));
    }

    /** For rating fields only. Keep the surrounding text in its original font and color. */
    public static Component decorate(Component text, boolean pack) {
        if (!pack) return text;
        return text.replaceText(
                b ->
                        b.match("[★☆]+")
                                .replacement(
                                        (m, builder) ->
                                                icons(
                                                        m.group()
                                                                .replace('★', STAR_FULL.charAt(0))
                                                                .replace(
                                                                        '☆',
                                                                        STAR_EMPTY.charAt(0)))));
    }

    private static Component icons(String glyphs) {
        return Component.text(glyphs)
                .font(UI_FONT)
                .color(NamedTextColor.WHITE)
                .shadowColor(ShadowColor.none());
    }
}
