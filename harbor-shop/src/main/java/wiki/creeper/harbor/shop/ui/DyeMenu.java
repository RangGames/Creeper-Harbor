package wiki.creeper.harbor.shop.ui;

import static wiki.creeper.harbor.shop.ui.MenuSupport.named;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.DyeColor;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.pack.ChatHeadPack;
import wiki.creeper.harbor.core.api.FleetPixels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.cosmetic.DyeManager;
import wiki.creeper.harbor.shop.cosmetic.WardrobePreview;

/**
 * Dye palette for one dyeable cosmetic (proposed; the HMCCosmetics dye menu, written fresh): the 16
 * dye colors, the shop.yml dye.presets colors and a reset to the model's own color. Left click dyes
 * it (free), right click tries the color on the wardrobe mannequin first. The current color glints.
 * Main thread only.
 *
 * <p>Layout (5 rows): the cosmetic with its current color in the middle of the top row, the dyes in
 * two rows of eight, the presets centred in the row below, and in the bottom row the way back on
 * the left and, only while a color is set, the reset in the middle.
 */
final class DyeMenu {

    private static final int ROWS = 5;
    private static final int[] DYE_SLOTS = {
        10, 11, 12, 13, 14, 15, 16, 17, 19, 20, 21, 22, 23, 24, 25, 26
    };
    private static final int PRESET_ROW = 27;

    private final ShopRuntime rt;
    private final MenuSupport ui;
    private final DyeManager dyes;

    DyeMenu(ShopRuntime rt, MenuSupport ui, DyeManager dyes) {
        this.rt = rt;
        this.ui = ui;
        this.dyes = dyes;
    }

    private MessageService msg() {
        return ui.msg();
    }

    /** Opens the palette; {@code back} returns to the wardrobe list. */
    void open(Player player, CosmeticDef def, @Nullable WardrobePreview preview, Runnable back) {
        if (!def.dyeable() || !rt.profile(player.getUniqueId()).owns(def.id())) {
            msg().send(player, "shop.dye.not_dyeable");
            return;
        }
        Integer current = dyes.dyes(player.getUniqueId()).color(def.id());
        Menu menu =
                new Menu(
                        msg().get("shop.dye.title", Placeholder.unparsed("name", def.name())),
                        ROWS);
        menu.band(0).band(ROWS - 1);
        boolean canPreview = preview != null;
        menu.button(
                4,
                ui.cosmeticIcon(
                        def,
                        List.of(
                                current == null
                                        ? msg().get("shop.dye.current_default")
                                        : swatch("shop.dye.current", current)),
                        List.of()),
                null);
        Runnable reopen = () -> open(player, def, preview, back);
        DyeColor[] colors = DyeColor.values();
        for (int i = 0; i < colors.length && i < DYE_SLOTS.length; i++) {
            int rgb = colors[i].getColor().asRGB();
            ItemStack stack =
                    ItemStack.of(
                            java.util.Objects.requireNonNull(
                                    Material.matchMaterial(
                                            colors[i].name().toLowerCase(Locale.ROOT) + "_dye")));
            menu.button(
                    DYE_SLOTS[i],
                    swatchItem(stack, null, current != null && current == rgb, canPreview),
                    e -> pick(player, def, rgb, preview, e, reopen));
        }
        List<Integer> presets = rt.settings().dye().presets();
        int presetCount = Math.min(presets.size(), 9);
        int presetStart = PRESET_ROW + (9 - presetCount) / 2;
        for (int i = 0; i < presetCount; i++) {
            int rgb = presets.get(i);
            ItemStack stack = ItemStack.of(Material.LEATHER_CHESTPLATE);
            stack.setData(
                    DataComponentTypes.DYED_COLOR,
                    io.papermc.paper.datacomponent.item.DyedItemColor.dyedItemColor(
                            Color.fromRGB(rgb)));
            stack.setData(
                    DataComponentTypes.TOOLTIP_DISPLAY,
                    TooltipDisplay.tooltipDisplay()
                            .addHiddenComponents(
                                    DataComponentTypes.DYED_COLOR,
                                    DataComponentTypes.ATTRIBUTE_MODIFIERS)
                            .build());
            menu.button(
                    presetStart + i,
                    swatchItem(
                            stack,
                            swatch("shop.dye.preset_name", rgb),
                            current != null && current == rgb,
                            canPreview),
                    e -> pick(player, def, rgb, preview, e, reopen));
        }
        int nav = menu.size() - 9;
        menu.button(nav, named(Material.OAK_DOOR, msg().get("shop.dye.back")), e -> back.run());
        if (current != null) {
            menu.button(
                    nav + 4,
                    named(Material.WATER_BUCKET, msg().get("shop.dye.reset")),
                    e -> {
                        dyes.set(player, def, null);
                        msg().send(
                                        player,
                                        "shop.dye.cleared",
                                        Placeholder.unparsed("name", def.name()));
                        reopen.run();
                    });
        }
        menu.open(player);
    }

    private void pick(
            Player player,
            CosmeticDef def,
            int rgb,
            @Nullable WardrobePreview preview,
            InventoryClickEvent e,
            Runnable reopen) {
        if (e.isRightClick() && preview != null) {
            preview.show(player, def, Color.fromRGB(rgb));
            return;
        }
        var view = player.getOpenInventory().getTopInventory();
        rt.activate(
                player,
                def.id(),
                () -> {
                    if (dyes.set(player, def, rgb)) {
                        msg().send(
                                        player,
                                        "shop.dye.done",
                                        Placeholder.unparsed("name", def.name()));
                    }
                    if (view.equals(player.getOpenInventory().getTopInventory())) reopen.run();
                });
    }

    /**
     * A palette button: "current" when it is the current color (glinting), then the click hints
     * (the preview hint only when there is a mannequin to preview on).
     */
    private ItemStack swatchItem(
            ItemStack stack, @Nullable Component name, boolean current, boolean canPreview) {
        if (name != null) {
            stack.setData(DataComponentTypes.ITEM_NAME, name);
        }
        List<Component> lore = new ArrayList<>();
        if (current) {
            lore.add(msg().get("shop.dye.selected"));
            lore.add(Component.empty());
        }
        lore.add(msg().get("shop.dye.hint"));
        if (canPreview) {
            lore.add(msg().get("shop.dye.preview_hint"));
        }
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(lore.stream().map(MenuSupport::noItalic).toList()));
        if (current) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return stack;
    }

    /** {@code <swatch>} styles text in the color. */
    private Component swatch(String key, int rgb) {
        var label =
                msg().get(
                                key,
                                Placeholder.styling("swatch", TextColor.color(rgb & 0xFFFFFF)),
                                Placeholder.unparsed("hex", hex(rgb)));
        return visibleSample(label, rgb);
    }

    // Only the square glyphs need a dim bitmap. Keep the original hex code and the dye itself.
    static Component visibleSample(Component label, int rgb) {
        if (ChatHeadPack.band(rgb) == 0) return label;
        return label.replaceText(
                config -> config.matchLiteral("■").replacement(FleetPixels.swatch(rgb)));
    }

    private static String hex(int rgb) {
        return String.format(Locale.ROOT, "%06x", rgb & 0xFFFFFF);
    }
}
