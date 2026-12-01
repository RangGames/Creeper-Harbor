package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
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
 * /harbor catchfx screen (proposed): every catch skin and bobber landing skin as a button. A click
 * plays the skin in front of the admin and makes their own catches or landings use it (no ownership
 * needed); the grade button sets the size the catch skins play at. Main thread only.
 */
public final class CatchFxMenu {

    private static final int CATCH_ROW = 10;
    private static final int CAST_ROW = 28;
    private static final int SLOT_GRADE = 46;
    private static final int SLOT_CATCH_OFF = 48;
    private static final int SLOT_CAST_OFF = 50;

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

    /** Grade the catch skins of this admin play at (legendary until changed). */
    public Grade grade(Player player) {
        return grades.getOrDefault(player.getUniqueId(), Grade.LEGENDARY);
    }

    public void open(Player player) {
        Menu menu = new Menu(msg().get("shop.catchfx.gui.title"), 6);
        Grade grade = grade(player);
        menu.button(
                CATCH_ROW - 1,
                icon(
                        Material.FISHING_ROD,
                        msg().get("shop.catchfx.gui.catch_header"),
                        List.of(),
                        false),
                null);
        int catchSel = presenter.previewOf(player);
        for (int i = 0; i < FxShared.CATCH_SKINS.size(); i++) {
            int skin = i;
            String name = FxShared.CATCH_SKINS.get(i);
            menu.button(
                    CATCH_ROW + i,
                    icon(
                            CATCH_ICONS.get(i % CATCH_ICONS.size()),
                            msg().get("shop.catchfx.skin." + name),
                            List.of(
                                    msg().get(
                                                    "shop.catchfx.gui.id",
                                                    Placeholder.unparsed("id", name)),
                                    msg().get("shop.catchfx.gui.click_catch")),
                            skin == catchSel),
                    e -> {
                        presenter.preview(player, skin);
                        presenter.play(player, skin, grade(player));
                        warnShader(player);
                        open(player);
                    });
        }
        menu.button(
                CAST_ROW - 1,
                icon(Material.STRING, msg().get("shop.catchfx.gui.cast_header"), List.of(), false),
                null);
        int castSel = presenter.castPreviewOf(player);
        for (int i = 0; i < FxShared.CAST_SKINS.size(); i++) {
            int skin = i;
            String name = FxShared.CAST_SKINS.get(i);
            menu.button(
                    CAST_ROW + i,
                    icon(
                            CAST_ICONS.get(i % CAST_ICONS.size()),
                            msg().get("shop.catchfx.cast." + name),
                            List.of(
                                    msg().get(
                                                    "shop.catchfx.gui.id",
                                                    Placeholder.unparsed("id", name)),
                                    msg().get("shop.catchfx.gui.click_cast")),
                            skin == castSel),
                    e -> {
                        presenter.previewCast(player, skin);
                        presenter.playCast(player, skin);
                        warnShader(player);
                        open(player);
                    });
        }
        menu.button(
                SLOT_GRADE,
                icon(
                        Material.EXPERIENCE_BOTTLE,
                        msg().get(
                                        "shop.catchfx.gui.grade",
                                        Placeholder.component(
                                                "grade",
                                                msg().get("shop.catchfx.grade." + grade.key()))),
                        List.of(msg().get("shop.catchfx.gui.grade_hint")),
                        false),
                e -> {
                    Grade[] all = Grade.values();
                    int next = 0;
                    for (int i = 0; i < all.length; i++) {
                        if (all[i] == grade) {
                            next = (i + 1) % all.length;
                        }
                    }
                    grades.put(player.getUniqueId(), all[next]);
                    open(player);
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
        menu.open(player);
    }

    private void warnShader(Player player) {
        if (!rt.api().fx().enabled(player, FxOption.FISHING)) {
            msg().send(player, "shop.catchfx.no_shader");
        }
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
