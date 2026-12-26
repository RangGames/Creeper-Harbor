package wiki.creeper.harbor.core.gui;

import static wiki.creeper.harbor.core.gui.PanelCanvas.*;

/** The resident notebook uses the same six-row frame and full-width cards as the quest book. */
final class ResidentPanels {
    private static final int PINK = 0xc93a59, COPPER = 0x975633, RED = 0xa33140;

    private ResidentPanels() {}

    static String draw(PanelCanvas c) {
        if (c.page == InventoryPage.RESIDENTS) residents(c);
        else profile(c);
        return c.title;
    }

    private static void residents(PanelCanvas c) {
        boolean empty = true;
        for (int first = 0; first < 45; first += 9) {
            if (!c.has(first)) continue;
            empty = false;
            int center = y(first);
            c.tile("card", 8, center - 8, 160, 16);
            c.text(45, center, 38, c.value(first, ""), INK);
            c.text(89, center, 46, c.value(first + 1, ""), TEAL);
            c.text(140, center, 48, c.value(first + 2, ""), c.selected(first) ? PINK : COPPER);
            // Keep the original portrait visible. Its handler and tooltip span all nine columns.
            for (int s = first; s < first + 9; s++) c.keep(s);
            var owner = c.menu;
            if (owner != null) owner.extendRow(first);
        }
        if (empty) {
            c.tile("card", 8, 59, 160, 16);
            c.text(88, y(22), 152, c.value(22, ""), INK);
            c.cover(22, 8, 59, 160, 16);
        }
        c.btn(45, 16, "b", c.value(45, ""));
        for (int s = 47; s <= 51; s += 2) {
            c.btn(s, 34, c.selected(s) ? "a" : "b", c.value(s, ""));
        }
        c.btn(53, 16, "b", c.value(53, ""));
    }

    private static void profile(PanelCanvas c) {
        c.tile("card", 8, 23, 160, 16);
        c.keep(0);
        c.text(65, 31, 78, c.value(0, ""), PINK);
        c.text(140, 31, 48, c.value(1, ""), TEAL);
        c.band(1, c.value(13, ""));
        c.cover(13, 8, 41, 160, 16);
        preference(c, 22, PINK);
        preference(c, 31, TEAL);
        preference(c, 40, RED);
        c.btn(46, 50, "b", c.value(46, ""));
        c.btn(49, 50, "a", c.value(49, ""));
        c.btn(52, 50, "d", c.value(52, ""));
    }

    private static void preference(PanelCanvas c, int slot, int color) {
        int center = y(slot);
        c.tile("card", 8, center - 8, 160, 16);
        c.text(32, center, 40, c.value(slot, ""), color);
        c.text(108, center, 108, c.value(slot + 1, ""), c.selected(slot) ? INK : COPPER);
        c.cover(slot, 8, center - 8, 160, 16);
    }
}
