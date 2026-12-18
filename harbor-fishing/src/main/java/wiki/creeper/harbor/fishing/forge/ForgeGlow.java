package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Color;
import org.bukkit.inventory.ItemStack;

/** Model selector and tint for forged tools. Float zero remains reserved for rod tension. */
public final class ForgeGlow {
    private ForgeGlow() {}

    private static int rgb(int level) {
        return level == 0 ? 0xAAAAAA : level <= 5 ? 0x75FFCA : 0xCCF3FF;
    }

    static int sparkles(int level) {
        return level == 0 ? 0 : 3 * (1 + level / 3);
    }

    static Component label(int level) {
        String name = level == 0 ? "없음" : level <= 5 ? "비취빛" : "은빛";
        return Component.text("+" + level + " · " + name, TextColor.color(rgb(level)));
    }

    static void markNet(ItemStack net, Component baseName, int level) {
        ForgeRod.set(net, level, 0, 0);
        net.setData(
                DataComponentTypes.ITEM_NAME,
                baseName.append(Component.space()).append(label(level)));
        net.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
    }

    /** Upgrade old stacks as they enter the inventory or hand. */
    public static boolean sync(ItemStack tool) {
        int level = ForgeRod.level(tool);
        if (level == 0) return false;
        Color tint = Color.fromRGB(rgb(level));
        String model = "harbor:forge_" + sparkles(level);
        var key = DataComponentTypes.CUSTOM_MODEL_DATA;
        var old = tool.getData(key);
        if (old != null
                && !old.strings().isEmpty()
                && old.strings().getFirst().equals(model)
                && !old.colors().isEmpty()
                && old.colors().getFirst().equals(tint)) return false;
        var data = CustomModelData.customModelData().addString(model).addColor(tint);
        if (old != null) {
            data.addFloats(old.floats()).addFlags(old.flags());
            if (old.strings().size() > 1)
                data.addStrings(old.strings().subList(1, old.strings().size()));
            if (old.colors().size() > 1)
                data.addColors(old.colors().subList(1, old.colors().size()));
        }
        // Replace only the suffix appended by earlier forge versions on existing nets.
        if (tool.getType() == org.bukkit.Material.STICK) {
            var name = tool.getData(DataComponentTypes.ITEM_NAME);
            if (name != null
                    && !name.children().isEmpty()
                    && name.children().getLast()
                            instanceof net.kyori.adventure.text.TextComponent last
                    && last.content().startsWith("+" + level + " · ")) {
                var children = new java.util.ArrayList<>(name.children());
                children.set(children.size() - 1, label(level));
                tool.setData(DataComponentTypes.ITEM_NAME, name.children(children));
            }
        }
        tool.setData(key, data.build());
        return true;
    }
}
