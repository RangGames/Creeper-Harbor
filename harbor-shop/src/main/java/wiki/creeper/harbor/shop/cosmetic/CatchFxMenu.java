package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.shop.ShopRuntime;

/**
 * /harbor catchfx screen (proposed). Three tabs on the top row (catch effect, bobber landing, catch
 * card number); the open tab shows its skins spread over the middle rows, the bottom row has
 * "default (release the skin)", a help item and "reset to my cosmetics". A skin click plays it (or
 * shows a sample card) and applies it to the admin's own fishing, without owning it. Catch skins:
 * left click plays at the big fish (legendary) size, right click at the small fish (common) size.
 * Main thread only.
 */
public final class CatchFxMenu {

    private static final int TAB_CATCH = 0;
    private static final int TAB_CAST = 1;
    private static final int TAB_CARD = 2;

    private static final int[] TAB_SLOTS = {2, 4, 6};
    private static final int SLOT_STATUS = 8;
    private static final int SLOT_NONE = 46;
    private static final int SLOT_HELP = 49;
    private static final int SLOT_RESET = 52;

    /** Skin slots: eight over two rows, or six. */
    private static final int[] SLOTS_8 = {19, 21, 23, 25, 28, 30, 32, 34};

    private static final int[] SLOTS_6 = {20, 22, 24, 29, 31, 33};

    private static final List<Material> TAB_ICONS =
            List.of(Material.FISHING_ROD, Material.LILY_PAD, Material.FILLED_MAP);

    private static final List<Material> TAB_PANES =
            List.of(
                    Material.ORANGE_STAINED_GLASS_PANE,
                    Material.LIGHT_BLUE_STAINED_GLASS_PANE,
                    Material.MAGENTA_STAINED_GLASS_PANE);

    private static final List<String> TABS = List.of("catch", "cast", "card");

    private static final List<Material> CATCH_ICONS =
            List.of(
                    Material.EMERALD,
                    Material.PINK_PETALS,
                    Material.NETHER_STAR,
                    Material.BLAZE_POWDER,
                    Material.LIGHTNING_ROD,
                    Material.HEART_OF_THE_SEA,
                    Material.POPPY,
                    Material.ENDER_EYE);

    private static final List<Material> CAST_ICONS =
            List.of(
                    Material.LILY_PAD,
                    Material.ENCHANTED_BOOK,
                    Material.GLOWSTONE_DUST,
                    Material.PINK_DYE,
                    Material.GLOW_INK_SAC,
                    Material.SNOWBALL);

    private static final List<Material> CARD_ICONS =
            List.of(
                    Material.GOLD_INGOT,
                    Material.PRISMARINE_CRYSTALS,
                    Material.GLOW_BERRIES,
                    Material.FIRE_CHARGE,
                    Material.PACKED_ICE,
                    Material.AMETHYST_SHARD);

    private final ShopRuntime rt;
    private final CatchFxPresenter presenter;
    private final Map<UUID, Integer> tabs = new HashMap<>();

    public CatchFxMenu(ShopRuntime rt, CatchFxPresenter presenter) {
        this.rt = rt;
        this.presenter = presenter;
    }

    private MessageService msg() {
        return rt.api().messages();
    }

    public void open(Player player) {
        int tab = tabs.getOrDefault(player.getUniqueId(), TAB_CATCH);
        String key = TABS.get(tab);
        Menu menu =
                new Menu(
                        msg().get(
                                        "shop.catchfx.gui.title",
                                        Placeholder.component(
                                                "tab", msg().get("shop.catchfx.gui.tab." + key))),
                        6);

        for (int i = 0; i < TABS.size(); i++) {
            int t = i;
            boolean on = t == tab;
            String k = TABS.get(i);
            menu.button(
                    TAB_SLOTS[i],
                    icon(
                            TAB_ICONS.get(i),
                            msg().get(
                                            on
                                                    ? "shop.catchfx.gui.tab_on"
                                                    : "shop.catchfx.gui.tab_off",
                                            Placeholder.component(
                                                    "name",
                                                    msg().get("shop.catchfx.gui.tab." + k))),
                            List.of(
                                    msg().get("shop.catchfx.gui.desc." + k),
                                    Component.empty(),
                                    msg().get(
                                                    on
                                                            ? "shop.catchfx.gui.tab_open"
                                                            : "shop.catchfx.gui.tab_click")),
                            on),
                    e -> {
                        tabs.put(player.getUniqueId(), t);
                        open(player);
                    });
        }
        menu.button(SLOT_STATUS, status(player), null);

        ItemStack accent = pane(TAB_PANES.get(tab));
        for (int slot = 9; slot < 18; slot++) {
            menu.button(slot, accent, null);
        }
        for (int slot = 36; slot < 45; slot++) {
            menu.button(slot, accent, null);
        }

        int selected = selected(player, tab);
        List<String> names =
                tab == TAB_CATCH
                        ? FxShared.CATCH_SKINS
                        : tab == TAB_CAST ? FxShared.CAST_SKINS : FxShared.CARD_SKINS;
        List<Material> icons =
                tab == TAB_CATCH ? CATCH_ICONS : tab == TAB_CAST ? CAST_ICONS : CARD_ICONS;
        int[] slots = names.size() > 6 ? SLOTS_8 : SLOTS_6;
        int base = tab == TAB_CARD ? 1 : 0;
        for (int i = 0; i < names.size() && i < slots.length; i++) {
            int skin = i + base;
            String name = names.get(i);
            boolean on = skin == selected;
            List<Component> lore = new ArrayList<>();
            lore.add(msg().get("shop.catchfx.gui.id", Placeholder.unparsed("id", name)));
            lore.add(Component.empty());
            if (on) {
                lore.add(msg().get("shop.catchfx.gui.selected"));
            }
            lore.add(msg().get("shop.catchfx.gui.click." + key));
            if (tab == TAB_CATCH) {
                lore.add(msg().get("shop.catchfx.gui.click.catch_small"));
                lore.add(msg().get("shop.catchfx.gui.size_note"));
            }
            menu.button(
                    slots[i],
                    icon(
                            icons.get(i % icons.size()),
                            msg().get("shop.catchfx." + skinKey(tab) + "." + name),
                            lore,
                            on),
                    e -> {
                        if (tab == TAB_CATCH) {
                            presenter.preview(player, skin);
                            presenter.play(
                                    player,
                                    skin,
                                    e.isRightClick() ? Grade.COMMON : Grade.LEGENDARY);
                        } else if (tab == TAB_CAST) {
                            presenter.previewCast(player, skin);
                            presenter.playCast(player, skin);
                        } else {
                            presenter.previewCard(player, skin);
                            presenter.playCard(player, skin);
                        }
                        warnShader(player);
                        open(player);
                    });
        }

        boolean none = selected == CatchFxPresenter.NONE;
        menu.button(
                SLOT_NONE,
                icon(
                        Material.GLASS_BOTTLE,
                        msg().get("shop.catchfx.gui.none_button"),
                        List.of(
                                msg().get("shop.catchfx.gui.none_desc." + key),
                                Component.empty(),
                                msg().get(
                                                none
                                                        ? "shop.catchfx.gui.selected"
                                                        : "shop.catchfx.gui.none_click")),
                        none),
                e -> {
                    if (tab == TAB_CATCH) {
                        presenter.preview(player, CatchFxPresenter.NONE);
                    } else if (tab == TAB_CAST) {
                        presenter.previewCast(player, CatchFxPresenter.NONE);
                    } else {
                        presenter.previewCard(player, CatchFxPresenter.NONE);
                    }
                    open(player);
                });
        menu.button(
                SLOT_HELP,
                icon(
                        Material.BOOK,
                        msg().get("shop.catchfx.gui.help_title"),
                        List.of(
                                msg().get("shop.catchfx.gui.help_1"),
                                msg().get("shop.catchfx.gui.help_2"),
                                msg().get("shop.catchfx.gui.help_3")),
                        false),
                null);
        menu.button(
                SLOT_RESET,
                icon(
                        Material.BARRIER,
                        msg().get("shop.catchfx.gui.reset_button"),
                        List.of(msg().get("shop.catchfx.gui.reset_desc")),
                        false),
                e -> {
                    presenter.preview(player, -1);
                    presenter.previewCast(player, -1);
                    presenter.previewCard(player, -1);
                    msg().send(player, "shop.catchfx.off");
                    open(player);
                });

        ItemStack filler = pane(Material.BLACK_STAINED_GLASS_PANE);
        for (int slot = 0; slot < menu.size(); slot++) {
            if (menu.getInventory().getItem(slot) == null) {
                menu.button(slot, filler, null);
            }
        }
        menu.open(player);
    }

    private static String skinKey(int tab) {
        return tab == TAB_CATCH ? "skin" : tab == TAB_CAST ? "cast" : "card";
    }

    private int selected(Player player, int tab) {
        return tab == TAB_CATCH
                ? presenter.previewOf(player)
                : tab == TAB_CAST
                        ? presenter.castPreviewOf(player)
                        : presenter.cardPreviewOf(player);
    }

    /** What the admin sees now: per kind the skin, "default" or "my cosmetic". */
    private ItemStack status(Player player) {
        List<Component> lore = new ArrayList<>();
        for (int tab = 0; tab < TABS.size(); tab++) {
            int sel = selected(player, tab);
            Component value;
            if (sel == CatchFxPresenter.NONE) {
                value = msg().get("shop.catchfx.gui.state_none");
            } else if (sel < (tab == TAB_CARD ? 1 : 0)) {
                value = msg().get("shop.catchfx.gui.state_equipped");
            } else {
                List<String> names =
                        tab == TAB_CATCH
                                ? FxShared.CATCH_SKINS
                                : tab == TAB_CAST ? FxShared.CAST_SKINS : FxShared.CARD_SKINS;
                value =
                        msg().get(
                                        "shop.catchfx."
                                                + skinKey(tab)
                                                + "."
                                                + names.get(sel - (tab == TAB_CARD ? 1 : 0)));
            }
            lore.add(
                    msg().get(
                                    "shop.catchfx.gui.state_line",
                                    Placeholder.component(
                                            "kind",
                                            msg().get("shop.catchfx.gui.tab." + TABS.get(tab))),
                                    Placeholder.component("value", value)));
        }
        return icon(Material.SPYGLASS, msg().get("shop.catchfx.gui.status_title"), lore, false);
    }

    private void warnShader(Player player) {
        if (!rt.api().fx().enabled(player, FxOption.FISHING)) {
            msg().send(player, "shop.catchfx.no_shader");
        }
    }

    private static ItemStack pane(Material material) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(
                DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        return stack;
    }

    private static ItemStack icon(
            Material material, Component name, List<Component> lore, boolean on) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        List<Component> lines = new ArrayList<>();
        for (Component c : lore) {
            lines.add(c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        if (!lines.isEmpty()) {
            stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        }
        stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, on);
        return stack;
    }
}
