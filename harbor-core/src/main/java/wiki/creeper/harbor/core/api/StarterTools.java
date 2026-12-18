package wiki.creeper.harbor.core.api;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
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

    private static final int MAX_USES = 64;

    // Existing stacks are upgraded when separated. Never discard spare tools.
    public static boolean prepare(ItemStack stack, ItemId id) {
        if ((!RpgWeapon.isNet(id) && !GatheringDrops.RAKE.equals(id))
                || stack.getAmount() != 1
                || stack.hasData(DataComponentTypes.MAX_DAMAGE)) return false;
        stack.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        stack.setData(DataComponentTypes.MAX_DAMAGE, MAX_USES);
        stack.setData(DataComponentTypes.DAMAGE, 0);
        return true;
    }

    static int allowedDamage(int max, int used, int requested) {
        return Math.clamp(requested, 0, Math.max(0, max - used - 1));
    }

    public static int limit(ItemStack stack, int requested) {
        int max = stack.getDataOrDefault(DataComponentTypes.MAX_DAMAGE, MAX_USES);
        int used = stack.getDataOrDefault(DataComponentTypes.DAMAGE, 0);
        return allowedDamage(max, used, requested);
    }

    public static void warn(HarborApi api, Player player, ItemId id) {
        api.content()
                .snapshot()
                .get(wiki.creeper.harbor.common.content.type.ItemDef.TYPE, id.id())
                .ifPresent(
                        def ->
                                api.messages()
                                        .send(
                                                player,
                                                "starter_tools.worn",
                                                net.kyori.adventure.text.minimessage.tag.resolver
                                                        .Placeholder.unparsed("tool", def.name())));
    }

    // Call after validating the main hand and before starting the activity.
    public static boolean ready(HarborApi api, Player player, ItemId id) {
        var stack = player.getInventory().getItemInMainHand();
        if (stack.getAmount() != 1) {
            api.messages().send(player, "starter_tools.split");
            return false;
        }
        prepare(stack, id);
        if (limit(stack, 1) > 0) return true;
        warn(api, player, id);
        return false;
    }

    public static void wear(HarborApi api, Player player, ItemId id) {
        var stack = player.getInventory().getItemInMainHand();
        if (!(api.items().read(stack).orElse(null) instanceof HarborItem.Plain item)
                || !item.id().equals(id)) return;
        int used = stack.getDataOrDefault(DataComponentTypes.DAMAGE, 0);
        stack.setData(DataComponentTypes.DAMAGE, used + limit(stack, 1));
        if (limit(stack, 1) == 0) warn(api, player, id);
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
