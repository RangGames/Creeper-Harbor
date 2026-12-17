package wiki.creeper.harbor.core.api;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;

/** Shared ownership rules for the two tutorial routes, beach and replacement commands. */
public final class StarterTools {
    public static final ItemId ROD = ItemId.parse("item/rod/apprentice_bamboo");
    public static final ItemId NET = ItemId.parse("item/tool/bugnet");
    private static final List<ItemId> KIT = List.of(ROD, GatheringDrops.RAKE, NET);

    private StarterTools() {}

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

    /**
     * Main thread only. Never queue or drop replacements that would evade the next inventory check.
     */
    public static void giveMissing(HarborApi api, Player player) {
        var uuid = player.getUniqueId();
        var messages = api.messages();
        if (api.players().frozen(uuid) || api.players().get(uuid).isEmpty()) {
            messages.send(player, "starter_tools.busy");
            return;
        }
        var needed = missing(owned(api, player));
        if (needed.isEmpty()) {
            messages.send(player, "starter_tools.complete");
            return;
        }
        var snapshot = api.content().snapshot();
        List<String> given = new ArrayList<>();
        List<String> remaining = new ArrayList<>();
        for (var id : needed) {
            var def = snapshot.get(ItemDef.TYPE, id.id()).orElse(null);
            if (def == null) {
                messages.send(
                        player,
                        "starter_tools.unavailable",
                        Placeholder.unparsed("id", id.toString()));
                continue;
            }
            var stack = api.items().create(def, 1);
            if (player.getInventory().addItem(stack).isEmpty()) given.add(def.name());
            else remaining.add(def.name());
        }
        if (!given.isEmpty()) {
            api.players().saveSoon(uuid);
            messages.send(
                    player,
                    "starter_tools.given",
                    Placeholder.unparsed("tools", String.join(", ", given)));
        }
        if (!remaining.isEmpty())
            messages.send(
                    player,
                    "starter_tools.full",
                    Placeholder.unparsed("tools", String.join(", ", remaining)));
    }
}
