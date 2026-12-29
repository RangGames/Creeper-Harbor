package wiki.creeper.harbor.collection.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;
import java.util.OptionalInt;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.RecordEntry;
import wiki.creeper.harbor.collection.api.RecordService;
import wiki.creeper.harbor.collection.view.CollectionView;
import wiki.creeper.harbor.collection.view.RecordRanks;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;

/**
 * Biggest-catch records screen (/기록, proposed). Opened without arguments it shows species selection
 * (7 columns; only species registered in the cumulative collection are clickable); after picking a
 * species it shows league tabs (bronze, silver, gold and overall) in the top row, this season's
 * server TOP 10 as a podium (1st in the middle, 2nd and 3rd below it on either side, 4th-10th in
 * one row, the rank as the stack size), and in the bottom row the way back and my rank, season best
 * and size remaining to TOP 10. Data comes from the same server record cache as the billboard, so
 * the DB is not read.
 */
final class RecordsMenu {

    private static final int COLUMNS = 9;
    private static final int PER_PAGE = 4 * COLUMNS;
    private static final int TOP = 10;

    /** Podium slots of ranks 1-3, then ranks 4-10 in the row below. */
    private static final int[] RANK_SLOTS = {13, 21, 23, 28, 29, 30, 31, 32, 33, 34};

    /** League tabs, in the middle of the top row. */
    private static final int[] LEAGUE_SLOTS = {3, 5, 7, 1};

    private final HarborApi api;
    private final CollectionManager collection;

    RecordsMenu(HarborApi api, CollectionManager collection) {
        this.api = api;
        this.collection = collection;
    }

    private MessageService msg() {
        return api.messages();
    }

    // ------------------------------------------------------------------ species selection

    void pick(Player viewer, int page) {
        List<FishDef> fish = new ArrayList<>(api.content().snapshot().all(FishDef.TYPE).values());
        fish.sort(Comparator.comparingInt(FishDef::no));
        UUID uuid = viewer.getUniqueId();
        int pages = CollectionView.pages(fish.size(), PER_PAGE);
        int shown = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg().get(
                                        "collection.records.pick_title",
                                        Placeholder.unparsed("page", String.valueOf(shown + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        menu.button(
                4,
                MenuItems.icon(
                        Material.BOOK,
                        msg().get("collection.records.pick_guide"),
                        List.of(msg().get("collection.records.pick_guide_hint")),
                        false),
                null);
        int start = shown * PER_PAGE;
        menu.caption(0, (shown + 1) + " / " + pages);
        for (int i = 0; i < PER_PAGE && start + i < fish.size(); i++) {
            FishDef f = fish.get(start + i);
            boolean known = collection.entry(uuid, f.id(), CollectionScope.TOTAL).isPresent();
            List<RecordEntry> top = collection.serverTop(f.id(), "all", 1);
            List<Component> lore = new ArrayList<>();
            if (known && !top.isEmpty()) {
                lore.add(
                        msg().get(
                                        "collection.records.leader",
                                        Placeholder.unparsed("player", top.getFirst().name()),
                                        Placeholder.unparsed(
                                                "size",
                                                CollectionManager.fmt(top.getFirst().size()))));
            }
            lore.add(
                    msg().get(
                                    known
                                            ? "collection.records.pick_hint"
                                            : "collection.records.pick_locked"));
            menu.button(
                    9 + i,
                    MenuItems.fish(
                            api,
                            f,
                            known,
                            known
                                    ? msg().get(
                                                    "item.name." + f.grade().key(),
                                                    Placeholder.unparsed("name", f.name()))
                                    : msg().get(
                                                    "collection.menu.unknown",
                                                    Placeholder.unparsed(
                                                            "no", String.valueOf(f.no()))),
                            lore,
                            false),
                    known ? e -> open(viewer, f, "all", () -> pick(viewer, shown)) : null);
        }
        if (shown > 0) {
            menu.button(
                    45,
                    MenuItems.icon(Material.ARROW, msg().get("collection.menu.previous")),
                    e -> pick(viewer, shown - 1));
        }
        if (shown < pages - 1) {
            menu.button(
                    53,
                    MenuItems.icon(Material.ARROW, msg().get("collection.menu.next")),
                    e -> pick(viewer, shown + 1));
        }
        menu.open(viewer);
    }

    // ------------------------------------------------------------------ single species

    void open(Player viewer, FishDef fish, String league, Runnable back) {
        Menu menu =
                new Menu(
                        msg().get(
                                        "collection.records.title",
                                        Placeholder.unparsed("name", fish.name())),
                        5);
        menu.band(0).band(4);
        int tab = 0;
        for (String l : RecordService.LEAGUES) {
            boolean selected = l.equals(league);
            menu.selected(LEAGUE_SLOTS[tab], selected);
            menu.button(
                    LEAGUE_SLOTS[tab++],
                    MenuItems.icon(
                            selected ? Material.LIME_BANNER : Material.WHITE_BANNER,
                            msg().get(
                                            selected
                                                    ? "collection.records.league_selected"
                                                    : "collection.records.league",
                                            Placeholder.component(
                                                    "name", msg().get("collection.league." + l))),
                            selected
                                    ? List.of()
                                    : List.of(msg().get("collection.records.league_pick")),
                            selected),
                    selected ? null : e -> open(viewer, fish, l, back));
        }
        List<RecordEntry> top = collection.serverTop(fish.id(), league, TOP);
        for (int rank = 0; rank < Math.min(3, top.size()); rank++)
            menu.caption(
                    rank + 1,
                    CollectionManager.fmt(top.get(rank).size()) + (rank == 0 ? " cm" : ""));
        collection
                .entry(viewer.getUniqueId(), fish.id(), CollectionScope.TOTAL)
                .ifPresent(e -> menu.caption(0, CollectionManager.fmt(e.maxSize()) + " cm"));
        for (int i = 0; i < TOP; i++) {
            ItemStack icon =
                    i < top.size()
                            ? head(top.get(i), i + 1)
                            : MenuItems.icon(
                                    Material.LIGHT_GRAY_STAINED_GLASS_PANE,
                                    msg().get(
                                                    "collection.records.empty_rank",
                                                    Placeholder.unparsed(
                                                            "rank", String.valueOf(i + 1))));
            icon.setAmount(i + 1);
            menu.button(RANK_SLOTS[i], icon, null);
        }
        menu.button(
                36,
                MenuItems.icon(Material.ARROW, msg().get("collection.menu.back")),
                e -> back.run());
        var player = viewer.getUniqueId();
        var best =
                top.stream()
                        .filter(entry -> entry.player().equals(player))
                        .map(RecordEntry::size)
                        .findFirst();
        if (best.isPresent() || top.size() < TOP) {
            menu.button(40, mine(viewer, fish, top, best), null);
            menu.open(viewer);
            return;
        }
        menu.button(
                40,
                MenuItems.icon(
                        Material.FISHING_ROD,
                        msg().get("collection.records.mine"),
                        List.of(Component.text("조회 중")),
                        false),
                null);
        menu.open(viewer);
        var _ =
                collection
                        .leagueBest(player, fish.id(), league)
                        .whenComplete(
                                (size, error) -> {
                                    if (!menu.showing(viewer)) return;
                                    menu.button(
                                            40,
                                            error == null
                                                    ? mine(viewer, fish, top, size)
                                                    : MenuItems.icon(
                                                            Material.PAPER,
                                                            Component.text(
                                                                    "기록을 불러오지 못했습니다. 다시 열어 주세요.")),
                                            null);
                                });
    }

    private ItemStack head(RecordEntry entry, int rank) {
        String key =
                switch (rank) {
                    case 1 -> "collection.records.rank_1";
                    case 2 -> "collection.records.rank_2";
                    case 3 -> "collection.records.rank_3";
                    default -> "collection.records.rank";
                };
        ItemStack stack =
                MenuItems.icon(
                        Material.PLAYER_HEAD,
                        msg().get(
                                        key,
                                        Placeholder.unparsed("rank", String.valueOf(rank)),
                                        Placeholder.unparsed("player", entry.name())),
                        List.of(
                                msg().get(
                                                "collection.records.size",
                                                Placeholder.unparsed(
                                                        "size",
                                                        CollectionManager.fmt(entry.size())))),
                        rank == 1);
        stack.setData(
                DataComponentTypes.PROFILE,
                ResolvableProfile.resolvableProfile().uuid(entry.player()).build());
        return stack;
    }

    /** My rank · this season's best · size remaining to TOP 10. */
    private ItemStack mine(
            Player viewer, FishDef fish, List<RecordEntry> top, Optional<Double> season) {
        UUID uuid = viewer.getUniqueId();

        Optional<CollectionEntry> total = collection.entry(uuid, fish.id(), CollectionScope.TOTAL);
        List<Component> lore = new ArrayList<>();
        OptionalInt rank = RecordRanks.rank(top, uuid);
        if (rank.isPresent()) {
            lore.add(
                    msg().get(
                                    "collection.records.my_rank",
                                    Placeholder.unparsed("rank", String.valueOf(rank.getAsInt()))));
        } else if (season.isPresent()) {
            OptionalDouble gap = RecordRanks.gapToTop(top, season.get(), TOP);
            lore.add(
                    msg().get(
                                    "collection.records.my_out",
                                    Placeholder.unparsed(
                                            "gap", CollectionManager.fmt(gap.orElse(0)))));
        } else {
            lore.add(msg().get("collection.records.my_none"));
        }
        season.ifPresent(
                e ->
                        lore.add(
                                msg().get(
                                                "collection.records.my_season",
                                                Placeholder.unparsed(
                                                        "size", CollectionManager.fmt(e)))));
        total.ifPresent(
                e ->
                        lore.add(
                                msg().get(
                                                "collection.records.my_total",
                                                Placeholder.unparsed(
                                                        "size",
                                                        CollectionManager.fmt(e.maxSize())))));
        lore.add(Component.empty());
        lore.add(msg().get("collection.records.league_hint"));
        return MenuItems.icon(
                Material.FISHING_ROD, msg().get("collection.records.mine"), lore, rank.isPresent());
    }
}
