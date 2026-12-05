package wiki.creeper.harbor.core.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.ItemModels;

/**
 * Hand-drawn menu icons (proposed). Menus keep building their buttons from vanilla materials;
 * {@link Menu#button} passes each one through {@link #style}, which swaps the look for the pack's
 * {@code harbor:ui/<name>} model. Without the pack the vanilla item stays (see {@link ItemModels}).
 *
 * <p>Only menu-made buttons change: an item that already has a custom model, carries plugin data,
 * or has neither a set item name nor a hidden tooltip (a real item on display, e.g. an auction
 * listing) is left alone. Sources and the generator are in {@code models-src/ui}.
 */
public final class UiIcons {

    /** Invisible slot (frames and separators). */
    public static final String BLANK = "harbor:ui/blank";

    private static final String PREFIX = "harbor:ui/";

    private static final Map<Material, String> ICONS =
            Map.ofEntries(
                    Map.entry(Material.BARRIER, "close"),
                    Map.entry(Material.PAPER, "paper"),
                    Map.entry(Material.OAK_DOOR, "door"),
                    Map.entry(Material.IRON_DOOR, "door"),
                    Map.entry(Material.LIME_DYE, "toggle_on"),
                    Map.entry(Material.GRAY_DYE, "toggle_off"),
                    Map.entry(Material.RED_DYE, "minus"),
                    Map.entry(Material.HOPPER, "filter"),
                    Map.entry(Material.CHEST, "chest"),
                    Map.entry(Material.BOOK, "book"),
                    Map.entry(Material.ENCHANTED_BOOK, "enchanted_book"),
                    Map.entry(Material.WRITABLE_BOOK, "writable_book"),
                    Map.entry(Material.MAP, "map"),
                    Map.entry(Material.FILLED_MAP, "filled_map"),
                    Map.entry(Material.NAME_TAG, "name_tag"),
                    Map.entry(Material.GOLD_INGOT, "gold"),
                    Map.entry(Material.GOLD_NUGGET, "gold_small"),
                    Map.entry(Material.GOLD_BLOCK, "gold_stack"),
                    Map.entry(Material.FISHING_ROD, "rod"),
                    Map.entry(Material.COMPASS, "compass"),
                    Map.entry(Material.CLOCK, "clock"),
                    Map.entry(Material.HEART_OF_THE_SEA, "sea_heart"),
                    Map.entry(Material.SPYGLASS, "search"),
                    Map.entry(Material.NETHER_STAR, "star"),
                    Map.entry(Material.COD, "fish"),
                    Map.entry(Material.FEATHER, "feather"),
                    Map.entry(Material.EMERALD, "emerald"),
                    Map.entry(Material.DIAMOND, "diamond"),
                    Map.entry(Material.AMETHYST_SHARD, "amethyst"),
                    Map.entry(Material.GLOWSTONE_DUST, "sparkle"),
                    Map.entry(Material.EXPERIENCE_BOTTLE, "bottle"),
                    Map.entry(Material.ENDER_EYE, "eye"),
                    Map.entry(Material.BELL, "bell"),
                    Map.entry(Material.OAK_SIGN, "sign"),
                    Map.entry(Material.LILY_PAD, "lily"),
                    Map.entry(Material.NAUTILUS_SHELL, "shell"),
                    Map.entry(Material.BUCKET, "bucket"),
                    Map.entry(Material.WATER_BUCKET, "water_bucket"),
                    Map.entry(Material.FIREWORK_ROCKET, "rocket"));

    /** Colour blocks menus use as markers (tabs, states): suffix → colour chip. */
    private static final Set<String> CHIP_KINDS =
            Set.of("_STAINED_GLASS_PANE", "_STAINED_GLASS", "_CONCRETE");

    private static final Set<String> CHIP_COLORS =
            Set.of(
                    "lime",
                    "green",
                    "yellow",
                    "red",
                    "orange",
                    "magenta",
                    "light_blue",
                    "cyan",
                    "white",
                    "light_gray",
                    "gray",
                    "black");

    /** Nameless panes of these colours are background filler, not markers. */
    private static final Set<String> FILLER_COLORS = Set.of("white", "light_gray", "gray", "black");

    private UiIcons() {}

    /**
     * The button as the menu shows it: a copy with the icon model, or the item itself when it is
     * not a menu-made button or the pack has no icon for it.
     *
     * @param slot menu slot (arrows point left in the left half, right in the right half), or -1
     */
    public static ItemStack style(ItemStack item, int slot) {
        if (item.isEmpty()
                || item.isDataOverridden(DataComponentTypes.ITEM_MODEL)
                || !item.getPersistentDataContainer().isEmpty()) {
            return item;
        }
        boolean named = item.isDataOverridden(DataComponentTypes.ITEM_NAME);
        boolean nameless = tooltipHidden(item) || (named && blankName(item));
        if (!named && !nameless) {
            return item;
        }
        String icon = icon(item.getType(), slot, nameless);
        if (icon == null) {
            return item;
        }
        ItemStack styled = item.clone();
        if (!ItemModels.apply(styled, PREFIX + icon)) {
            return item;
        }
        if (icon.equals("blank")) {
            hideTooltip(styled);
        }
        return styled;
    }

    /** Invisible filler; the given pane is what shows without the pack. */
    public static ItemStack blank(Material fallback) {
        ItemStack stack = ItemStack.of(fallback);
        stack.setData(DataComponentTypes.ITEM_NAME, Component.empty());
        hideTooltip(stack);
        ItemModels.apply(stack, BLANK);
        return stack;
    }

    private static @Nullable String icon(Material material, int slot, boolean nameless) {
        if (material == Material.ARROW) {
            return slot >= 0 && slot % 9 > 4 ? "arrow_right" : "arrow_left";
        }
        if (material == Material.SPECTRAL_ARROW) {
            return "arrow_right";
        }
        String mapped = ICONS.get(material);
        if (mapped != null) {
            return mapped;
        }
        String name = material.name();
        for (String kind : CHIP_KINDS) {
            if (name.endsWith(kind)) {
                String color =
                        name.substring(0, name.length() - kind.length())
                                .toLowerCase(java.util.Locale.ROOT);
                if (!CHIP_COLORS.contains(color)) {
                    return null;
                }
                return nameless && FILLER_COLORS.contains(color) ? "blank" : "chip_" + color;
            }
        }
        return null;
    }

    private static boolean tooltipHidden(ItemStack item) {
        TooltipDisplay display = item.getData(DataComponentTypes.TOOLTIP_DISPLAY);
        return display != null && display.hideTooltip();
    }

    private static boolean blankName(ItemStack item) {
        Component name = item.getData(DataComponentTypes.ITEM_NAME);
        return name == null || PlainTextComponentSerializer.plainText().serialize(name).isBlank();
    }

    private static void hideTooltip(ItemStack stack) {
        stack.setData(
                DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
    }
}
