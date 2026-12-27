package wiki.creeper.harbor.fishing.rod;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.Objects;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.forge.ForgeGlow;

/**
 * Brings the tooltips of rods and rod parts made before a wording or stat change up to date: the
 * whole inventory a tick after joining (after the inventory sync has applied), and the item picked
 * on a hotbar change (covers items taken out of chests later). Only rewrites a stack whose lore
 * actually differs. Main thread only.
 */
public final class RodLoreRefresher implements Listener {

    private final HarborApi api;
    private final RodParts rods;
    private final Tasks tasks;

    public RodLoreRefresher(HarborApi api, RodParts rods, Tasks tasks) {
        this.api = api;
        this.rods = rods;
        this.tasks = tasks;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        var _ =
                tasks.later(
                        1,
                        () -> {
                            if (!player.isOnline()) {
                                return;
                            }
                            Inventory inv = player.getInventory();
                            for (int slot = 0; slot < inv.getSize(); slot++) {
                                refresh(inv, slot);
                            }
                        });
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHeld(PlayerItemHeldEvent event) {
        refresh(event.getPlayer().getInventory(), event.getNewSlot());
    }

    private void refresh(Inventory inv, int slot) {
        ItemStack stack = inv.getItem(slot);
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if ((RodParts.isRod(stack) || stack.getType() == Material.STICK) && ForgeGlow.sync(stack)) {
            inv.setItem(slot, stack);
        }
        if (stack.getType() == Material.STICK && api.items().refreshWeapon(stack))
            inv.setItem(slot, stack);
        ItemLore before = stack.getData(DataComponentTypes.LORE);
        if (RodParts.isRod(stack)) {
            if (rods.clearLegacyCharge(stack)) inv.setItem(slot, stack);
            // Preserve custom lore on third-party rods.
            if (before != null
                    && !before.lines().isEmpty()
                    && rods.rodDef(stack).isEmpty()
                    && rods.parts(stack).isEmpty()
                    && rods.enchants(stack).isEmpty()) {
                return;
            }
            ItemStack copy = stack.clone();
            rods.refreshLore(copy);
            if (!sameLore(before, copy.getData(DataComponentTypes.LORE))
                    || !Objects.equals(
                            stack.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE),
                            copy.getData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE))) {
                inv.setItem(slot, copy);
            }
            return;
        }
        ItemDef part = partDef(stack);
        if (part == null) {
            return;
        }
        ItemLore fresh = api.items().create(part, 1).getData(DataComponentTypes.LORE);
        if (fresh != null && !sameLore(before, fresh)) {
            ItemStack copy = stack.clone();
            copy.setData(DataComponentTypes.LORE, fresh);
            inv.setItem(slot, copy);
        }
    }

    private @Nullable ItemDef partDef(ItemStack stack) {
        return api.items()
                .read(stack)
                .filter(i -> i instanceof HarborItem.Plain)
                .map(i -> (HarborItem.Plain) i)
                .flatMap(p -> api.content().snapshot().get(ItemDef.TYPE, p.id().id()))
                .filter(d -> RodParts.SLOTS.contains(d.type()))
                .orElse(null);
    }

    private static boolean sameLore(@Nullable ItemLore a, @Nullable ItemLore b) {
        return Objects.equals(a == null ? null : a.lines(), b == null ? null : b.lines());
    }
}
