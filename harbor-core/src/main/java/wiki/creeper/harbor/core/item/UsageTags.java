package wiki.creeper.harbor.core.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import net.kyori.adventure.text.Component;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.GatheringDrops;

final class UsageTags {
    private UsageTags() {}

    static boolean apply(ItemStack stack, ItemId id) {
        var key = id.id();
        if (!key.hasPrefix("item/material/")) return false;
        String hints =
                switch (key.name()) {
                    case "boss_scale" -> "#제련  #장비제작  #조선소";
                    case "deep_crystal", "coral_fragment" -> "#장비제작  #조선소";
                    case "glow_ink_sac" -> "#제작";
                    default -> GatheringDrops.MATERIALS.contains(key.name()) ? "#요리" : "";
                };
        if (hints.isEmpty()) return false;
        return add(stack, hints);
    }

    static boolean add(ItemStack stack, String text) {
        var tag =
                Component.text(text, net.kyori.adventure.text.format.NamedTextColor.AQUA)
                        .decoration(net.kyori.adventure.text.format.TextDecoration.ITALIC, false);
        var old = stack.getData(DataComponentTypes.LORE);
        if (old != null && old.lines().contains(tag)) return false;
        var lines = new java.util.ArrayList<Component>();
        if (old != null) lines.addAll(old.lines());
        lines.add(tag);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return true;
    }
}
