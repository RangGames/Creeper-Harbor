package wiki.creeper.harbor.core.gui;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.Collection;
import java.util.Map;
import java.util.Set;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.ItemModels;

/**
 * Menu icons in the pack's pixel-art style (proposed). Menus keep building their buttons from
 * vanilla materials; {@link Menu#button} passes each one through {@link #style}, which swaps the
 * look for the pack's {@code harbor:ui/<name>} model. Without the pack the vanilla item stays (see
 * {@link ItemModels}).
 *
 * <p>Only menu-made buttons change: an item that already has a custom model, carries plugin data,
 * or has neither a set item name nor a hidden tooltip (a real item on display, e.g. an auction
 * listing) is left alone. Sources and the generator are in {@code models-src/ui}.
 */
public final class UiIcons {

    /** Invisible slot (frames and separators). */
    public static final String BLANK = "harbor:ui/blank";

    private static final String PREFIX = "harbor:ui/";

    /** Marker model of packs that also carry the {@code harbor:ui} font (menu row bands). */
    private static final String BAND_MARKER = "harbor:ui/band";

    private static final Key FONT = Key.key("harbor", "ui");

    /**
     * Materials that always mean a control. None at the moment: dyes are also used as content
     * (locked entries, income marks), so the on/off switch is set by {@link MenuIcons#toggle}
     * instead. Real objects (books, maps, chests...) keep the pack's own item textures.
     */
    private static final Map<Material, String> ICONS = Map.of();

    /** On/off switch models, set directly by {@link MenuIcons#toggle}. */
    static final String TOGGLE_ON = "harbor:ui/toggle_on";

    static final String TOGGLE_OFF = "harbor:ui/toggle_off";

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

    /** Whether the item shows one of these icons (a control, not menu content). */
    static boolean isIcon(@Nullable ItemStack item) {
        if (item == null || item.isEmpty()) {
            return false;
        }
        Key model = item.getData(DataComponentTypes.ITEM_MODEL);
        return model != null
                && model.namespace().equals("harbor")
                && model.value().startsWith("ui/");
    }

    /**
     * The menu title with a tinted band drawn behind each given row (0-5): control bars such as the
     * paging row. The band is a glyph of the {@code harbor:ui} font placed through the title (it
     * moves left to the panel edge, draws, and moves back to where the title starts). Without that
     * font in the served pack the title is returned unchanged.
     */
    static Component banded(Component title, Collection<Integer> rows) {
        if (rows.isEmpty()
                || !ItemModels.available(Harbor.api().content().snapshot(), BAND_MARKER)) {
            return title;
        }
        StringBuilder glyphs = new StringBuilder();
        for (int row : rows) {
            if (row >= 0 && row < 6) {
                glyphs.append('\uE0F0').append((char) (0xE100 + row)).append('\uE0F1');
            }
        }
        return Component.empty()
                .append(Component.text(glyphs.toString(), NamedTextColor.WHITE).font(FONT))
                .append(title);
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
