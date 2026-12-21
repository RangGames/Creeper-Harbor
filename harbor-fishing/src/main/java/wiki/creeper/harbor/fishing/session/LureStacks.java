package wiki.creeper.harbor.fishing.session;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.HarborApi;

/** Split one counter-bearing lure from its unused spares. All inventory writes are synchronous. */
final class LureStacks {
    private final HarborApi api;
    private final BaitStacks baits;

    LureStacks(HarborApi api, BaitStacks baits) {
        this.api = api;
        this.baits = baits;
    }

    private LurePortion portion(BaitStacks.Stack stack) {
        return LurePortion.of(
                stack.item().getAmount(),
                baits.usesLeft(stack),
                BaitStacks.usesPerItem(stack.def()));
    }

    boolean ready(Player player, BaitStacks.@Nullable Stack stack) {
        if (stack == null
                || BaitStacks.usesPerItem(stack.def()) <= 1
                || !portion(stack).needsSpace()
                || player.getInventory().firstEmpty() >= 0) return true;
        api.messages().send(player, "fishing.lure_space");
        return false;
    }

    private boolean marked(@Nullable ItemStack item) {
        return item != null
                && !item.isEmpty()
                && item.getPersistentDataContainer()
                        .has(baits.usesKey(), PersistentDataType.INTEGER);
    }

    boolean legacyBundle(@Nullable ItemStack item) {
        return item != null && item.getAmount() > 1 && marked(item);
    }

    void refresh(Player player) {
        refresh(player.getInventory());
        refresh(player.getEnderChest());
    }

    private void refresh(Inventory inv) {
        ItemStack[] items = inv.getStorageContents();
        for (int slot = 0; slot < items.length; slot++) {
            refresh(inv, slot, items[slot]);
        }
        if (inv instanceof PlayerInventory bag) {
            refresh(inv, BaitStacks.OFF_HAND, bag.getItemInOffHand());
        }
    }

    private void refresh(Inventory inv, int slot, @Nullable ItemStack item) {
        if (item == null || !marked(item)) return;
        ItemDef def = baits.bait(item).orElse(null);
        if (def == null || BaitStacks.usesPerItem(def) <= 1) return;
        var stack = new BaitStacks.Stack(slot, item, def);
        var state = portion(stack);
        if (state.left() == state.maximum()) {
            set(inv, slot, fresh(stack, item.getAmount()));
            return;
        }
        int target = state.needsSplit() ? inv.firstEmpty() : slot;
        if (state.needsSplit() && target < 0) return;
        ItemStack active = used(stack, state);
        if (state.needsSplit()) set(inv, slot, fresh(stack, state.spares()));
        if (state.needsSplit() || !active.equals(item)) set(inv, target, active);
    }

    /** Recheck capacity at hook time. The receipt reverses only this charge. */
    @Nullable Runnable consume(Player player, BaitStacks.Stack stack, FishingGear gear) {
        PlayerInventory bag = player.getInventory();
        LurePortion before = portion(stack);
        LurePortion after = before.spend();
        int source = stack.slot();
        if (after.left() == 0) {
            ItemStack last = used(stack, before);
            set(bag, source, after.spares() == 0 ? null : fresh(stack, after.spares()));
            return () -> {
                if (get(bag, source) == null) set(bag, source, last);
                else gear.give(player, last);
            };
        }
        int target = after.needsSplit() ? bag.firstEmpty() : source;
        if (after.needsSplit() && target < 0) {
            api.messages().send(player, "fishing.lure_space");
            return null;
        }
        ItemStack original =
                before.left() == before.maximum() ? fresh(stack, 1) : used(stack, before);
        ItemStack active = used(stack, after);
        if (after.needsSplit()) set(bag, source, fresh(stack, after.spares()));
        set(bag, target, active);
        api.ui().actionBar(player, remaining(after));
        return () -> {
            // Never overwrite a replacement item if another plugin moved the lure.
            if (!active.equals(get(bag, target))) return;
            ItemStack spares = get(bag, source);
            if (source != target
                    && spares != null
                    && spares.isSimilar(original)
                    && spares.getAmount() < spares.getMaxStackSize()) {
                set(bag, target, null);
                set(bag, source, spares.asQuantity(spares.getAmount() + 1));
            } else {
                set(bag, target, original);
            }
        };
    }

    private ItemStack fresh(BaitStacks.Stack stack, int count) {
        ItemStack clean = stack.item().asQuantity(count);
        if (!marked(clean)) return clean;
        clean.editPersistentDataContainer(pdc -> pdc.remove(baits.usesKey()));
        clean.resetData(DataComponentTypes.MAX_STACK_SIZE);
        ItemLore lore = api.items().create(stack.def(), 1).getData(DataComponentTypes.LORE);
        if (lore != null) clean.setData(DataComponentTypes.LORE, lore);
        return clean;
    }

    private ItemStack used(BaitStacks.Stack stack, LurePortion state) {
        ItemStack item = stack.item().asQuantity(1);
        item.editPersistentDataContainer(
                pdc -> pdc.set(baits.usesKey(), PersistentDataType.INTEGER, state.left()));
        item.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        ItemLore base = api.items().create(stack.def(), 1).getData(DataComponentTypes.LORE);
        var plain = PlainTextComponentSerializer.plainText();
        String stat =
                plain.serialize(
                        api.messages()
                                .get(
                                        "item.stat.uses",
                                        Placeholder.unparsed(
                                                "value", String.valueOf(state.maximum()))));
        Component line =
                remaining(state)
                        .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
        item.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(withRemaining(base == null ? List.of() : base.lines(), stat, line)));
        return item;
    }

    static List<Component> withRemaining(List<Component> base, String stat, Component line) {
        var lines = new ArrayList<Component>();
        var plain = PlainTextComponentSerializer.plainText();
        boolean replaced = false;
        for (Component part : base) {
            if (!plain.serialize(part).equals(stat)) {
                lines.add(part);
            } else if (!replaced) {
                lines.add(line);
                replaced = true;
            }
        }
        if (!replaced) lines.add(line);
        return lines;
    }

    private Component remaining(LurePortion state) {
        return api.messages()
                .get(
                        "fishing.lure_remaining",
                        Placeholder.unparsed("left", String.valueOf(state.left())),
                        Placeholder.unparsed("max", String.valueOf(state.maximum())));
    }

    private static @Nullable ItemStack get(PlayerInventory inv, int slot) {
        ItemStack item = slot == BaitStacks.OFF_HAND ? inv.getItemInOffHand() : inv.getItem(slot);
        return item == null || item.isEmpty() ? null : item;
    }

    private static void set(Inventory inv, int slot, @Nullable ItemStack item) {
        if (slot == BaitStacks.OFF_HAND) ((PlayerInventory) inv).setItemInOffHand(item);
        else inv.setItem(slot, item);
    }
}
