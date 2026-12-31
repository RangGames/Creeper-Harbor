package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.ledger.Gold;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.SellBar;
import wiki.creeper.harbor.core.gui.MenuLore;
import wiki.creeper.harbor.core.gui.UiIcons;

/** The title paints the fixed bar once. Update both halves of each tooltip without reopening it. */
final class SellButtons {
    private final MessageService messages;

    SellButtons(MessageService messages) {
        this.messages = messages;
    }

    void draw(
            Inventory inv,
            int fish,
            long total,
            int guarded,
            boolean hasProtected,
            int needed,
            boolean armed) {
        put(
                inv,
                SellBar.FILL,
                icon(
                        Material.HOPPER,
                        "economy.sell_menu.fill",
                        List.of("economy.sell_menu.safe_fill_hint")));
        put(
                inv,
                SellBar.INFO,
                icon(
                        Material.BOOK,
                        "economy.sell_menu.info",
                        List.of(
                                "economy.sell_menu.info_lock",
                                "economy.sell_menu.info_protect",
                                "economy.sell_menu.info_close")));
        var count = Placeholder.unparsed("n", Integer.toString(needed));
        var hint =
                messages.get(
                        needed > 0
                                ? "economy.sell_menu.delivery_count"
                                : "economy.sell_menu.delivery_empty",
                        count);
        put(
                inv,
                SellBar.KEEP,
                icon(
                        needed > 0 ? Material.WRITABLE_BOOK : Material.GRAY_DYE,
                        messages.get("economy.sell_menu.delivery_title"),
                        needed > 0
                                ? List.of(
                                        hint,
                                        messages.get("economy.sell_menu.delivery_return", count))
                                : List.of(hint)));
        var price = Placeholder.unparsed("total", Gold.price(total));
        List<Component> sellLore = new ArrayList<>();
        sellLore.add(
                messages.get(
                        "economy.sell_menu.sell_lore",
                        Placeholder.unparsed("count", Integer.toString(fish)),
                        price));
        if (needed > 0) {
            sellLore.add(hint);
            sellLore.add(
                    messages.get(
                            armed
                                    ? "harbor_trade.override"
                                    : "economy.sell_menu.delivery_warning"));
        }
        if (guarded > 0) {
            sellLore.add(
                    messages.get(
                            armed
                                    ? "economy.sell_menu.protected_armed"
                                    : "economy.sell_menu.protected_warn",
                            Placeholder.unparsed("count", String.valueOf(guarded))));
        }
        put(
                inv,
                SellBar.SELL,
                icon(
                        total > 0
                                ? (armed ? Material.GOLD_BLOCK : Material.EMERALD)
                                : Material.GRAY_DYE,
                        messages.get("economy.sell_menu.sell", price),
                        sellLore));
        put(
                inv,
                SellBar.RETURN_PROTECTED,
                icon(
                        hasProtected ? Material.SHIELD : Material.GRAY_DYE,
                        "economy.sell_menu.return_protected",
                        List.of(
                                hasProtected
                                        ? "economy.sell_menu.protected_return"
                                        : "economy.sell_menu.protected_empty")));
        put(inv, SellBar.CLOSE, icon(Material.BARRIER, "economy.sell_menu.close", List.of()));
    }

    private static void put(Inventory inv, SellBar bar, ItemStack item) {
        boolean painted = ItemModels.apply(item, "harbor:ui/inventory_label");
        inv.setItem(bar.first(), item);
        for (int slot = bar.first() + 1; slot <= bar.last(); slot++) {
            inv.setItem(slot, painted ? item.clone() : filler());
        }
    }

    private ItemStack icon(Material material, String nameKey, List<String> loreKeys) {
        return icon(
                material,
                messages.get(nameKey),
                loreKeys.stream().map(k -> messages.get(k)).toList());
    }

    private static ItemStack icon(Material material, Component name, List<Component> lore) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        if (!lore.isEmpty()) {
            stack.setData(
                    DataComponentTypes.LORE,
                    ItemLore.lore(
                            lore.stream()
                                    .map(
                                            c ->
                                                    c.decorationIfAbsent(
                                                            TextDecoration.ITALIC,
                                                            TextDecoration.State.FALSE))
                                    .toList()));
        }
        return MenuLore.wrap(UiIcons.style(stack, -1));
    }

    private static ItemStack filler() {
        ItemStack stack = ItemStack.of(Material.GRAY_STAINED_GLASS_PANE);
        stack.setData(
                DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        return UiIcons.style(stack, -1);
    }
}
