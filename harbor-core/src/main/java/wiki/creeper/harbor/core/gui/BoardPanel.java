package wiki.creeper.harbor.core.gui;

import static wiki.creeper.harbor.core.gui.PanelCanvas.*;

import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.ItemModels;

/**
 * The optional Q&A plugin owns all input and permissions. Only its view exposes this row schema.
 */
final class BoardPanel {
    private BoardPanel() {}

    static @Nullable Component render(InventoryHolder holder, Component original) {
        if (!holder.getClass().getName().equals("wiki.creeper.harbor.qna.Board$View")
                || !(holder instanceof Supplier<?> source)
                || !(source.get() instanceof String[] fields)
                || fields.length != 11
                || !available()) return null;
        Inventory inv = holder.getInventory();
        if (inv.getSize() != 54) return null;
        var c = new PanelCanvas(InventoryPage.CATALOG, inv, original);
        for (int r = 0; r < 5; r++) {
            String message = fields[1 + r * 2], tag = fields[2 + r * 2];
            if (message == null) continue;
            int first = r * 9;
            boolean accepted = "채택 완료".equals(tag);
            c.tile(accepted ? "a" : "card", 8, y(first) - 8, 160, 16);
            c.text(78, y(first), 101, clean(message), accepted ? PAPER : INK);
            if (tag != null) c.text(147, y(first), 37, clean(tag), accepted ? PAPER : TEAL);
            c.keep(first);
            for (int s = first + 1; s < first + 9; s++) {
                hide(inv, s);
                c.keep(s);
            }
        }
        if (fields[3] == null) {
            for (int s : new int[] {11, 13, 15})
                if (c.has(s)
                        && !c.has(s - 1)
                        && !c.has(s + 1)
                        && c.count(9, 17) <= 3
                        && c.has(29)
                        && c.type(29) == Material.ARROW) c.box(s, "card", 34);
        }
        if (c.type(29) == Material.ARROW
                && c.count(27, 35) <= 3
                && c.has(33)
                && c.count(45, 53) == 0) {
            for (int s : new int[] {29, 31, 33})
                if (c.has(s)) {
                    c.btn(s, 34, s == 31 ? "a" : "b", c.name(s));
                    hide(inv, s);
                }
        }
        if (c.type(47) == Material.WRITABLE_BOOK && !c.has(46) && !c.has(48)) {
            c.btn(47, 34, "a", c.name(47));
            hide(inv, 47);
        }
        c.arrows();
        return c.finish(clean(fields[0]));
    }

    private static String clean(String s) {
        return s.replaceAll("[\\p{Co}\\p{Cntrl}§]", " ").strip();
    }

    private static void hide(Inventory inv, int slot) {
        var item = inv.getItem(slot);
        if (item == null) return;
        var copy = item.clone();
        if (ItemModels.apply(copy, LABEL)) inv.setItem(slot, copy);
    }
}
