package wiki.creeper.harbor.shop.ui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.BitSet;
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
import wiki.creeper.harbor.shop.content.CosmeticDef;

/** Six-row catalogue. The pack supplies the frame and toolbar, not the purchasable items. */
final class PearlShopMenu extends Menu implements BareScreen {
    static final int PAGE_SIZE = 36;

    enum Group {
        ALL(0),
        EMOTE(1),
        CLOTHING(2),
        ACCESSORY(3),
        FISHING(4),
        EFFECT(5),
        CARD(6),
        CHAT(7),
        LIFE(8);
        final int column;

        Group(int column) {
            this.column = column;
        }

        static Group of(CosmeticDef.Category category) {
            return switch (category) {
                case EMOTE -> EMOTE;
                case OUTFIT, HAT -> CLOTHING;
                case BACKPACK, BALLOON, HANDHELD -> ACCESSORY;
                case ROD_SKIN, LINE_FX -> FISHING;
                case CATCH_FX -> EFFECT;
                case CARD_FX -> CARD;
                case TITLE_FRAME, NAME_COLOR, CHAT_ICON -> CHAT;
                case PET, BOAT_SKIN, AQUARIUM_THEME, HOUSING_DECO -> LIFE;
            };
        }

        boolean matches(Object product) {
            return this == ALL
                    || (product instanceof CosmeticDef def
                            ? of(def.category()) == this
                            : product instanceof SlimeBallSale && this == LIFE);
        }
    }

    static int productSlot(int index, int available) {
        int row = index / 9;
        int width = Math.min(9, available - row * 9);
        return 9 + index + (9 - width) / 2;
    }

    static final int RETURNS_SLOT = 50;
    static final int WALLET = 6;
    static final int WARDROBE = 7;
    private static final Key FONT = Key.key("harbor:pearl_shop");

    PearlShopMenu(
            ShopMenus.Tab tab,
            long balance,
            int page,
            int pages,
            Group group,
            BitSet owned,
            boolean empty) {
        super(panel(tab, balance, page, pages, group, owned, empty), 6);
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
        if (slot < 9 || slot >= 45) {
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

    static Component panel(
            ShopMenus.Tab tab,
            long balance,
            int page,
            int pages,
            Group group,
            BitSet owned,
            boolean empty) {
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
        if (tab != ShopMenus.Tab.BUNDLE) {
            for (Group choice : Group.values()) {
                int col = choice.column;
                int glyph = 0xe110 + col + (choice == group ? 9 : 0);
                art.append(stamp(8 + 18 * col, 17, Character.toString(glyph)));
            }
        }
        if (empty) art.append(stamp(40, 97, "\ue122"));
        owned.stream()
                .forEach(
                        slot ->
                                art.append(
                                        stamp(
                                                18 + 18 * (slot % 9),
                                                7,
                                                Character.toString(0xe123 + slot / 9 - 1))));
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
