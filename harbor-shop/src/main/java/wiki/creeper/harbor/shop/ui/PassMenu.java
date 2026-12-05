package wiki.creeper.harbor.shop.ui;

import static wiki.creeper.harbor.shop.ui.MenuSupport.named;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.PassDef;
import wiki.creeper.harbor.shop.data.ShopProfile;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pass.PassMath;
import wiki.creeper.harbor.shop.util.UuidV7;

/**
 * The season pass screen (/패스). The top five rows hold the reward levels (a lime chip once reached,
 * the level as the stack size); the banded bottom row has, between the paging arrows, the premium,
 * premium+ and level purchase buttons in the middle (each only while it can still be bought) and
 * the progress to the next level on the right. The page is in the title.
 */
final class PassMenu {

    /** Levels per page (the five rows above the bottom row). */
    private static final int PER_PAGE = 45;

    private final ShopRuntime rt;
    private final PassManager passes;
    private final MenuSupport ui;

    PassMenu(ShopRuntime rt, PassManager passes, MenuSupport ui) {
        this.rt = rt;
        this.passes = passes;
        this.ui = ui;
    }

    void open(Player player, int page) {
        Optional<PassDef> found = rt.currentPass();
        if (found.isEmpty()) {
            ui.msg().send(player, "shop.pass.none");
            return;
        }
        PassDef def = found.get();
        UUID uuid = player.getUniqueId();
        ShopProfile.Pass pass = rt.profile(uuid).pass();
        int level = PassMath.level(def, pass.exp(), pass.bought());
        List<Integer> levels = new ArrayList<>();
        for (int i = 1; i <= def.levels(); i++) {
            levels.add(i);
        }
        int pages = Math.max(1, (levels.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        PagedMenu<Integer> menu =
                new PagedMenu<>(
                        ui.msg()
                                .get(
                                        "shop.pass.title",
                                        Placeholder.unparsed("name", def.name()),
                                        Placeholder.unparsed("level", String.valueOf(level)),
                                        Placeholder.unparsed("max", String.valueOf(def.levels())),
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6,
                        levels,
                        l -> new PagedMenu.Entry(levelIcon(def, l, level, pass), e -> {}),
                        named(Material.ARROW, ui.msg().get("shop.menu.previous")),
                        named(Material.ARROW, ui.msg().get("shop.menu.next")));
        menu.show(player, shown);
        int nav = menu.size() - 9;
        // Page buttons reopen through here so the purchase buttons survive a page turn
        if (shown > 0) {
            menu.button(
                    nav,
                    named(Material.ARROW, ui.msg().get("shop.menu.previous")),
                    e -> open(player, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    nav + 8,
                    named(Material.ARROW, ui.msg().get("shop.menu.next")),
                    e -> open(player, shown + 1));
        }
        menu.button(
                nav + 7,
                named(
                        Material.EXPERIENCE_BOTTLE,
                        ui.msg()
                                .get(
                                        "shop.pass.progress",
                                        Placeholder.unparsed(
                                                "exp",
                                                String.valueOf(
                                                        PassMath.progress(
                                                                def, pass.exp(), pass.bought()))),
                                        Placeholder.unparsed(
                                                "need", String.valueOf(def.expPerLevel())))),
                null);
        if (pass.premium() < PassMath.PREMIUM) {
            UUID order = UuidV7.next();
            long price = def.prices().premium();
            menu.button(
                    nav + 3,
                    buyIcon(
                            "minecraft:gold_ingot",
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_premium",
                                            Placeholder.unparsed("price", String.valueOf(price))),
                            price,
                            null),
                    e ->
                            ui.confirm(
                                    player,
                                    ui.plain("shop.pass.premium"),
                                    price,
                                    () ->
                                            ui.report(
                                                    player,
                                                    passes.buyPremium(
                                                            player, PassMath.PREMIUM, order))));
        }
        if (pass.premium() < PassMath.PREMIUM_PLUS) {
            UUID order = UuidV7.next();
            long price = PassMath.premiumPrice(def, pass.premium(), PassMath.PREMIUM_PLUS);
            String levelsUp = String.valueOf(def.premiumPlusLevels());
            menu.button(
                    nav + 4,
                    buyIcon(
                            "minecraft:diamond",
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_premium_plus",
                                            Placeholder.unparsed("price", String.valueOf(price)),
                                            Placeholder.unparsed("levels", levelsUp)),
                            price,
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_premium_plus_note",
                                            Placeholder.unparsed("levels", levelsUp))),
                    e ->
                            ui.confirm(
                                    player,
                                    ui.plain("shop.pass.premium_plus"),
                                    price,
                                    () ->
                                            ui.report(
                                                    player,
                                                    passes.buyPremium(
                                                            player,
                                                            PassMath.PREMIUM_PLUS,
                                                            order))));
        }
        if (level < def.levels()) {
            UUID order = UuidV7.next();
            long price = def.prices().level();
            menu.button(
                    nav + 5,
                    buyIcon(
                            "minecraft:emerald",
                            ui.msg()
                                    .get(
                                            "shop.pass.buy_level",
                                            Placeholder.unparsed("price", String.valueOf(price))),
                            price,
                            ui.msg().get("shop.pass.buy_level_note")),
                    e ->
                            ui.confirm(
                                    player,
                                    ui.plain("shop.pass.level"),
                                    price,
                                    () -> ui.report(player, passes.buyLevels(player, 1, order))));
        }
    }

    /** A purchase button: the price and an optional note, an empty line, the click hint. */
    private ItemStack buyIcon(
            String material, Component name, long price, @Nullable Component note) {
        List<Component> lore = new ArrayList<>();
        lore.add(
                ui.msg()
                        .get(
                                "shop.menu.price",
                                Placeholder.unparsed("price", String.valueOf(price))));
        if (note != null) {
            lore.add(note);
        }
        lore.add(Component.empty());
        lore.add(ui.msg().get("shop.menu.buy_hint"));
        return MenuSupport.icon(material, null, name, lore);
    }

    private ItemStack levelIcon(PassDef def, int level, int reached, ShopProfile.Pass pass) {
        List<Component> lore = new ArrayList<>();
        for (PassDef.Reward r : def.rewardsAt(level)) {
            boolean claimed = pass.claimed().contains(PassMath.claimKey(r));
            HarborId cosmetic = r.cosmetic();
            String title = r.title();
            String what =
                    cosmetic != null
                            ? rt.cosmetic(cosmetic).map(CosmeticDef::name).orElse(cosmetic.path())
                            : title != null
                                    ? PlainTextComponentSerializer.plainText()
                                            .serialize(
                                                    SeasonServices.titles()
                                                            .display(TitleId.of(title)))
                                    : ui.plain("shop.pass.pearls") + " " + r.pearls();
            lore.add(
                    ui.msg()
                            .get(
                                    "shop.pass.reward_line",
                                    Placeholder.unparsed(
                                            "track",
                                            ui.plain("shop.pass.track." + r.track().key())),
                                    Placeholder.unparsed("reward", what),
                                    Placeholder.unparsed("state", claimed ? "✔" : "")));
        }
        Material material =
                level <= reached
                        ? Material.LIME_STAINED_GLASS_PANE
                        : Material.GRAY_STAINED_GLASS_PANE;
        ItemStack stack =
                named(
                        material,
                        ui.msg()
                                .get(
                                        "shop.pass.level_name",
                                        Placeholder.unparsed("level", String.valueOf(level))));
        if (level <= stack.getMaxStackSize()) {
            stack.setAmount(level);
        }
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(lore.stream().map(MenuSupport::noItalic).toList()));
        return stack;
    }
}
