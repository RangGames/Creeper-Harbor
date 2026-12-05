package wiki.creeper.harbor.core.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;

/**
 * Icons for chest menus (proposed): name and lore without the default italics, lore lines split at
 * line breaks (a message with {@code <newline>} becomes several lore lines), filler slots and
 * on/off toggle icons. {@link Menu#button} gives them the pack's hand-drawn look ({@link UiIcons}).
 */
public final class MenuIcons {

    private MenuIcons() {}

    public static ItemStack of(Material material, Component name, List<Component> lore) {
        return of(ItemStack.of(material), name, lore);
    }

    public static ItemStack of(ItemStack base, Component name, List<Component> lore) {
        ItemStack stack = base.clone();
        stack.setAmount(Math.max(1, Math.min(stack.getAmount(), stack.getMaxStackSize())));
        stack.setData(DataComponentTypes.ITEM_NAME, plain(name));
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines(lore)));
        return stack;
    }

    /** Lore lines with each message split at its line breaks, italics off. */
    public static List<Component> lines(List<Component> lore) {
        List<Component> out = new ArrayList<>();
        MiniMessage mm = MiniMessage.miniMessage();
        for (Component c : lore) {
            String raw = mm.serialize(c);
            if (!raw.contains("\n") && !raw.contains("<newline>") && !raw.contains("<br>")) {
                out.add(plain(c));
                continue;
            }
            for (String part :
                    raw.replace("<newline>", "\n").replace("<br>", "\n").split("\n", -1)) {
                out.add(plain(mm.deserialize(part)));
            }
        }
        return out;
    }

    public static Component plain(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    /** Lime dye when on, gray dye when off. */
    public static ItemStack toggle(boolean on, Component name, List<Component> lore) {
        return of(on ? Material.LIME_DYE : Material.GRAY_DYE, name, lore);
    }

    /** Invisible filler slot; the pane shows only without the resource pack. */
    public static ItemStack filler(Material pane) {
        return UiIcons.blank(pane);
    }

    /** Fills every empty slot of the top and bottom rows. */
    public static void frame(Menu menu, Material pane) {
        ItemStack f = filler(pane);
        int size = menu.size();
        for (int i = 0; i < 9; i++) {
            if (menu.getInventory().getItem(i) == null) {
                menu.button(i, f, null);
            }
            if (menu.getInventory().getItem(size - 9 + i) == null) {
                menu.button(size - 9 + i, f, null);
            }
        }
    }
}
