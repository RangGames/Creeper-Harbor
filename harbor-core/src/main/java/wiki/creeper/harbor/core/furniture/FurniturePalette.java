package wiki.creeper.harbor.core.furniture;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.DyedItemColor;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.List;
import java.util.Locale;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;

/** Color and shade pickers share an untinted template and the original catalog page. */
record FurniturePalette(
        Player player,
        MessageService messages,
        Menu catalog,
        String name,
        ItemStack template,
        int initialAmount,
        BooleanSupplier allowed,
        Delivery delivery) {
    private static final String PREFIX = "furniture.admin.";
    private static final int ORIGINAL = -1;

    interface Delivery {
        void give(int amount, int rgb);
    }

    static boolean selects(ClickType click) {
        return switch (click) {
            case LEFT, RIGHT, SHIFT_LEFT, SHIFT_RIGHT -> true;
            default -> false;
        };
    }

    void colors() {
        if (!allowed.getAsBoolean()) return;
        var menu = new Menu(title("color_title"), 3);
        for (int i = 0; i < FurnitureColor.PALETTE.size(); i++) {
            var color = FurnitureColor.PALETTE.get(i);
            int rgb = color.getColor().asRGB();
            Component label = text("color_" + color.name().toLowerCase(Locale.ROOT));
            var icon = preview(rgb, label, text("color_hint"));
            button(
                    menu,
                    FurnitureColor.colorSlot(i),
                    icon,
                    amount -> shades(menu, label, rgb, amount));
        }
        controls(menu, catalog, initialAmount, ORIGINAL);
        menu.open(player);
    }

    private void shades(Menu colors, Component label, int base, int amount) {
        var menu = new Menu(title("shade_title"), 6);
        Component hint = takeHint(amount);
        for (int slot = 0; slot < 45; slot++) {
            int level = FurnitureColor.percentage(slot);
            int rgb = FurnitureColor.shade(base, level);
            Component caption =
                    messages.get(
                            PREFIX + "shade_label",
                            Placeholder.component("color_name", label),
                            Placeholder.unparsed(
                                    "level", level > 0 ? "+" + level : Integer.toString(level)));
            button(
                    menu,
                    slot,
                    preview(rgb, caption, hint),
                    count -> take(Math.max(count, amount), rgb));
        }
        controls(menu, colors, amount, base);
        menu.open(player);
    }

    private void controls(Menu menu, Menu previous, int amount, int rgb) {
        int center = menu.size() - 5;
        boolean first = rgb == ORIGINAL;
        var back = ItemStack.of(Material.ARROW);
        back.setData(DataComponentTypes.CUSTOM_NAME, text(first ? "color_back" : "shade_back"));
        button(menu, center - 2, back, ignored -> previous.open(player));
        var original =
                preview(rgb, text(first ? "color_default" : "shade_default"), takeHint(amount));
        button(menu, center, original, count -> take(Math.max(count, amount), rgb));
        var book = ItemStack.of(Material.WRITABLE_BOOK);
        book.setData(DataComponentTypes.ITEM_NAME, text("color_input"));
        book.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(List.of(text("color_example"), takeHint(amount))));
        button(
                menu,
                center + 2,
                book,
                count -> {
                    player.closeInventory();
                    input(menu, Math.max(count, amount), false);
                });
    }

    private void button(Menu menu, int slot, ItemStack icon, IntConsumer click) {
        menu.button(
                slot,
                icon,
                event -> {
                    if (!selects(event.getClick())) return;
                    int amount = event.isShiftClick() ? template.getMaxStackSize() : initialAmount;
                    menu.afterClick(
                            player,
                            () -> {
                                if (allowed.getAsBoolean()) click.accept(amount);
                            });
                });
    }

    private ItemStack preview(int rgb, Component caption, Component hint) {
        ItemStack icon = template.clone();
        icon.setData(DataComponentTypes.ITEM_NAME, caption);
        List<Component> lines = List.of(hint);
        if (rgb != ORIGINAL) {
            icon.setData(
                    DataComponentTypes.DYED_COLOR, DyedItemColor.dyedItemColor(Color.fromRGB(rgb)));
            Component code =
                    messages.get(
                            PREFIX + "color_code",
                            Placeholder.unparsed("code", String.format(Locale.ROOT, "#%06X", rgb)));
            lines = List.of(code, hint);
        }
        icon.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return icon;
    }

    private Component text(String key) {
        return messages.get(PREFIX + key);
    }

    private Component title(String key) {
        return messages.get(PREFIX + key, Placeholder.unparsed("name", name));
    }

    private Component takeHint(int amount) {
        return text(amount > 1 ? "color_stack" : "menu_hint");
    }

    private void take(int amount, int rgb) {
        delivery.give(amount, rgb);
        catalog.open(player);
    }

    private void input(Menu previous, int amount, boolean retry) {
        Harbor.api()
                .dialogs()
                .afterRegistration()
                .input(
                        player,
                        title("dye_title"),
                        List.of(text(retry ? "dye_invalid" : "dye_help")),
                        text("dye_label"),
                        "",
                        32,
                        false,
                        messages.get(
                                PREFIX + "dye_take",
                                Placeholder.unparsed("amount", Integer.toString(amount))),
                        text("dye_cancel"),
                        value -> {
                            if (!allowed.getAsBoolean()) return;
                            int rgb = FurnitureColor.parse(value);
                            if (rgb < 0) input(previous, amount, true);
                            else take(amount, rgb);
                        },
                        () -> {
                            if (allowed.getAsBoolean()) previous.open(player);
                        });
    }
}
