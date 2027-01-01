package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.BitSet;
import java.util.HashSet;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.ui.PearlShopMenu.Group;

class PearlShopMenuTest {
    @Test
    void toolbarAndProductsNeverOverlap() {
        var toolbar = new HashSet<Integer>();
        for (var tab : ShopMenus.Tab.values())
            assertTrue(toolbar.add(45 + PearlShopMenu.tabColumn(tab)));
        for (int slot :
                new int[] {
                    45,
                    PearlShopMenu.RETURNS_SLOT,
                    45 + PearlShopMenu.WALLET,
                    45 + PearlShopMenu.WARDROBE,
                    53
                }) assertTrue(toolbar.add(slot));
        for (int i = 45; i < 54; i++) assertTrue(toolbar.contains(i));
        for (int total = 1; total <= 90; total++) {
            var used = new HashSet<Integer>();
            for (int i = 0; i < Math.min(total, PearlShopMenu.PAGE_SIZE); i++) {
                int slot = PearlShopMenu.productSlot(i, total);
                assertTrue(slot >= 9 && slot < 45 && used.add(slot));
            }
        }
    }

    @Test
    void titleUsesLiveWalletAndPage() {
        var plain = PlainTextComponentSerializer.plainText();
        for (var tab : ShopMenus.Tab.values()) {
            var first =
                    plain.serialize(
                            PearlShopMenu.panel(tab, 2350, 0, 1, Group.ALL, new BitSet(), false));
            assertTrue(first.contains("\ue202\ue20a\ue203\ue205\ue200"));
            assertTrue(first.contains("\ue104"));
            var second =
                    plain.serialize(
                            PearlShopMenu.panel(
                                    tab, Long.MAX_VALUE, 1, 4, Group.ALL, new BitSet(), false));
            assertTrue(second.contains("\ue106"));
            assertTrue(second.contains("\ue212\ue21b\ue214"));
        }
    }

    @Test
    void filtersAndBadgesMatchFontRows() {
        assertEquals(9, Group.values().length);
        for (var type : CosmeticDef.Category.values()) assertNotEquals(Group.ALL, Group.of(type));
        assertEquals(Group.EMOTE, Group.of(CosmeticDef.Category.EMOTE));
        var owned = new BitSet();
        for (int i : new int[] {9, 18, 27, 44}) owned.set(i);
        var plain = PlainTextComponentSerializer.plainText();
        var panel =
                plain.serialize(
                        PearlShopMenu.panel(
                                ShopMenus.Tab.PERMANENT, 0, 0, 1, Group.EMOTE, owned, false));
        assertTrue(panel.contains("\ue11a"));
        assertFalse(panel.contains("\ue111"));
        for (int i = 0xe123; i <= 0xe126; i++) assertTrue(panel.contains(Character.toString(i)));
        var empty =
                plain.serialize(
                        PearlShopMenu.panel(
                                ShopMenus.Tab.BUNDLE, 0, 0, 1, Group.ALL, new BitSet(), true));
        assertTrue(empty.contains("\ue122"));
        assertFalse(empty.contains("\ue119"));
    }
}
