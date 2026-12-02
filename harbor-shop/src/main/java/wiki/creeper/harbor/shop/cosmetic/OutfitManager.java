package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import io.papermc.paper.event.entity.EntityEquipmentChangedEvent;
import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent;
import wiki.creeper.harbor.shop.content.CosmeticDef;

/**
 * Outfits and hats (cosmetic outfit / hat, proposed; one of each can be worn together, like the
 * armor slots of HMCCosmetics). The equipped outfit is only an appearance for other players: each
 * viewer tracking the wearer is sent a fake equipment item for the outfit's slot (an item with the
 * outfit's equipment asset and/or item model), while the wearer's real armor and stats stay
 * unchanged. The server re-sends real equipment when the wearer's equipment changes or a viewer
 * starts tracking them, so the fake item is sent again one tick later. The wearer's own client is
 * never sent the fake item (it would show in their armor slots). Main thread only.
 */
public final class OutfitManager implements Listener {

    private final ShopRuntime rt;

    public OutfitManager(ShopRuntime rt) {
        this.rt = rt;
    }

    /** Categories drawn by this manager (a hat and an outfit can be worn together). */
    private static final List<CosmeticDef.Category> WORN =
            List.of(CosmeticDef.Category.HAT, CosmeticDef.Category.OUTFIT);

    /** The wearer's equipped hat and outfit (those with a body slot). */
    private List<CosmeticDef> worn(Player wearer) {
        List<CosmeticDef> out = new ArrayList<>(2);
        for (CosmeticDef.Category category : WORN) {
            HarborId id = rt.profile(wearer.getUniqueId()).equipped().get(category);
            if (id != null) {
                rt.cosmetic(id).filter(d -> d.wear() != null).ifPresent(out::add);
            }
        }
        return out;
    }

    static EquipmentSlot slot(CosmeticDef.Wear wear) {
        return switch (wear) {
            case HEAD -> EquipmentSlot.HEAD;
            case CHEST -> EquipmentSlot.CHEST;
            case LEGS -> EquipmentSlot.LEGS;
            case FEET -> EquipmentSlot.FEET;
        };
    }

    private ItemStack look(CosmeticDef def, CosmeticDef.Wear wear) {
        ItemStack stack =
                new ItemStack(
                        switch (wear) {
                            case HEAD -> Material.PAPER;
                            case CHEST -> Material.LEATHER_CHESTPLATE;
                            case LEGS -> Material.LEATHER_LEGGINGS;
                            case FEET -> Material.LEATHER_BOOTS;
                        });
        String equipment = def.equipment();
        if (equipment != null) {
            stack.setData(
                    DataComponentTypes.EQUIPPABLE,
                    Equippable.equippable(slot(wear)).assetId(Key.key(equipment)).build());
        }
        String model = def.model();
        if (model != null) {
            ItemModels.apply(stack, model);
        }
        return stack;
    }

    /** Sends the wearer's outfit (or their real item, when they wear none) to one viewer. */
    private void sendTo(Player viewer, Player wearer) {
        if (viewer.equals(wearer) || !viewer.isOnline() || !wearer.isOnline()) {
            return;
        }
        for (CosmeticDef def : worn(wearer)) {
            CosmeticDef.Wear wear = def.wear();
            if (wear != null) {
                viewer.sendEquipmentChange(wearer, slot(wear), look(def, wear));
            }
        }
    }

    /** Re-sends the wearer's look to everyone tracking them. */
    public void refresh(Player wearer) {
        for (Player viewer : wearer.getTrackedBy()) {
            sendTo(viewer, wearer);
        }
    }

    /** Restores the real item of a slot for everyone tracking the wearer. */
    private void restore(Player wearer, EquipmentSlot slot) {
        ItemStack real = wearer.getEquipment().getItem(slot);
        for (Player viewer : wearer.getTrackedBy()) {
            if (!viewer.equals(wearer)) {
                viewer.sendEquipmentChange(wearer, slot, real);
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof Player wearer) || worn(wearer).isEmpty()) {
            return;
        }
        Player viewer = event.getPlayer();
        var _ = rt.tasks().later(1, () -> sendTo(viewer, wearer));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquipmentChanged(EntityEquipmentChangedEvent event) {
        if (!(event.getEntity() instanceof Player wearer)) {
            return;
        }
        for (CosmeticDef def : worn(wearer)) {
            CosmeticDef.Wear wear = def.wear();
            if (wear != null && event.getEquipmentChanges().containsKey(slot(wear))) {
                var _ = rt.tasks().later(1, () -> refresh(wearer));
                return;
            }
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquip(CosmeticEquipEvent event) {
        if (!WORN.contains(event.slot())) {
            return;
        }
        Player wearer = event.getPlayer();
        HarborId previous = event.previous();
        if (previous != null) {
            CosmeticDef old = rt.cosmetic(previous).orElse(null);
            CosmeticDef.Wear wear = old == null ? null : old.wear();
            if (wear != null) {
                restore(wearer, slot(wear));
            }
        }
        refresh(wearer);
    }
}
