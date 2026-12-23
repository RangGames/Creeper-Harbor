package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.util.BitSet;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class InventoryPanelsTest {
    private static final int[] ROWS = {
        3, 3, 6, 6, 5, 6, 6, 6, 6, 6, 6, 6, 4, 4, 5, 5, 6, 3, 6, 6, 6, 6, 6, 3, 6, 5, 4, 4, 5, 2, 6,
        6, 6, 6, 6, 4, 6, 6, 6, 6, 6, 4, 3, 3, 6, 5, 5, 2, 4, 6, 6, 6, 4, 5, 6, 6, 6, 6, 3, 4, 3, 6,
        3, 3, 2, 4, 6, 6, 6, 4, 3, 6
    };

    private static final class Sample extends PanelCanvas {
        final BitSet slots = new BitSet();

        Sample(InventoryPage page) {
            super(
                    page,
                    null,
                    new ItemStack
                            [9 * ROWS[java.util.List.of(InventoryPage.values()).indexOf(page)]],
                    Component.text("Preview"));
        }

        @Override
        boolean has(int s) {
            return s >= 0 && s < size && slots.get(s);
        }

        @Override
        String name(int s) {
            return has(s) ? "Test" : "";
        }

        @Override
        String lore(int s, int line) {
            return name(s);
        }

        @Override
        Material type(int s) {
            return Material.AIR;
        }

        @Override
        boolean lit(int s) {
            return s % 2 == 0;
        }

        @Override
        String label(String key) {
            return key;
        }

        @Override
        String value(int index, String fallback) {
            return index == 2 ? "64" : fallback;
        }
    }

    @Test
    void allLayoutsHaveEveryRequiredGlyph() {
        assertEquals(78, InventoryPage.values().length + 6);
        for (var page : InventoryPage.values()) {
            for (int n : new int[] {0, 1, 3, 4, 6, 36, 54}) {
                var sample = new Sample(page);
                sample.slots.set(0, n);
                if (page == InventoryPage.REQUESTS || page == InventoryPage.BLOCKED) {
                    sample.slots.clear();
                    for (int i = 0; i < Math.min(4, n); i++)
                        sample.slots.set(MenuGrid.slot(i, n, 0, 5, 9));
                }
                assertDoesNotThrow(() -> InventoryPanels.render(sample), page.name());
            }
        }
    }

    @Test
    void choicesFitTheAvailableRows() {
        for (var page :
                new InventoryPage[] {
                    InventoryPage.DETAIL,
                    InventoryPage.ENCHANT,
                    InventoryPage.PET,
                    InventoryPage.AIRSHIP,
                    InventoryPage.WEEKLY,
                    InventoryPage.DAILY,
                    InventoryPage.COLLECT
                }) {
            for (int n = 1; n <= 14; n++) {
                var c = new Sample(page);
                c.slots.set(13);
                var layout = new ChoicePage(n, 0);
                for (int i = 0; i < layout.count(); i++)
                    c.slots.set(
                            layout.slot(i, page == InventoryPage.ENCHANT ? "ROD" : page.name()));
                if (n > ChoicePage.CAPACITY) {
                    c.slots.set(52);
                    c.slots.set(49);
                }
                assertDoesNotThrow(() -> InventoryPanels.render(c), page.name());
            }
        }
    }
}
