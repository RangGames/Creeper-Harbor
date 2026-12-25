package wiki.creeper.harbor.fishing.session;

import static wiki.creeper.harbor.fishing.session.FishingManager.loc;

import io.papermc.paper.datacomponent.DataComponentTypes;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Bait deduction and return, rod durability, item delivery (dropped at the feet when full). Main
 * thread only.
 */
final class FishingGear {

    private final HarborApi api;
    private final Tasks tasks;
    private final BaitStacks baits;

    FishingGear(HarborApi api, Tasks tasks, BaitStacks baits) {
        this.api = api;
        this.tasks = tasks;
        this.baits = baits;
    }

    // ------------------------------------------------------------------ Bait · rod

    boolean isLegendBait(@Nullable ItemId bait) {
        if (bait == null) {
            return false;
        }
        return api.content()
                .snapshot()
                .get(ItemDef.TYPE, bait.id())
                .map(d -> d.stats().getOrDefault("legend_only", 0.0) > 0)
                .orElse(false);
    }

    /** Returns an undo action for a forced abort, or null when nothing was charged. */
    @Nullable Runnable consumeBait(Player player, @Nullable ItemId bait) {
        if (bait == null) return null;
        BaitStacks.Stack stack = baits.current(player);
        if (stack == null || !stack.def().id().equals(bait)) return null;
        if (BaitStacks.usesPerItem(stack.def()) > 1) {
            return baits.lures.consume(player, stack, this);
        }
        ItemStack item = stack.item();
        ItemStack refund = item.asQuantity(1);
        item.setAmount(item.getAmount() - 1);
        baits.write(player, stack);
        return () -> give(player, refund);
    }

    /** Fishing is not allowed when durability is 1 or less (repair notice). */
    static boolean rodBroken(ItemStack rod) {
        if (rod.isEmpty()) {
            return false;
        }
        Integer max = rod.getData(DataComponentTypes.MAX_DAMAGE);
        Integer damage = rod.getData(DataComponentTypes.DAMAGE);
        return max != null && max > 0 && damage != null && damage >= max - 1;
    }

    /** Durability −1 (stops before reaching 0: it does not break, a repair notice is shown). */
    void damageRod(Player player) {
        ItemStack rod = player.getInventory().getItemInMainHand();
        if (rod.isEmpty() || rod.getType().getMaxDurability() <= 0 || rodBroken(rod)) {
            return;
        }
        Integer max = rod.getData(DataComponentTypes.MAX_DAMAGE);
        Integer damage = rod.getData(DataComponentTypes.DAMAGE);
        if (max != null && damage != null && damage + 1 >= max - 1) {
            rod.setData(DataComponentTypes.DAMAGE, max - 1);
            api.messages().send(player, "fishing.rod_broken");
            return;
        }
        player.damageItemStack(EquipmentSlot.HAND, 1);
    }

    /**
     * If the inventory is full, drops it at the feet and lets only the owner pick it up for 60
     * seconds.
     */
    void give(Player player, ItemStack stack) {
        give(player, stack, false);
    }

    void give(Player player, ItemStack stack, boolean notified) {
        var remainder =
                notified
                        ? player.getInventory().addItem(stack)
                        : ItemReceipt.withDrop(api.messages(), player, stack);
        for (ItemStack left : remainder.values()) {
            if (notified)
                ItemReceipt.show(
                        api.messages(),
                        player,
                        "receipt.ground",
                        left.effectiveName(),
                        left.getAmount());
            Item dropped = player.getWorld().dropItem(loc(player), left);
            dropped.setOwner(player.getUniqueId());
            var _ =
                    tasks.later(
                            60 * 20,
                            () -> {
                                if (dropped.isValid()) {
                                    dropped.setOwner(null);
                                }
                            });
        }
    }
}
