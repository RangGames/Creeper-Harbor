package wiki.creeper.harbor.shop.ui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.Locale;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.gui.Menu;

/** Six-row catalogue. The pack supplies the frame and toolbar, not the purchasable items. */
final class PearlShopMenu extends Menu implements BareScreen {
    static final int RETURNS_SLOT = 50;
    static final int WALLET = 6;
    static final int WARDROBE = 7;
    private static final Key FONT = Key.key("harbor:pearl_shop");

    PearlShopMenu(ShopMenus.Tab tab, long balance, int page, int pages) {
        super(panel(tab, balance, page, pages), 6);
        guide(GuideTopic.SHOP);
    }

    static int tabColumn(ShopMenus.Tab tab) {
        return switch (tab) {
            case ROTATION -> 1;
            case PERMANENT -> 2;
            case SEASON -> 3;
            case BUNDLE -> 4;
        };
    }

    @Override
    public Menu button(int slot, ItemStack item, @Nullable ClickHandler handler) {
        if (slot >= 45) {
            item = item.clone();
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("harbor:ui/blank"));
            item.setAmount(1);
        }
        return super.button(slot, item, handler);
    }

    private static Component move(int x) {
        return Component.text(GlyphText.space(x)).font(GlyphText.SPACE_FONT);
    }

    private static Component stamp(int x, int advance, String glyphs) {
        return Component.empty()
                .append(move(x - 8))
                .append(Component.text(glyphs).font(FONT))
                .append(move(8 - x - advance));
    }

    private static Component digits(String text, int center, int first) {
        StringBuilder glyphs = new StringBuilder();
        for (char c : text.toCharArray()) glyphs.append((char) (first + "0123456789,/".indexOf(c)));
        int width = text.length() * 4;
        return stamp(center - width / 2, width, glyphs.toString());
    }

    static Component panel(ShopMenus.Tab tab, long balance, int page, int pages) {
        // Source tiles at twice GUI resolution. Advances include the bitmap provider's 1px gap.
        var art =
                Component.text()
                        .color(NamedTextColor.WHITE)
                        .shadowColor(ShadowColor.none())
                        .append(stamp(-6, 95, "\ue100"))
                        .append(stamp(88, 91, "\ue101"))
                        .append(stamp(-6, 95, "\ue102"))
                        .append(stamp(88, 94, "\ue103"))
                        .append(stamp(7 + 18 * tabColumn(tab), 19, "\ue104"));
        String amount =
                balance < 100000
                        ? String.format(Locale.ROOT, "%,d", balance)
                        : Long.toString(balance);
        if (amount.length() > 6) {
            if (amount.length() <= 10) {
                art.append(stamp(102, 53, "\ue105"));
                art.append(digits(amount, 133, 0xe200));
            } else {
                art.append(stamp(64, 91, "\ue106"));
                art.append(digits(amount, 114, 0xe200));
            }
        } else art.append(digits(amount, 142, 0xe200));
        if (pages > 1) {
            art.append(stamp(28, 37, "\ue107"));
            art.append(digits((page + 1) + "/" + pages, 46, 0xe210));
        }
        return art.build();
    }
}
