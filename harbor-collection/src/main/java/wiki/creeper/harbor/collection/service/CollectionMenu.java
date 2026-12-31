package wiki.creeper.harbor.collection.service;

import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.collection.api.CollectionEntry;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.RecordEntry;
import wiki.creeper.harbor.collection.view.CollectionView;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;

/**
 * Collection screen (/도감, docs 20 4.4 + proposed). The top row has all/region tabs (completion per
 * region) and the reward track; the middle 4 rows hold species in 7 columns with a margin on both
 * sides; the bottom row has the controls between the paging arrows: filter (all · unregistered ·
 * registered), grade, sort (number · grade · recent registration), the recent registrations
 * shortcut and, once the view differs from the default, a reset. The page is in the title.
 * Registered species show the species model icon + my record; unregistered show a silhouette +
 * hint. Clicking opens an illustrated detail page (description, hint or my record, server #1 per
 * league). Region page backgrounds (custom font) will be added once the resource pack is ready.
 */
final class CollectionMenu {

    private static final int COLUMNS = 9;
    private static final int PER_PAGE = 4 * COLUMNS;

    private static final int NAV = 45;
    private static final int MAX_REGION_TABS = 7;
    private static final DateTimeFormatter DATE =
            DateTimeFormatter.ofPattern("yyyy-MM-dd", Locale.ROOT);

    private final HarborApi api;
    private final CollectionManager collection;
    private java.util.Map<String, wiki.creeper.harbor.core.api.Yoonseul.Discovery> history =
            java.util.Map.of();
    private boolean onlyRare;
    private boolean ready;

    private boolean discovered(FishDef f) {
        var d = history.get(f.id().toString());
        return d != null && d.personal();
    }

    CollectionMenu(HarborApi api, CollectionManager collection) {
        this.api = api;
        this.collection = collection;
    }

    private MessageService msg() {
        return api.messages();
    }

    void open(Player viewer, UUID owner, int page) {
        open(viewer, owner, CollectionView.State.DEFAULT.withPage(page));
    }

    void open(Player viewer, UUID owner, CollectionView.State state) {
        if (!ready) {
            var previous = viewer.getOpenInventory().getTopInventory();
            var _ =
                    api.database()
                            .async(c -> wiki.creeper.harbor.core.api.Yoonseul.history(c, owner))
                            .whenCompleteAsync(
                                    (entries, err) -> {
                                        if (!viewer.isOnline()
                                                || !viewer.getOpenInventory()
                                                        .getTopInventory()
                                                        .equals(previous)) return;
                                        ready = true;
                                        if (err == null) history = entries;
                                        else
                                            viewer.sendMessage("윤슬 기록을 불러오지 못했어요. 잠시 후 다시 열어 주세요.");
                                        open(viewer, owner, state);
                                    },
                                    collection.tasks.main());
            return;
        }
        List<FishDef> defs = new ArrayList<>(api.content().snapshot().all(FishDef.TYPE).values());
        List<CollectionView.Item> items = new ArrayList<>();
        for (FishDef f : defs) {
            if (onlyRare && !discovered(f)) continue;
            Optional<CollectionEntry> entry =
                    collection.entry(owner, f.id(), CollectionScope.TOTAL);
            items.add(
                    new CollectionView.Item(
                            f.id(),
                            f.no(),
                            f.grade(),
                            f.region(),
                            entry.map(CollectionEntry::firstCaught).orElse(null)));
        }
        List<CollectionView.Item> shown = CollectionView.apply(items, state);
        int pages = CollectionView.pages(shown.size(), PER_PAGE);
        int page = Math.clamp(state.page(), 0, pages - 1);
        CollectionView.State s = state.withPage(page);
        String season = pct(collection.percent(owner, CollectionScope.SEASON, null));
        Menu menu =
                new Menu(
                        msg().get(
                                        state.sort() == CollectionView.Sort.RECENT
                                                        && state.filter()
                                                                == CollectionView.Filter.REGISTERED
                                                ? "collection.menu.title_recent"
                                                : "collection.menu.title",
                                        Placeholder.unparsed("percent", season),
                                        Placeholder.unparsed("page", String.valueOf(page + 1)),
                                        Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        menu.caption(0, (page + 1) + " / " + pages);
        menu.caption(1, s.sort() == CollectionView.Sort.RECENT ? "최근 등록" : "물고기 도감");
        menu.caption(2, season + "%");
        if (shown.isEmpty()) menu.caption(3, "empty");
        tabs(menu, viewer, owner, s);
        int start = page * PER_PAGE;
        for (int i = 0; i < PER_PAGE && start + i < shown.size(); i++) {
            CollectionView.Item item = shown.get(start + i);
            int slot = MenuGrid.fish(i);
            api.content()
                    .snapshot()
                    .get(FishDef.TYPE, item.id().id())
                    .ifPresent(
                            f ->
                                    menu.button(
                                            slot,
                                            icon(owner, f),
                                            e ->
                                                    menu.afterClick(
                                                            viewer,
                                                            () -> open(viewer, owner, f, s))));
        }
        if (shown.isEmpty()) {
            menu.button(
                    22, MenuItems.icon(Material.PAPER, msg().get("collection.menu.empty")), null);
        }
        nav(menu, viewer, owner, s, pages, shown.size());
        long found =
                history.values().stream()
                        .filter(wiki.creeper.harbor.core.api.Yoonseul.Discovery::personal)
                        .count();
        if (found > 0) {
            menu.selected(NAV + 7, onlyRare);
            menu.button(
                    NAV + 7,
                    MenuItems.icon(
                            Material.NETHER_STAR,
                            Component.text(onlyRare ? "전체 어종 보기" : "✦ 윤슬 발견 · " + found + "종")),
                    e -> {
                        onlyRare = !onlyRare;
                        open(viewer, owner, s.withPage(0));
                    });
        }

        menu.guide(GuideTopic.COLLECTION).open(viewer);
    }

    // ------------------------------------------------------------------ top row

    private void tabs(Menu menu, Player viewer, UUID owner, CollectionView.State s) {
        menu.selected(0, s.region() == null);
        String total = pct(collection.percent(owner, CollectionScope.TOTAL, null));
        menu.button(
                0,
                MenuItems.icon(
                        Material.BOOK,
                        msg().get(
                                        s.region() == null
                                                ? "collection.menu.tab_selected"
                                                : "collection.menu.tab",
                                        Placeholder.component(
                                                "name", msg().get("collection.menu.tab_all"))),
                        List.of(
                                msg().get(
                                                "collection.menu.tab_percent",
                                                Placeholder.unparsed("percent", total))),
                        s.region() == null),
                s.region() == null ? null : e -> open(viewer, owner, s.withRegion(null)));
        List<RegionDef> regions = regions();
        for (int i = 0; i < MAX_REGION_TABS; i++) {
            int slot = 1 + i;
            if (i >= regions.size()) {
                menu.button(slot, MenuItems.filler(), null);
                continue;
            }
            RegionDef region = regions.get(i);
            boolean selected = region.id().equals(s.region());
            menu.selected(slot, selected);
            double percent = collection.percent(owner, CollectionScope.TOTAL, region.id());
            int width = MenuItems.barWidth(api);
            menu.button(
                    slot,
                    MenuItems.icon(
                            percent >= 100 ? Material.FILLED_MAP : Material.MAP,
                            msg().get(
                                            selected
                                                    ? "collection.menu.tab_selected"
                                                    : "collection.menu.tab",
                                            Placeholder.unparsed("name", region.name())),
                            List.of(
                                    MenuItems.bar(
                                            api,
                                            CollectionView.filled(percent / 100, width),
                                            width),
                                    msg().get(
                                                    "collection.menu.tab_percent",
                                                    Placeholder.unparsed("percent", pct(percent)))),
                            selected || percent >= 100),
                    selected ? null : e -> open(viewer, owner, s.withRegion(region.id())));
        }
        menu.button(
                8,
                MenuItems.icon(
                        Material.NETHER_STAR,
                        msg().get("collection.menu.track"),
                        List.of(msg().get("collection.menu.track_hint")),
                        false),
                e ->
                        new MilestoneMenu(api, collection)
                                .open(viewer, owner, () -> open(viewer, owner, s)));
    }

    /** Region tab order: unlock level → ID. */
    private List<RegionDef> regions() {
        List<RegionDef> regions =
                new ArrayList<>(api.content().snapshot().all(RegionDef.TYPE).values());
        regions.sort(
                Comparator.comparingInt((RegionDef r) -> r.unlock().level())
                        .thenComparing(r -> r.id().id().toString()));
        return regions;
    }

    // ------------------------------------------------------------------ bottom row

    private void nav(
            Menu menu, Player viewer, UUID owner, CollectionView.State s, int pages, int count) {
        boolean recent = s.withPage(0).equals(CollectionView.State.RECENT);
        menu.selected(NAV + 2, !recent && s.filter() != CollectionView.Filter.ALL);
        menu.selected(NAV + 3, s.grade() != null);
        menu.selected(NAV + 4, !recent && s.sort() != CollectionView.Sort.NUMBER);
        menu.selected(NAV + 5, recent);
        if (s.page() > 0) {
            menu.button(
                    NAV,
                    MenuItems.icon(Material.ARROW, msg().get("collection.menu.previous")),
                    e -> open(viewer, owner, s.withPage(s.page() - 1)));
        }
        menu.button(
                NAV + 2,
                MenuItems.icon(
                        Material.HOPPER,
                        msg().get(
                                        "collection.menu.filter",
                                        Placeholder.component(
                                                "value",
                                                msg().get(
                                                                "collection.menu.filter_"
                                                                        + s.filter().key()))),
                        List.of(
                                msg().get(
                                                "collection.menu.page",
                                                Placeholder.unparsed(
                                                        "page", String.valueOf(s.page() + 1)),
                                                Placeholder.unparsed(
                                                        "pages", String.valueOf(pages)),
                                                Placeholder.unparsed(
                                                        "count", String.valueOf(count))),
                                Component.empty(),
                                msg().get("collection.menu.cycle_hint")),
                        false),
                e -> open(viewer, owner, s.withFilter(s.filter().next())));
        Component grade =
                s.grade() == null
                        ? msg().get("collection.menu.grade_all")
                        : msg().get("collection.grade." + s.grade().key());
        menu.button(
                NAV + 3,
                MenuItems.icon(
                        Material.AMETHYST_SHARD,
                        msg().get("collection.menu.grade", Placeholder.component("value", grade)),
                        List.of(msg().get("collection.menu.cycle_hint")),
                        false),
                e -> open(viewer, owner, s.withGrade(CollectionView.nextGrade(s.grade()))));
        menu.button(
                NAV + 4,
                MenuItems.icon(
                        Material.COMPARATOR,
                        msg().get(
                                        "collection.menu.sort",
                                        Placeholder.component(
                                                "value",
                                                msg().get(
                                                                "collection.menu.sort_"
                                                                        + s.sort().key()))),
                        List.of(msg().get("collection.menu.cycle_hint")),
                        false),
                e -> open(viewer, owner, s.withSort(s.sort().next())));
        menu.button(
                NAV + 5,
                MenuItems.icon(
                        Material.CLOCK,
                        msg().get("collection.menu.recent"),
                        List.of(msg().get("collection.menu.recent_hint")),
                        false),
                e -> open(viewer, owner, CollectionView.State.RECENT));
        if (!s.withPage(0).equals(CollectionView.State.DEFAULT)) {
            menu.button(
                    NAV + 6,
                    MenuItems.icon(
                            Material.BARRIER,
                            msg().get("collection.menu.reset"),
                            List.of(msg().get("collection.menu.reset_hint")),
                            false),
                    e -> open(viewer, owner, CollectionView.State.DEFAULT));
        }
        if (s.page() < pages - 1) {
            menu.button(
                    NAV + 8,
                    MenuItems.icon(Material.ARROW, msg().get("collection.menu.next")),
                    e -> open(viewer, owner, s.withPage(s.page() + 1)));
        }
    }

    // ------------------------------------------------------------------ species

    private ItemStack icon(UUID owner, FishDef fish) {
        Optional<CollectionEntry> entry = collection.entry(owner, fish.id(), CollectionScope.TOTAL);
        List<Component> lore = new ArrayList<>();
        if (entry.isPresent()) {
            lore.add(
                    msg().get(
                                    "collection.menu.no",
                                    Placeholder.unparsed("no", String.valueOf(fish.no()))));
            lore.add(waterType(fish));
            lore.add(best(entry.get()));
            lore.add(
                    msg().get(
                                    "collection.menu.first_caught",
                                    Placeholder.unparsed("date", date(entry.get()))));
            lore.add(Component.empty());
            lore.add(msg().get("collection.menu.detail_hint"));
            if (discovered(fish)) {
                lore.add(
                        Component.text(
                                "✦ 윤슬 발견 · 상세에서 비교",
                                net.kyori.adventure.text.format.NamedTextColor.AQUA));
                if (onlyRare) fish = wiki.creeper.harbor.core.api.Yoonseul.skin(fish);
            }
            return MenuItems.fish(
                    api,
                    fish,
                    true,
                    msg().get(
                                    "item.name." + fish.grade().key(),
                                    Placeholder.unparsed("name", fish.name())),
                    lore,
                    false);
        }
        lore.addAll(hints(owner, fish));
        return MenuItems.fish(
                api,
                fish,
                false,
                msg().get(
                                "collection.menu.unknown",
                                Placeholder.unparsed("no", String.valueOf(fish.no()))),
                lore,
                false);
    }

    private Component waterType(FishDef fish) {
        boolean sea = fish.tags().contains("sea");
        boolean fresh = fish.tags().contains("fresh");
        if (sea && fresh) {
            return msg().get("collection.menu.water_both");
        }
        if (sea) {
            return msg().get("collection.menu.water_sea");
        }
        return msg().get(fresh ? "collection.menu.water_fresh" : "collection.menu.water_none");
    }

    private Component best(CollectionEntry entry) {
        return msg().get(
                        "collection.menu.best",
                        Placeholder.unparsed("size", CollectionManager.fmt(entry.maxSize())),
                        QualityStars.placeholder(
                                api,
                                "quality",
                                Quality.of(Math.clamp(entry.bestQuality(), 1, 5)).display()),
                        Placeholder.unparsed("count", String.valueOf(entry.count())));
    }

    private String date(CollectionEntry entry) {
        ZoneId zone = api.time().now().getZone();
        return DATE.format(entry.firstCaught().atZone(zone));
    }

    /**
     * Hint reveal per stage (0 region → 1 time of day → 2 weather·bait → 3
     * zone·moon·job·hint_text).
     */
    private List<Component> hints(UUID owner, FishDef fish) {
        int level = collection.level(owner, fish.id());
        List<Component> lines = new ArrayList<>();
        lines.add(
                msg().get(
                                "collection.hint.region",
                                Placeholder.unparsed(
                                        "region", collection.regionName(fish.region()))));
        if (level >= 1) {
            lines.add(
                    msg().get(
                                    "collection.hint.time",
                                    Placeholder.unparsed(
                                            "value",
                                            wiki.creeper.harbor.core.api.FishHours.display(
                                                    fish.time()))));
        }
        if (level >= 2) {
            lines.add(
                    msg().get(
                                    "collection.hint.weather",
                                    Placeholder.unparsed("value", list(fish.weather()))));
            lines.add(
                    msg().get(
                                    "collection.hint.bait",
                                    Placeholder.unparsed(
                                            "value",
                                            list(
                                                    fish.bait().stream()
                                                            .map(this::itemName)
                                                            .toList()))));
        }
        if (level >= 3) {
            lines.add(
                    msg().get(
                                    "collection.hint.extra",
                                    Placeholder.unparsed("area", list(fish.area())),
                                    Placeholder.unparsed("moon", list(fish.moon())),
                                    Placeholder.unparsed(
                                            "tier",
                                            String.valueOf(Math.max(1, fish.jobTierMin())))));
            String text = fish.hintText();
            if (text != null && !text.isBlank()) {
                lines.add(msg().get("collection.hint.text", Placeholder.unparsed("text", text)));
            }
        }
        return lines;
    }

    /** Item name from items/*.yml without MiniMessage tags (the ID name if undefined). */
    private String itemName(ItemId item) {
        return api.content()
                .snapshot()
                .get(ItemDef.TYPE, item.id())
                .map(d -> MiniMessage.miniMessage().stripTags(d.name()))
                .orElseGet(() -> ContentNames.plain(item.id()));
    }

    private static String list(List<String> values) {
        return values.isEmpty() ? "-" : String.join(", ", values);
    }

    private void open(Player viewer, UUID owner, FishDef fish, CollectionView.State from) {
        List<Component> body = new ArrayList<>();
        Optional<CollectionEntry> entry = collection.entry(owner, fish.id(), CollectionScope.TOTAL);
        if (entry.isPresent()) {
            fish.lore().forEach(line -> body.add(MiniMessage.miniMessage().deserialize(line)));
            body.add(Component.empty());
            body.add(waterType(fish));
            body.add(best(entry.get()));
            body.add(
                    msg().get(
                                    "collection.menu.first_caught",
                                    Placeholder.unparsed("date", date(entry.get()))));
        }
        var records = new ArrayList<Component>();
        if (entry.isPresent()) {
            for (String league : wiki.creeper.harbor.collection.api.RecordService.LEAGUES) {
                List<RecordEntry> top = collection.serverTop(fish.id(), league, 1);
                if (!top.isEmpty()) {
                    records.add(
                            msg().get(
                                            "collection.menu.leader",
                                            Placeholder.component(
                                                    "league",
                                                    msg().get("collection.league." + league)),
                                            Placeholder.unparsed("player", top.getFirst().name()),
                                            Placeholder.unparsed(
                                                    "size",
                                                    CollectionManager.fmt(top.getFirst().size()))));
                }
            }
        } else {
            body.addAll(hints(owner, fish));
        }
        Component title =
                entry.isPresent()
                        ? msg().get(
                                        "item.name." + fish.grade().key(),
                                        Placeholder.unparsed("name", fish.name()))
                        : msg().get(
                                        "collection.menu.unknown",
                                        Placeholder.unparsed("no", String.valueOf(fish.no())));
        Menu detail = wiki.creeper.harbor.core.gui.ChoiceMenu.fishDetail(title);
        var plain =
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
        if (entry.isPresent()) {
            detail.caption(1, plain.serialize(waterType(fish)));
            detail.caption(2, plain.serialize(best(entry.get())));
        } else detail.caption(1, plain.serialize(msg().get("browse.unrecorded")));
        var first = history.get(fish.id().toString());
        if (first != null
                && history.values().stream()
                        .anyMatch(wiki.creeper.harbor.core.api.Yoonseul.Discovery::personal)) {
            body.add(
                    Component.text(
                            "✦ 서버 최초 · "
                                    + first.name()
                                    + " · "
                                    + java.time.Instant.ofEpochMilli(first.time())
                                            .atZone(java.time.ZoneId.of("Asia/Seoul"))
                                            .toLocalDate()));
        }
        if (discovered(fish)) {
            var rare = wiki.creeper.harbor.core.api.Yoonseul.skin(fish);
            var notes = new ArrayList<>(body);
            if (owner.equals(viewer.getUniqueId())) {
                boolean held =
                        java.util.Arrays.stream(viewer.getInventory().getContents())
                                .filter(java.util.Objects::nonNull)
                                .anyMatch(
                                        stack ->
                                                api.items().read(stack).orElse(null)
                                                                instanceof
                                                                wiki.creeper.harbor.core.api
                                                                                .HarborItem.Fish
                                                                        item
                                                        && item.yoonseul()
                                                        && item.species().equals(fish.id()));
                notes.add(Component.text(held ? "가방에 보유 중" : "가방에 없음"));
                notes.add(Component.text("개인 어항에서 손에 들고 전시할 수 있어요."));
            }
            detail.button(
                    23,
                    MenuItems.fish(api, rare, true, Component.text(rare.name()), notes, false),
                    null);
            detail.button(21, MenuItems.fish(api, fish, true, title, body, false), null);
        } else
            detail.button(
                    22, MenuItems.fish(api, fish, entry.isPresent(), title, body, false), null);
        detail.button(
                29,
                MenuItems.icon(
                        Material.SPYGLASS, msg().get("browse.habitat"), hints(owner, fish), false),
                null);
        detail.button(
                33,
                MenuItems.icon(
                        entry.isPresent() ? Material.GOLD_INGOT : Material.GRAY_DYE,
                        msg().get("browse.records"),
                        records.isEmpty() ? List.of(msg().get("browse.unrecorded")) : records,
                        false),
                null);
        detail.button(
                49,
                MenuItems.icon(Material.ARROW, msg().get("collection.menu.back")),
                e -> detail.afterClick(viewer, () -> open(viewer, owner, from)));
        detail.guide(GuideTopic.COLLECTION).open(viewer);
    }

    static String pct(double percent) {
        return String.format(Locale.ROOT, "%.1f", percent);
    }
}
