package wiki.creeper.harbor.shop.ui;

import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.data.ShopProfile;

/** Pixel layers of harbor:wardrobe, relative to the vanilla title origin. */
final class WardrobeArt {
    private WardrobeArt() {}

    static Component hub(int rows) {
        return layer("\ue000" + (char) (0xe010 + rows) + "\ue001" + header(0));
    }

    // A 352px header cannot fit in a 256px glyph atlas. Cancel the left half's spacing.
    private static String header(int index) {
        return (char) (0xe100 + index) + "\ue006" + (char) (0xe120 + index);
    }

    static Component list(
            CosmeticDef.@Nullable Category category,
            List<CosmeticDef> visible,
            ShopProfile profile,
            int page,
            int pages) {
        StringBuilder art = new StringBuilder("\ue000\ue017\ue001");
        for (int i = 0; i < visible.size(); i++) {
            var def = visible.get(i);
            if (def.id().equals(profile.equipped().get(def.category()))) {
                art.append((char) (0xe030 + i % 9))
                        .append((char) (0xe050 + i / 9))
                        .append((char) (0xe040 + i % 9));
            }
        }
        int label =
                category == null
                        ? 1
                        : switch (category) {
                            case ROD_SKIN -> 2;
                            case LINE_FX -> 3;
                            case CATCH_FX -> 4;
                            case CARD_FX -> 5;
                            case BOAT_SKIN -> 6;
                            case PET -> 7;
                            case TITLE_FRAME -> 8;
                            case NAME_COLOR -> 9;
                            case CHAT_ICON -> 10;
                            case EMOTE -> 11;
                            case OUTFIT -> 12;
                            case AQUARIUM_THEME -> 13;
                            case HOUSING_DECO -> 14;
                            case HAT -> 15;
                            case BACKPACK -> 16;
                            case BALLOON -> 17;
                            case HANDHELD -> 18;
                        };
        return layer(
                art.append(header(label))
                        .append("\ue001\ue004\ue003\ue005\ue002")
                        .append(page + 1)
                        .append('/')
                        .append(pages)
                        .toString());
    }

    private static Component layer(String text) {
        return Component.text(text, NamedTextColor.WHITE)
                .font(Key.key("harbor", "wardrobe"))
                .shadowColor(ShadowColor.none());
    }

    static void frame(ItemStack icon, CosmeticDef def, boolean equipped) {
        String key =
                switch (def.id().path()) {
                    case "cosmetic/codex_25_frame" -> "compass";
                    case "cosmetic/pass_s1_frame_tide" -> "tide";
                    case "cosmetic/frame_laurel" -> "laurel";
                    case "cosmetic/frame_deep" -> "deep";
                    default -> null;
                };
        if (key != null)
            ItemModels.apply(icon, "harbor:ui/wardrobe_" + key + (equipped ? "_on" : ""));
    }
}
