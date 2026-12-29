package wiki.creeper.harbor.collection.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.collection.api.AquariumService;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.content.StatBonus;
import wiki.creeper.harbor.collection.data.CollectionData;
import wiki.creeper.harbor.collection.view.AquariumView;
import wiki.creeper.harbor.collection.view.CollectionView;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;

/**
 * Harbor aquarium progress screen (/수족관, proposed), in three parts:
 *
 * <ul>
 *   <li>top row (information only): the current stage with the donation rate bar and species
 *       remaining until the next stage, then one pearl per stage with its threshold and buffs
 *   <li>middle 4 rows, 4 columns with a margin on both sides: donatable species; species in the
 *       inventory come first and glint, and clicking opens the donation confirmation screen (the
 *       same {@link AquariumManager#donateSlot} → donateItems transaction as donating from hand).
 *       Species not yet donated and not in your collection are hidden as silhouettes
 *   <li>bottom row (controls): paging, the donation box shortcut and the species filter (remaining
 *       · donated · all)
 * </ul>
 */
final class AquariumMenu {

    private static final int COLUMNS = 4;

    private static final int PER_PAGE = 4 * COLUMNS;

    /** First stage marker; the five stages sit in the middle of the top row. */
    private static final int STAGE_SLOT = 2;

    private static final int STAGE_SLOTS = 5;

    private final HarborApi api;
    private final AquariumManager aquarium;
    private final CollectionManager collection;

    AquariumMenu(HarborApi api, AquariumManager aquarium, CollectionManager collection) {
        this.api = api;
        this.aquarium = aquarium;
        this.collection = collection;
    }

    private static ItemStack control(
            String art, Material fallback, Component label, List<Component> lore, boolean glint) {
        ItemStack item = MenuItems.icon(fallback, label, lore, glint);
        ItemModels.apply(item, "harbor:ui/reef_" + art);
        return item;
    }

    private MessageService msg() {
        return api.messages();
    }

    void open(Player viewer, AquariumView.Filter filter, int page) {
        AquariumService.Status status = aquarium.status();
        AquariumRules rules = aquarium.rules();
        List<AquariumView.StageRow> stages =
                AquariumView.stages(rules, status.stage(), aquarium.participation().total());
        int season = api.infra().season().value();
        Map<FishId, Integer> donatable = new LinkedHashMap<>();
        Map<FishId, FishDef> defs = new HashMap<>();
        for (FishDef f : api.content().snapshot().all(FishDef.TYPE).values()) {
            if (AquariumManager.donatableFish(f, season)) {
                donatable.put(f.id(), f.no());
                defs.put(f.id(), f);
            }
        }
        CollectionData mine = collection.data(viewer.getUniqueId());
        var tally = aquarium.participation();
        List<AquariumView.SpeciesRow> rows =
                AquariumView.species(
                        donatable,
                        aquarium.donatedSpecies(),
                        inventory(viewer),
                        filter,
                        fish -> tally.needed(fish) && mine.donations().getOrDefault(fish, 0) == 0);
        int pages = CollectionView.pages(rows.size(), PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg().get("collection.aquarium.menu.title")
                                .append(
                                        Component.text(
                                                "  ·  " + (shown + 1) + " / " + pages,
                                                net.kyori.adventure.text.format.NamedTextColor
                                                        .AQUA)),
                        6);
        header(menu, status, stages);
        menu.button(
                7,
                control("book", Material.BOOK, Component.text("물고기 도감"), List.of(), false),
                e -> menu.afterClick(viewer, () -> viewer.performCommand("도감")));
        controls(menu, viewer, filter);
        int start = shown * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < rows.size(); i++) {
            AquariumView.SpeciesRow row = rows.get(start + i);
            FishDef def = defs.get(row.fish());
            if (def == null) {
                continue;
            }
            menu.button(
                    MenuGrid.showcase(i),
                    species(viewer.getUniqueId(), def, row, mine, rules),
                    row.inInventory() && !aquarium.viewOnly()
                            ? e -> menu.afterClick(viewer, () -> donate(viewer, row, filter, shown))
                            : null);
        }
        if (rows.isEmpty()) {
            menu.button(
                    22,
                    MenuItems.icon(
                            Material.PAPER,
                            msg().get("collection.aquarium.menu.empty_" + filter.key())),
                    null);
        }
        menu.band(0).band(5);
        if (shown > 0) {
            menu.button(
                    45,
                    MenuItems.icon(Material.ARROW, msg().get("collection.menu.previous")),
                    e -> open(viewer, filter, shown - 1));
        }
        menu.button(
                49,
                control(
                        "log",
                        Material.MAP,
                        msg().get(
                                        "collection.menu.page",
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages)),
                                        Placeholder.unparsed("count", String.valueOf(rows.size()))),
                        List.of(),
                        false),
                null);
        if (shown < pages - 1) {
            menu.button(
                    53,
                    MenuItems.icon(Material.ARROW, msg().get("collection.menu.next")),
                    e -> open(viewer, filter, shown + 1));
        }
        menu.open(viewer);
    }

    private void header(
            Menu menu, AquariumService.Status status, List<AquariumView.StageRow> stages) {
        int width = MenuItems.barWidth(api);
        Optional<AquariumView.StageRow> next =
                stages.stream().filter(AquariumView.StageRow::next).findFirst();
        double target = next.map(r -> r.stage().rate()).orElse(1.0);
        List<Component> lore = new ArrayList<>();
        lore.add(
                MenuItems.bar(
                        api,
                        CollectionView.filled(target <= 0 ? 1 : status.rate() / target, width),
                        width));
        lore.add(
                msg().get(
                                "collection.aquarium.menu.rate",
                                Placeholder.unparsed(
                                        "rate",
                                        String.format(Locale.ROOT, "%.1f", status.rate() * 100)),
                                Placeholder.unparsed("species", String.valueOf(status.species())),
                                Placeholder.unparsed(
                                        "donatable", String.valueOf(status.donatable()))));
        lore.add(Component.empty());
        var tally = aquarium.participation();
        lore.add(
                msg().get(
                                "collection.aquarium.menu.credits",
                                Placeholder.unparsed("earned", String.valueOf(tally.earned())),
                                Placeholder.unparsed("total", String.valueOf(tally.total())),
                                Placeholder.unparsed("goal", String.valueOf(tally.goal()))));
        lore.add(msg().get("collection.aquarium.menu.rule"));
        AquariumView.remaining(stages, tally.earned())
                .ifPresentOrElse(
                        left ->
                                lore.add(
                                        msg().get(
                                                        "collection.aquarium.menu.remaining",
                                                        Placeholder.unparsed(
                                                                "stage",
                                                                String.valueOf(
                                                                        next.map(
                                                                                        r ->
                                                                                                r.stage()
                                                                                                        .stage())
                                                                                .orElse(0))),
                                                        Placeholder.unparsed(
                                                                "left", String.valueOf(left)))),
                        () -> lore.add(msg().get("collection.aquarium.menu.max_stage")));
        lore.add(
                msg().get(
                                "collection.aquarium.menu.points",
                                Placeholder.unparsed("points", String.valueOf(status.points()))));
        menu.button(
                1,
                control(
                        "shell",
                        Material.HEART_OF_THE_SEA,
                        msg().get(
                                        "collection.aquarium.menu.stage",
                                        Placeholder.unparsed(
                                                "stage", String.valueOf(status.stage()))),
                        lore,
                        true),
                null);
        int slot = STAGE_SLOT;
        for (AquariumView.StageRow row : stages) {
            if (slot >= STAGE_SLOT + STAGE_SLOTS) {
                break;
            }
            List<Component> stageLore = new ArrayList<>();
            stageLore.add(
                    msg().get(
                                    "collection.aquarium.menu.stage_need",
                                    Placeholder.unparsed(
                                            "rate",
                                            String.format(
                                                    Locale.ROOT, "%.0f", row.stage().rate() * 100)),
                                    Placeholder.unparsed("needed", String.valueOf(row.needed()))));
            for (StatBonus bonus : row.stage().modifiers()) {
                stageLore.add(new MilestoneMenu(api, collection).stat(bonus));
            }
            String key = "collection.aquarium.menu.stage_note." + row.stage().stage();
            if (msg().has(key)) {
                stageLore.add(msg().get(key));
            }
            stageLore.add(Component.empty());
            stageLore.add(
                    msg().get(
                                    row.reached()
                                            ? "collection.aquarium.menu.reached"
                                            : row.next()
                                                    ? "collection.aquarium.menu.next"
                                                    : "collection.aquarium.menu.locked"));
            ItemStack marker =
                    MenuItems.icon(
                            row.reached()
                                    ? Material.LIME_STAINED_GLASS
                                    : row.next()
                                            ? Material.YELLOW_STAINED_GLASS
                                            : Material.GRAY_STAINED_GLASS,
                            msg().get(
                                            "collection.aquarium.menu.stage_name",
                                            Placeholder.unparsed(
                                                    "stage", String.valueOf(row.stage().stage()))),
                            stageLore,
                            false);
            ItemModels.apply(
                    marker,
                    "harbor:ui/pearl_" + (row.reached() ? "lit" : row.next() ? "next" : "dim"));
            menu.button(slot++, marker, null);
        }
    }

    /** Bottom row: the donation box and the filter between the paging arrows. */
    private void controls(Menu menu, Player viewer, AquariumView.Filter filter) {
        if (!aquarium.viewOnly()) {
            box(menu, viewer);
        }
        menu.button(
                51,
                control(
                        "filter",
                        Material.HOPPER,
                        msg().get(
                                        "collection.aquarium.menu.filter",
                                        Placeholder.component(
                                                "value",
                                                msg().get(
                                                                "collection.aquarium.menu.filter_"
                                                                        + filter.key()))),
                        List.of(msg().get("collection.menu.cycle_hint")),
                        false),
                e -> open(viewer, filter.next(), 0));
    }

    private void box(Menu menu, Player viewer) {
        menu.button(
                47,
                control(
                        "chest",
                        Material.CHEST,
                        msg().get("collection.aquarium.menu.box"),
                        List.of(msg().get("collection.aquarium.menu.box_hint")),
                        false),
                e -> menu.afterClick(viewer, () -> aquarium.openDonationBox(viewer)));
    }

    private ItemStack species(
            UUID viewer,
            FishDef fish,
            AquariumView.SpeciesRow row,
            CollectionData mine,
            AquariumRules rules) {
        boolean known =
                row.inInventory()
                        || row.donated()
                        || collection.entry(viewer, fish.id(), CollectionScope.TOTAL).isPresent();
        List<Component> lore = new ArrayList<>();
        lore.add(
                msg().get(
                                row.donated()
                                        ? "collection.aquarium.menu.donated"
                                        : "collection.aquarium.menu.missing"));
        var tally = aquarium.participation();
        lore.add(
                msg().get(
                                "collection.aquarium.menu.donors",
                                Placeholder.unparsed(
                                        "count",
                                        String.valueOf(tally.credits().getOrDefault(fish.id(), 0))),
                                Placeholder.unparsed("goal", String.valueOf(tally.goal()))));
        lore.add(
                msg().get(
                                !tally.needed(fish.id())
                                        ? "collection.aquarium.menu.full"
                                        : mine.donations().getOrDefault(fish.id(), 0) > 0
                                                ? "collection.aquarium.menu.already"
                                                : "collection.aquarium.menu.can_help"));
        if (!known) {
            lore.add(
                    msg().get(
                                    "collection.hint.region",
                                    Placeholder.unparsed(
                                            "region", collection.regionName(fish.region()))));
        }
        lore.add(
                msg().get(
                                "collection.aquarium.menu.my_count",
                                Placeholder.unparsed(
                                        "count",
                                        String.valueOf(
                                                Math.min(
                                                        rules.perPlayerSpeciesCap(),
                                                        mine.donations()
                                                                .getOrDefault(fish.id(), 0)))),
                                Placeholder.unparsed(
                                        "cap", String.valueOf(rules.perPlayerSpeciesCap()))));
        if (row.inInventory() && !aquarium.viewOnly()) {
            lore.add(Component.empty());
            lore.add(
                    msg().get(
                                    row.donated()
                                            ? "collection.aquarium.menu.click_donate"
                                            : "collection.aquarium.menu.click_donate_first"));
        }
        Component name =
                known
                        ? msg().get(
                                        "item.name." + fish.grade().key(),
                                        Placeholder.unparsed("name", fish.name()))
                        : msg().get(
                                        "collection.menu.unknown",
                                        Placeholder.unparsed("no", String.valueOf(fish.no())));
        return MenuItems.fish(api, fish, known, name, lore, row.inInventory());
    }

    /** Inventory (slots 0~35): species → first slot holding it. */
    private Map<FishId, Integer> inventory(Player player) {
        Map<FishId, Integer> out = new HashMap<>();
        ItemStack[] contents = player.getInventory().getStorageContents();
        for (int slot = 0; slot < contents.length; slot++) {
            Optional<FishDef> fish = aquarium.eligible(contents[slot]);
            if (fish.isPresent()) {
                out.putIfAbsent(fish.get().id(), slot);
            }
        }
        return out;
    }

    private void donate(
            Player viewer, AquariumView.SpeciesRow row, AquariumView.Filter filter, int page) {
        int slot = row.inventorySlot();
        if (!aquarium.available(viewer)) return;
        if (aquarium.eligible(viewer.getInventory().getItem(slot))
                .map(FishDef::id)
                .filter(row.fish()::equals)
                .isEmpty()) {
            msg().send(viewer, "collection.aquarium.changed_slot");
            open(viewer, filter, page);
            return;
        }
        viewer.closeInventory();
        Runnable resume =
                () -> {
                    if (aquarium.available(viewer)
                            && viewer.getOpenInventory().getType()
                                    == org.bukkit.event.inventory.InventoryType.CRAFTING)
                        open(viewer, filter, page);
                };
        var _ =
                aquarium.donateSlot(
                                viewer, slot, "menu", "collection.aquarium.changed_slot", resume)
                        .thenAccept(
                                ok -> {
                                    if (ok) resume.run();
                                });
    }
}
