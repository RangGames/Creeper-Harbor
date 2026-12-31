package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import org.junit.jupiter.api.Test;

class SellBarTest {
    private static final class Preview extends PanelCanvas {
        final List<String> tiles = new ArrayList<>();
        final List<String> captions = new ArrayList<>();
        final List<Integer> hidden = new ArrayList<>();
        final List<Integer> cells = new ArrayList<>();

        Preview() {
            super(InventoryPage.SELL, null, new ItemStack[54], Component.empty());
        }

        @Override
        String label(String key) {
            return key;
        }

        @Override
        void hide(int slot) {
            hidden.add(slot);
        }

        @Override
        void cell(int slot) {
            cells.add(slot);
            super.cell(slot);
        }

        @Override
        void tile(String style, int x, int y, int w, int h) {
            tiles.add(style + " " + x + " " + y + " " + w + " " + h);
            super.tile(style, x, y, w, h);
        }

        @Override
        void text(int x, int y, int max, String value, int color) {
            if (y == 121) captions.add(value + " " + x);
            super.text(x, y, max, value, color);
        }
    }

    @Test
    void allActionsArePaintedBeforeFishAreAddedAndLeaveTheDepositGridIntact() {
        var canvas = new Preview();
        InventoryPanels.render(canvas);
        assertEquals(java.util.stream.IntStream.range(0, 45).boxed().toList(), canvas.cells);
        assertEquals(java.util.stream.IntStream.range(45, 54).boxed().toList(), canvas.hidden);
        assertEquals(
                List.of(
                        "b 8 113 16 16",
                        "b 26 113 16 16",
                        "d 44 113 34 16",
                        "a 80 113 34 16",
                        "b 116 113 34 16",
                        "b 152 113 16 16"),
                canvas.tiles);
        assertEquals(
                List.of(
                        "deposit 16",
                        "guide 34",
                        "sell_keep 61",
                        "sell 97",
                        "sell_protected 133",
                        "close 160"),
                canvas.captions);
    }
}
