package wiki.creeper.harbor.shop.ui;

import static wiki.creeper.harbor.shop.ui.MenuSupport.named;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.ArrayList;
import java.util.BitSet;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.season.api.OwnedTitle;
import wiki.creeper.harbor.season.api.SeasonServices;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.api.TitleService;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.chest.ChestManager;
import wiki.creeper.harbor.shop.content.BundleDef;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.cosmetic.ChatDecor;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.cosmetic.DyeManager;
import wiki.creeper.harbor.shop.cosmetic.HideCommand;
import wiki.creeper.harbor.shop.cosmetic.WardrobePreview;
import wiki.creeper.harbor.shop.data.ShopProfile;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.order.ShopOrders;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.ui.PearlShopMenu.Group;
import wiki.creeper.harbor.shop.util.UuidV7;

/**
 * Shop screens (/상점, /보관함, /패스, /보물함). Lists are shown in a chest GUI, and purchases go through a
 * Dialog confirmation (price, balance, no-refund notice). Each purchase button uses the order_id
 * (UUID v7) created when the screen was drawn as its reference ID, so repeated clicks are processed
 * only once (docs 20 12.4). Only server-side results are trusted. Main thread only.
 *
 * <p>Layout: the shop reserves row one for categories and four rows for products; the bottom row
 * has the controls between the paging arrows (shop: tabs, the open one framed in gold, and the
 * wallet), the page is in the title. The wardrobe hub shows the owned types in 7 columns with a
 * margin on both sides. Lore lists information first, then an empty line and the click hints.
 */
public final class ShopMenus {

    public enum Tab {
        ROTATION,
        PERMANENT,
        SEASON,
        BUNDLE
    }

    /** Entries per page of the paged lists, and the columns of the wardrobe hub. */
    private static final int PER_PAGE = 45;

    private static final int HUB_COLUMNS = 7;

    private final ReturnMenu returns;
    private final SlimeBallSale slime;

    public void openReturns(Player player) {
        returns.open(player, 0);
    }

    private final ShopRuntime rt;
    private final ShopOrders orders;
    private final CosmeticManager cosmetics;
    private final MenuSupport ui;
    private final PassMenu passMenu;
    private final ChestMenu chestMenu;
    private @Nullable WardrobePreview preview;
    private @Nullable DyeMenu dyeMenu;

    public ShopMenus(
            ShopRuntime rt,
            ShopOrders orders,
            CosmeticManager cosmetics,
            PassManager passes,
            ChestManager chests,
            wiki.creeper.harbor.shop.pearl.PearlManager pearls) {
        this.rt = rt;
        this.orders = orders;
        this.cosmetics = cosmetics;
        this.ui = new MenuSupport(rt);
        this.slime = new SlimeBallSale(rt, pearls, ui);
        this.returns = new ReturnMenu(rt, pearls, ui, cosmetics, this);
        this.passMenu = new PassMenu(rt, passes, ui);
        this.chestMenu = new ChestMenu(rt, chests, ui);
    }

    /** Right-click preview on the mannequin (set by the plugin). */
    public void setPreview(WardrobePreview preview) {
        this.preview = preview;
    }

    /** Dye palette for dyeable cosmetics (set by the plugin, proposed). */
    public void setDyes(DyeManager dyes) {
        this.dyeMenu = new DyeMenu(rt, ui, dyes);
    }

    /** Shift-click on a dyeable cosmetic in the wardrobe: open the palette. true if handled. */
    private boolean tryDye(Player player, CosmeticDef def, InventoryClickEvent e, Runnable back) {
        DyeMenu menu = dyeMenu;
        if (menu == null || !e.isShiftClick() || !def.dyeable()) {
            return false;
        }
        menu.open(player, def, preview, back);
        return true;
    }

    /** Right-click on a previewable cosmetic: try it on the mannequin. true if handled. */
    private boolean tryPreview(Player player, CosmeticDef def, InventoryClickEvent e) {
        WardrobePreview p = preview;
        if (p == null || !e.isRightClick() || !WardrobePreview.previewable(def)) {
            return false;
        }
        p.show(player, def);
        return true;
    }

    private MessageService msg() {
        return ui.msg();
    }

    public void openShop(Player player, Tab tab) {
        openShop(player, tab, Group.ALL, 0);
    }

    private void openShop(Player player, Tab tab, Group group, int page) {
        ui.readWallet(player, view -> showShop(player, tab, group, page, view));
    }

    private void showShop(
            Player player, Tab tab, Group group, int page, ShopRepository.WalletView view) {
        List<Object> items = new ArrayList<>();
        int season = rt.season();
        if (tab == Tab.BUNDLE) {
            rt.snapshot().all(BundleDef.TYPE).values().stream()
                    .filter(orders::bundleOnSale)
                    .forEach(items::add);
        } else {
            List<HarborId> rotation = orders.rotation();
            rt.snapshot().all(CosmeticDef.TYPE).values().stream()
                    .filter(c -> c.sellableIn(season))
                    .filter(
                            c ->
                                    switch (tab) {
                                        case ROTATION ->
                                                c.availability()
                                                                == CosmeticDef.Availability.ROTATION
                                                        && rotation.contains(c.id());
                                        case PERMANENT ->
                                                c.availability()
                                                        == CosmeticDef.Availability.PERMANENT;
                                        case SEASON ->
                                                c.availability() == CosmeticDef.Availability.SEASON;
                                        case BUNDLE -> false;
                                    })
                    .sorted(
                            Comparator.comparing((CosmeticDef c) -> Group.of(c.category()))
                                    .thenComparing(CosmeticDef::category)
                                    .thenComparing(c -> c.id()))
                    .forEach(items::add);
        }
        if (tab == Tab.ROTATION) items.add(slime);
        var wallet = view.wallet();
        var filtered = items.stream().filter(group::matches).toList();
        int size = PearlShopMenu.PAGE_SIZE;
        int pages = Math.max(1, (filtered.size() + size - 1) / size);
        int shown = Math.clamp(page, 0, pages - 1);
        int start = shown * size;
        var visible = filtered.subList(start, Math.min(start + size, filtered.size()));
        BitSet owned = new BitSet();
        for (int i = 0; i < visible.size(); i++) {
            if (visible.get(i) instanceof CosmeticDef def
                    && cosmetics.owns(player.getUniqueId(), def.id())) {
                owned.set(PearlShopMenu.productSlot(i, visible.size()));
            }
        }
        PearlShopMenu menu =
                new PearlShopMenu(
                        tab, view.available(), shown, pages, group, owned, visible.isEmpty());
        if (tab != Tab.BUNDLE) {
            for (Group choice : Group.values()) {
                long count = items.stream().filter(choice::matches).count();
                var label =
                        msg().get("shop.catalog.group." + choice.name().toLowerCase(Locale.ROOT));
                var name =
                        msg().get(
                                        choice == group
                                                ? "shop.catalog.selected"
                                                : "shop.catalog.filter",
                                        Placeholder.component("group", label),
                                        Placeholder.unparsed("count", Long.toString(count)));
                menu.button(
                        choice.column,
                        named(Material.PAPER, name),
                        choice == group ? null : e -> openShop(player, tab, choice, 0));
            }
        }
        for (int i = 0; i < visible.size(); i++) {
            int slot = PearlShopMenu.productSlot(i, visible.size());
            var product = entry(player, visible.get(i), owned.get(slot));
            menu.button(slot, product.icon(), product.onClick());
        }
        int nav = menu.size() - 9;
        for (Tab t : Tab.values()) {
            boolean selected = t == tab;
            ItemStack icon =
                    MenuSupport.icon(
                            tabIcon(t),
                            null,
                            msg().get(
                                            selected
                                                    ? "shop.menu.tab_selected"
                                                    : "shop.menu.tab_unselected",
                                            Placeholder.unparsed("name", tabName(t))),
                            selected ? List.of() : List.of(msg().get("shop.menu.tab_hint")));
            menu.button(
                    nav + PearlShopMenu.tabColumn(t),
                    icon,
                    e -> {
                        if (!selected) openShop(player, t);
                    });
        }
        menu.button(
                nav + PearlShopMenu.WARDROBE,
                named(Material.CHEST, msg().get("shop.wardrobe.hub_title")),
                e -> menu.afterClick(player, () -> openWardrobe(player, null)));

        if (shown > 0) {
            menu.button(
                    nav,
                    named(Material.ARROW, msg().get("shop.menu.previous")),
                    e -> openShop(player, tab, group, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    nav + 8,
                    named(Material.ARROW, msg().get("shop.menu.next")),
                    e -> openShop(player, tab, group, shown + 1));
        }
        menu.button(
                nav + PearlShopMenu.WALLET,
                MenuSupport.icon(
                        "minecraft:heart_of_the_sea",
                        null,
                        msg().get(
                                        "shop.menu.wallet",
                                        Placeholder.unparsed(
                                                "pearls", String.valueOf(wallet.total())),
                                        Placeholder.unparsed("paid", String.valueOf(wallet.paid())),
                                        Placeholder.unparsed(
                                                "free", String.valueOf(wallet.free()))),
                        List.of(ui.availability(view))),
                e -> player.performCommand("진주"));
        menu.open(player);
        returns.button(player, menu);
    }

    private static String tabIcon(Tab tab) {
        return switch (tab) {
            case ROTATION -> "minecraft:clock";
            case PERMANENT -> "minecraft:chest";
            case SEASON -> "minecraft:nautilus_shell";
            case BUNDLE -> "minecraft:bundle";
        };
    }

    private String tabName(Tab tab) {
        return ui.plain("shop.menu.tab." + tab.name().toLowerCase(Locale.ROOT));
    }

    private Component price(int amount) {
        return msg().get(
                        "shop.catalog.price",
                        Placeholder.unparsed("price", String.format(Locale.ROOT, "%,d", amount)));
    }

    private PagedMenu.Entry entry(Player player, Object item, boolean owned) {
        UUID orderId = UuidV7.next();
        if (item instanceof SlimeBallSale) return slime.entry(player, orderId);
        if (item instanceof BundleDef bundle) {
            List<Component> lore = ui.lines(bundle.lore(), null, null);
            for (var id : bundle.items()) {
                rt.cosmetic(id)
                        .ifPresent(
                                part ->
                                        lore.add(
                                                msg().get(
                                                                "shop.catalog.part",
                                                                Placeholder.unparsed(
                                                                        "name", part.name()))));
            }
            if (bundle.accountLimit() > 0) {
                var limit =
                        msg().get(
                                        "shop.menu.account_limit",
                                        Placeholder.unparsed(
                                                "limit", String.valueOf(bundle.accountLimit())));
                if (!bundle.lore()
                        .contains(PlainTextComponentSerializer.plainText().serialize(limit)))
                    lore.add(limit);
            }
            lore.add(Component.empty());
            lore.add(price(bundle.price()));
            lore.add(msg().get("shop.catalog.buy"));
            ItemStack icon =
                    MenuSupport.icon(
                            bundle.icon(),
                            null,
                            msg().get(
                                            "shop.menu.bundle_name",
                                            Placeholder.unparsed("name", bundle.name())),
                            lore);
            return new PagedMenu.Entry(
                    icon,
                    e ->
                            ui.confirmShop(
                                    player,
                                    bundle.name(),
                                    bundle.price(),
                                    true,
                                    () ->
                                            ui.report(
                                                    player,
                                                    orders.buyBundle(player, bundle, orderId))));
        }
        CosmeticDef def = (CosmeticDef) item;
        boolean requirement = owned || orders.meetsRequirement(player.getUniqueId(), def);
        List<Component> info = new ArrayList<>();
        info.add(Component.empty());
        info.add(owned ? msg().get("shop.catalog.owned") : price(def.price()));
        if (!requirement) {
            info.add(
                    def.fishRequirement()
                            .flatMap(id -> rt.snapshot().get(FishDef.TYPE, id.id()))
                            .map(
                                    fish ->
                                            msg().get(
                                                            "shop.catalog.catch",
                                                            Placeholder.unparsed(
                                                                    "fish", fish.name())))
                            .orElseGet(() -> msg().get("shop.menu.requirement")));
        } else if (owned) {
            info.add(msg().get("shop.catalog.equip"));
        } else {
            info.add(msg().get("shop.catalog.buy"));
        }
        ui.addPreviewHint(info, def);
        if (def.category() == CosmeticDef.Category.EMOTE) {
            info.add(
                    msg().get(
                                    rt.settings().emote().quickKey()
                                            ? "shop.catalog.quick"
                                            : "shop.catalog.command"));
        }
        if (def.giftable()) info.add(msg().get("shop.catalog.gift"));
        ItemStack icon = ui.cosmeticIcon(def, info, List.of());
        return new PagedMenu.Entry(
                icon,
                e -> {
                    if (tryPreview(player, def, e)) {
                        return;
                    }
                    if (owned) {
                        msg().send(player, "shop.error.owned");
                        return;
                    }
                    if (!requirement) {
                        msg().send(player, "shop.error.requirement");
                        return;
                    }
                    if (!e.isLeftClick()) return;
                    ui.confirmShop(
                            player,
                            def.name(),
                            def.price(),
                            false,
                            () -> ui.report(player, orders.buyCosmetic(player, def, orderId)));
                });
    }

    // ------------------------------------------------------------------ wardrobe

    /**
     * /보관함: a hub with one icon per owned cosmetic type (proposed), then that type's list. A null
     * filter opens the hub.
     */
    public void openWardrobe(Player player, CosmeticDef.@Nullable Category filter) {
        if (filter == null) {
            openWardrobeHub(player);
        } else {
            openWardrobeList(player, filter, 0);
        }
    }

    private List<CosmeticDef> ownedCosmetics(UUID uuid) {
        return rt.profile(uuid).owned().stream()
                .map(rt::cosmetic)
                .flatMap(Optional::stream)
                .sorted(
                        Comparator.comparing(CosmeticDef::category)
                                .thenComparing(CosmeticDef::grade, Comparator.reverseOrder())
                                .thenComparing(CosmeticDef::name)
                                .thenComparing(c -> c.id()))
                .toList();
    }

    /** Owned cosmetics grouped by type, with the count and the equipped one per type. */
    private void openWardrobeHub(Player player) {
        UUID uuid = player.getUniqueId();
        ShopProfile profile = rt.profile(uuid);
        Map<CosmeticDef.Category, List<CosmeticDef>> byType =
                new EnumMap<>(CosmeticDef.Category.class);
        for (CosmeticDef def : ownedCosmetics(uuid)) {
            byType.computeIfAbsent(def.category(), k -> new ArrayList<>()).add(def);
        }
        int typeRows = Math.clamp((byType.size() + HUB_COLUMNS - 1) / HUB_COLUMNS, 1, 5);
        Menu menu = new Menu(WardrobeArt.hub(typeRows + 1), typeRows + 1);
        menu.band(typeRows);
        int index = 0;
        int total = 0;
        for (var entry : byType.entrySet()) {
            total += entry.getValue().size();
            if (index >= typeRows * HUB_COLUMNS) {
                continue;
            }
            int slot = 9 * (index / HUB_COLUMNS) + 1 + index % HUB_COLUMNS;
            index++;
            CosmeticDef.Category category = entry.getKey();
            List<Component> lore = new ArrayList<>();
            lore.add(
                    msg().get(
                                    "shop.wardrobe.category_count",
                                    Placeholder.unparsed(
                                            "count", String.valueOf(entry.getValue().size()))));
            HarborId equippedId = profile.equipped().get(category);
            CosmeticDef equipped = equippedId == null ? null : rt.cosmetic(equippedId).orElse(null);
            if (equipped != null) {
                lore.add(
                        msg().get(
                                        "shop.wardrobe.category_equipped",
                                        Placeholder.unparsed("name", equipped.name())));
            }
            lore.add(Component.empty());
            lore.add(msg().get("shop.wardrobe.category_hint"));
            Component name =
                    Component.text(
                            ui.plain("shop.category." + category.key()), NamedTextColor.YELLOW);
            menu.button(
                    slot,
                    ui.categoryIcon(category, name, lore),
                    e -> openWardrobeList(player, category, 0));
        }
        int nav = menu.size() - 9;
        menu.button(
                nav + 2,
                MenuSupport.icon(
                        "minecraft:chest",
                        "harbor:ui/reef_chest",
                        msg().get("shop.wardrobe.all"),
                        List.of(
                                msg().get(
                                                "shop.wardrobe.category_count",
                                                Placeholder.unparsed(
                                                        "count", String.valueOf(total))))),
                e -> openWardrobeList(player, null, 0));
        menu.button(
                nav + 4,
                named(Material.NAME_TAG, msg().get("shop.wardrobe.titles")),
                e -> openTitles(player));
        CosmeticManager.HideMode mode = cosmetics.hideMode(uuid);
        Component modeName =
                msg().get("shop.wardrobe.hide_mode_" + mode.name().toLowerCase(Locale.ROOT));
        menu.button(
                nav + 6,
                MenuSupport.icon(
                        switch (mode) {
                            case SHOWN -> "minecraft:ender_eye";
                            case SELF -> "minecraft:spyglass";
                            case ALL -> "minecraft:ender_pearl";
                        },
                        null,
                        msg().get(
                                        "shop.wardrobe.hide_mode",
                                        Placeholder.component("mode", modeName)),
                        List.of(
                                msg().get("shop.wardrobe.hide_mode_hint"),
                                Component.empty(),
                                msg().get("shop.wardrobe.hide_mode_click"))),
                e -> {
                    CosmeticManager.HideMode next = mode.next();
                    cosmetics.setHideMode(player, next);
                    msg().send(player, HideCommand.messageKey(next));
                    openWardrobeHub(player);
                });
        menu.open(player);
    }

    static boolean awaitingOutfit(java.util.function.Predicate<String> flag) {
        return flag.test("tutorial/reo_started")
                && flag.test("tutorial/reo_met")
                && !flag.test("tutorial/reo_equipped")
                && !flag.test("tutorial/reo_dressed")
                && !flag.test("tutorial/reo_supplied");
    }

    /** One type's cosmetics (all types when null), best grade first. */
    private void openWardrobeList(Player player, CosmeticDef.@Nullable Category filter, int page) {
        UUID uuid = player.getUniqueId();
        ShopProfile profile = rt.profile(uuid);
        List<CosmeticDef> owned =
                ownedCosmetics(uuid).stream()
                        .filter(c -> filter == null || c.category() == filter)
                        .toList();
        int pages = Math.max(1, (owned.size() + PER_PAGE - 1) / PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        int start = shown * PER_PAGE;
        var visible = owned.subList(start, Math.min(owned.size(), start + PER_PAGE));
        Menu menu = new Menu(WardrobeArt.list(filter, visible, profile, shown, pages), 6);
        ChatDecor chat = new ChatDecor(rt);
        for (int slot = 0; slot < visible.size(); slot++) {
            CosmeticDef def = visible.get(slot);
            boolean equipped = def.id().equals(profile.equipped().get(def.category()));
            List<Component> info = new ArrayList<>();
            if (equipped) {
                info.add(msg().get("shop.wardrobe.equipped"));
            }
            if (def.category() == CosmeticDef.Category.TITLE_FRAME) chat.preview(player, def, info);
            List<Component> hints = new ArrayList<>();
            hints.add(
                    msg().get(
                                    equipped
                                            ? "shop.wardrobe.click_unequip"
                                            : "shop.wardrobe.click_equip"));
            if (def.dyeable() && dyeMenu != null) {
                hints.add(msg().get("shop.wardrobe.dye_hint"));
            }
            ui.addPreviewHint(hints, def);
            ItemStack icon = ui.cosmeticIcon(def, info, hints);
            if (def.category() == CosmeticDef.Category.TITLE_FRAME)
                WardrobeArt.frame(icon, def, equipped);
            else if (equipped) {
                icon.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            }
            menu.button(
                    slot,
                    icon,
                    e -> {
                        if (tryDye(player, def, e, () -> openWardrobeList(player, filter, page))) {
                            return;
                        }
                        if (tryPreview(player, def, e)) {
                            return;
                        }
                        if (equipped) {
                            cosmetics.unequip(player, def.category());
                        } else {
                            // Capture the step before the equip event advances the tutorial.
                            var flags = rt.api().flags();
                            boolean handoff =
                                    rt.api().infra().role() == ServerRole.LOBBY
                                            && awaitingOutfit(key -> flags.hasPlayer(uuid, key));
                            var _ =
                                    cosmetics.equip(
                                            player,
                                            def.id(),
                                            menu.ifOpen(
                                                    player,
                                                    handoff
                                                            ? player::closeInventory
                                                            : () ->
                                                                    openWardrobeList(
                                                                            player, filter, page)));
                            return;
                        }
                        openWardrobeList(player, filter, page);
                    });
        }
        int nav = menu.size() - 9;
        if (shown > 0) {
            menu.button(
                    nav,
                    named(Material.ARROW, msg().get("shop.menu.previous")),
                    e -> openWardrobeList(player, filter, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    nav + 8,
                    named(Material.ARROW, msg().get("shop.menu.next")),
                    e -> openWardrobeList(player, filter, shown + 1));
        }
        menu.button(
                nav + 4,
                MenuSupport.icon(
                        "minecraft:arrow",
                        "harbor:ui/arrow_left",
                        msg().get("shop.wardrobe.back"),
                        List.of()),
                e -> openWardrobeHub(player));
        menu.open(player);
    }

    /** Title slot (same equipped value as the Season TitleService, docs 20 11.5). */
    private void openTitles(Player player) {
        TitleService titles = SeasonServices.titles();
        var _ =
                titles.list(player.getUniqueId())
                        .thenAccept(
                                list -> {
                                    var equipped = titles.equipped(player.getUniqueId());
                                    PagedMenu<OwnedTitle> menu =
                                            new PagedMenu<>(
                                                    msg().get("shop.wardrobe.titles"),
                                                    6,
                                                    list,
                                                    t -> titleEntry(player, titles, t, equipped),
                                                    named(
                                                            Material.ARROW,
                                                            msg().get("shop.menu.previous")),
                                                    named(
                                                            Material.ARROW,
                                                            msg().get("shop.menu.next")));
                                    if (equipped.isPresent()) {
                                        menu.extra(
                                                4,
                                                MenuSupport.icon(
                                                        "minecraft:barrier",
                                                        null,
                                                        msg().get("shop.wardrobe.title_clear"),
                                                        List.of(
                                                                msg().get(
                                                                                "shop.wardrobe.click_unequip"))),
                                                e -> {
                                                    titles.equip(player.getUniqueId(), null);
                                                    player.closeInventory();
                                                });
                                    }
                                    menu.show(player, 0);
                                });
    }

    private PagedMenu.Entry titleEntry(
            Player player, TitleService titles, OwnedTitle title, Optional<TitleId> equipped) {
        boolean on = equipped.isPresent() && equipped.get().equals(title.title());
        ItemStack icon =
                MenuSupport.icon(
                        "minecraft:name_tag",
                        null,
                        titles.display(title.title()),
                        on
                                ? List.of(msg().get("shop.wardrobe.equipped"))
                                : List.of(msg().get("shop.wardrobe.click_equip")));
        if (on) {
            icon.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        return new PagedMenu.Entry(
                icon,
                e -> {
                    titles.equip(player.getUniqueId(), title.title());
                    msg().send(player, "shop.wardrobe.title_equipped");
                    player.closeInventory();
                });
    }

    // ------------------------------------------------------------------ season pass

    public void openPass(Player player, int page) {
        passMenu.open(player, page);
    }

    public void openChest(Player player) {
        chestMenu.open(player);
    }
}
