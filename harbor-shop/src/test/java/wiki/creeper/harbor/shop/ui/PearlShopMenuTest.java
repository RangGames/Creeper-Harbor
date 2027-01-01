package wiki.creeper.harbor.shop.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.HashSet;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.gui.MenuGrid;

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
            for (int i = 0; i < Math.min(total, 45); i++) {
                int slot = MenuGrid.slot(i, total, 0, 5, 9);
                assertTrue(slot >= 0 && slot < 45 && used.add(slot));
            }
        }
    }

    @Test
    void titleUsesLiveWalletAndPage() {
        var plain = PlainTextComponentSerializer.plainText();
        for (var tab : ShopMenus.Tab.values()) {
            var first = plain.serialize(PearlShopMenu.panel(tab, 2350, 0, 1));
            assertTrue(first.contains("\ue202\ue20a\ue203\ue205\ue200"));
            assertTrue(first.contains("\ue104"));
            var second = plain.serialize(PearlShopMenu.panel(tab, Long.MAX_VALUE, 1, 4));
            assertTrue(second.contains("\ue106"));
            assertTrue(second.contains("\ue212\ue21b\ue214"));
        }
    }
}
