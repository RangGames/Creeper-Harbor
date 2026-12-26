package wiki.creeper.harbor.core.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.TextComponent;
import org.bukkit.inventory.ItemStack;

/**
 * Migrate only the exact previously generated cold effect line. Keep the chef and item metadata.
 */
final class MealLore {
    private MealLore() {}

    static boolean refresh(ItemStack stack, String name) {
        if (!name.equals("fjord_soup") && !name.equals("salmon_pot")) return false;
        var lore = stack.getData(DataComponentTypes.LORE);
        if (lore == null) return false;
        var lines = new ArrayList<>(lore.lines());
        if (!update(lines, name)) return false;
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return true;
    }

    static boolean update(java.util.List<Component> lines, String name) {
        String old =
                switch (name) {
                    case "fjord_soup" -> "혹한 지속 -50% · 10분";
                    case "salmon_pot" -> "혹한 지속 -45% · 18분";
                    default -> "";
                };
        if (old.isEmpty()) return false;
        for (int i = 0; i < lines.size(); i++) {
            if (lines.get(i) instanceof TextComponent text && text.content().equals(old)) {
                lines.set(i, text.content(old.replace("혹한 지속", "혹한 누적 속도")));
                return true;
            }
        }
        return false;
    }
}
