package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.IntConsumer;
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
 * /harbor catchfx screen (proposed). Rows: status, catch effect skins, the catch effect size (one
 * button per fish grade), bobber landing skins, catch card number skins, and the off buttons. A
 * click plays the skin in front of the admin (or shows a sample card) and makes their own fishing
 * use it, without owning the cosmetic. Main thread only.
 */
public final class CatchFxMenu {

    private static final int SLOT_STATUS = 4;
    private static final int CATCH_ROW = 9;
    private static final int SIZE_ROW = 18;
    private static final int CAST_ROW = 27;
    private static final int CARD_ROW = 36;
    private static final int SLOT_CATCH_OFF = 47;
    private static final int SLOT_CAST_OFF = 49;
    private static final int SLOT_CARD_OFF = 51;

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

    private static final List<Material> GRADE_ICONS =
            List.of(
                    Material.WHITE_DYE,
                    Material.LIME_DYE,
                    Material.LIGHT_BLUE_DYE,
                    Material.PURPLE_DYE,
                    Material.ORANGE_DYE,
                    Material.RED_DYE);

    private final ShopRuntime rt;
    private final CatchFxPresenter presenter;
    private final Map<UUID, Grade> grades = new HashMap<>();

    public CatchFxMenu(ShopRuntime rt, CatchFxPresenter presenter) {
        this.rt = rt;
        this.presenter = presenter;
    }

    private MessageService msg() {
        return rt.api().messages();
    }

    /** Fish grade whose size the catch skins play at (legendary until changed). */
    public Grade grade(Player player) {
        return grades.getOrDefault(player.getUniqueId(), Grade.LEGENDARY);
    }

    public void open(Player player) {
        Menu menu = new Menu(msg().get("shop.catchfx.gui.title"), 6);
        int catchSel = presenter.previewOf(player);
        int castSel = presenter.castPreviewOf(player);
        int cardSel = presenter.cardPreviewOf(player);
        Grade grade = grade(player);

        menu.button(SLOT_STATUS, status(catchSel, castSel, cardSel, grade), null);

        header(
                menu,
                CATCH_ROW,
                Material.FISHING_ROD,
                "shop.catchfx.gui.catch_header",
                "shop.catchfx.gui.catch_desc");
        row(
                menu,
                CATCH_ROW + 1,
                FxShared.CATCH_SKINS,
                CATCH_ICONS,
                "shop.catchfx.skin.",
                "shop.catchfx.gui.click_catch",
                catchSel,
                0,
                skin -> {
                    presenter.preview(player, skin);
                    presenter.play(player, skin, grade(player));
                    after(player);
                });

        header(
                menu,
                SIZE_ROW,
                Material.SPYGLASS,
                "shop.catchfx.gui.size_header",
                "shop.catchfx.gui.size_desc");
        Grade[] all = Grade.values();
        for (int i = 0; i < all.length; i++) {
            Grade g = all[i];
            Component name =
                    msg().get(
                                    "shop.catchfx.gui.size_button",
                                    Placeholder.component(
                                            "grade", msg().get("shop.catchfx.grade." + g.key())));
            List<Component> lore = new ArrayList<>();
            lore.add(
                    msg().get(
                                    g == grade
                                            ? "shop.catchfx.gui.selected"
                                            : "shop.catchfx.gui.size_click"));
            menu.button(
                    SIZE_ROW + 2 + i,
                    icon(GRADE_ICONS.get(i), name, lore, g == grade),
                    e -> {
                        grades.put(player.getUniqueId(), g);
                        int skin = presenter.previewOf(player);
                        if (skin >= 0) {
                            presenter.play(player, skin, g);
                        }
                        open(player);
                    });
        }

        header(
                menu,
                CAST_ROW,
                Material.STRING,
                "shop.catchfx.gui.cast_header",
                "shop.catchfx.gui.cast_desc");
        row(
                menu,
                CAST_ROW + 1,
                FxShared.CAST_SKINS,
                CAST_ICONS,
                "shop.catchfx.cast.",
                "shop.catchfx.gui.click_cast",
                castSel,
                0,
                skin -> {
                    presenter.previewCast(player, skin);
                    presenter.playCast(player, skin);
                    after(player);
                });

        header(
                menu,
                CARD_ROW,
                Material.MAP,
                "shop.catchfx.gui.card_header",
                "shop.catchfx.gui.card_desc");
        row(
                menu,
                CARD_ROW + 1,
                FxShared.CARD_SKINS,
                CARD_ICONS,
                "shop.catchfx.card.",
                "shop.catchfx.gui.click_card",
                cardSel,
                1,
                skin -> {
                    presenter.previewCard(player, skin);
                    presenter.playCard(player, skin);
                    after(player);
                });

        menu.button(
                SLOT_CATCH_OFF,
                icon(Material.BARRIER, msg().get("shop.catchfx.gui.catch_off"), List.of(), false),
                e -> {
                    presenter.preview(player, -1);
                    open(player);
                });
        menu.button(
                SLOT_CAST_OFF,
                icon(Material.BARRIER, msg().get("shop.catchfx.gui.cast_off"), List.of(), false),
                e -> {
                    presenter.previewCast(player, -1);
                    open(player);
                });
        menu.button(
                SLOT_CARD_OFF,
                icon(Material.BARRIER, msg().get("shop.catchfx.gui.card_off"), List.of(), false),
                e -> {
                    presenter.previewCard(player, -1);
                    open(player);
                });

        ItemStack pane =
                icon(Material.GRAY_STAINED_GLASS_PANE, Component.text(" "), List.of(), false);
        pane.setData(
                DataComponentTypes.TOOLTIP_DISPLAY,
                TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
        for (int slot = 0; slot < menu.size(); slot++) {
            if (menu.getInventory().getItem(slot) == null) {
                menu.button(slot, pane, null);
            }
        }
        menu.open(player);
    }

    /** One row of skin buttons; style = index + base (number skins start at 1). */
    private void row(
            Menu menu,
            int first,
            List<String> names,
            List<Material> icons,
            String namePrefix,
            String clickKey,
            int selected,
            int base,
            IntConsumer onClick) {
        for (int i = 0; i < names.size(); i++) {
            int skin = i + base;
            String name = names.get(i);
            boolean on = skin == selected;
            List<Component> lore = new ArrayList<>();
            lore.add(msg().get("shop.catchfx.gui.id", Placeholder.unparsed("id", name)));
            lore.add(msg().get(on ? "shop.catchfx.gui.selected" : clickKey));
            menu.button(
                    first + i,
                    icon(icons.get(i % icons.size()), msg().get(namePrefix + name), lore, on),
                    e -> onClick.accept(skin));
        }
    }

    private void header(Menu menu, int slot, Material material, String nameKey, String descKey) {
        menu.button(
                slot, icon(material, msg().get(nameKey), List.of(msg().get(descKey)), false), null);
    }

    private ItemStack status(int catchSel, int castSel, int cardSel, Grade grade) {
        Component none = msg().get("shop.catchfx.gui.none");
        List<Component> lore = new ArrayList<>();
        lore.add(
                msg().get(
                                "shop.catchfx.gui.status_catch",
                                Placeholder.component(
                                        "name",
                                        catchSel < 0
                                                ? none
                                                : msg().get(
                                                                "shop.catchfx.skin."
                                                                        + FxShared.CATCH_SKINS.get(
                                                                                catchSel)))));
        lore.add(
                msg().get(
                                "shop.catchfx.gui.status_size",
                                Placeholder.component(
                                        "grade", msg().get("shop.catchfx.grade." + grade.key()))));
        lore.add(
                msg().get(
                                "shop.catchfx.gui.status_cast",
                                Placeholder.component(
                                        "name",
                                        castSel < 0
                                                ? none
                                                : msg().get(
                                                                "shop.catchfx.cast."
                                                                        + FxShared.CAST_SKINS.get(
                                                                                castSel)))));
        lore.add(
                msg().get(
                                "shop.catchfx.gui.status_card",
                                Placeholder.component(
                                        "name",
                                        cardSel < 1
                                                ? none
                                                : msg().get(
                                                                "shop.catchfx.card."
                                                                        + FxShared.CARD_SKINS.get(
                                                                                cardSel - 1)))));
        lore.add(Component.empty());
        lore.add(msg().get("shop.catchfx.gui.status_hint"));
        return icon(Material.BOOK, msg().get("shop.catchfx.gui.status_title"), lore, false);
    }

    private void after(Player player) {
        if (!rt.api().fx().enabled(player, FxOption.FISHING)) {
            msg().send(player, "shop.catchfx.no_shader");
        }
        open(player);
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
