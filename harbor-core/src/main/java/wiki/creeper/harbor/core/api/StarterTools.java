package wiki.creeper.harbor.core.api;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.ItemId;

/** Shared ownership rules for the tutorial routes and beach. */
public final class StarterTools {
    public static final ItemId ROD = ItemId.parse("item/rod/apprentice_bamboo");
    public static final ItemId NET = ItemId.parse("item/tool/bugnet");
    private static final List<ItemId> KIT = List.of(ROD, GatheringDrops.RAKE, NET);

    private StarterTools() {}

    public static boolean isStarter(ItemId id) {
        return KIT.contains(id);
    }

    static List<ItemId> missing(Set<ItemId> owned) {
        return KIT.stream().filter(id -> !owned.contains(id)).toList();
    }

    public static Set<ItemId> owned(HarborApi api, Player player) {
        Set<ItemId> found = new HashSet<>();
        for (var stack : player.getInventory().getContents()) scan(api.items(), stack, found);
        scan(api.items(), player.getItemOnCursor(), found);
        if (found.size() < KIT.size()) {
            for (var stack : player.getEnderChest().getContents()) scan(api.items(), stack, found);
        }
        return found;
    }

    private static void scan(ItemService items, @Nullable ItemStack stack, Set<ItemId> found) {
        if (stack == null || stack.isEmpty() || found.size() == KIT.size()) return;
        if (items.read(stack).orElse(null) instanceof HarborItem.Plain plain
                && KIT.contains(plain.id())) {
            found.add(plain.id());
            return;
        }
        var box = stack.getData(DataComponentTypes.CONTAINER);
        if (box != null) for (var child : box.contents()) scan(items, child, found);
        var bundle = stack.getData(DataComponentTypes.BUNDLE_CONTENTS);
        if (bundle != null) for (var child : bundle.contents()) scan(items, child, found);
    }
}
