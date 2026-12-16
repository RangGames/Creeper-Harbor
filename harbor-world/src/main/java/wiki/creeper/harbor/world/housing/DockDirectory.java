package wiki.creeper.harbor.world.housing;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;

/** Public rankings, personal lists and the owner's seven-day log. */
final class DockDirectory extends DockMenuBase {
    private static final int[] SORT_SLOTS = {0, 1, 2, 3, 4, 6, 7, 8};
    private static final int BROWSE_LIMIT = 270;

    DockDirectory(WorldKit kit, HousingManager housing) {
        super(kit, housing);
    }

    /** A random public plot other than the player's own. */
    void randomVisit(Player player) {
        UUID viewer = player.getUniqueId();
        LocalDate week = kit.api().time().gameDay().minusDays(6);
        var _ =
                kit.api()
                        .database()
                        .async(
                                c ->
                                        ProfileRepository.browse(
                                                c,
                                                ProfileRepository.Sort.NEW,
                                                BROWSE_LIMIT,
                                                week,
                                                viewer,
                                                kit.balance()))
                        .thenAcceptAsync(
                                rows -> {
                                    if (!player.isOnline()) return;
                                    List<ProfileRepository.BrowseRow> others =
                                            new ArrayList<>(rows);
                                    others.removeIf(r -> r.owner().equals(player.getUniqueId()));
                                    if (others.isEmpty()) {
                                        kit.send(player, "world.housing.random_none");
                                        return;
                                    }
                                    var pick =
                                            others.get(
                                                    java.util.concurrent.ThreadLocalRandom.current()
                                                            .nextInt(others.size()));
                                    var _ = housing.visit(player, pick.owner(), false);
                                },
                                kit.tasks().main());
    }

    // ------------------------------------------------------------------ browser

    /** /부두 둘러보기: public plots, best first. */
    void browse(Player player, ProfileRepository.Sort sort, int page) {
        UUID viewer = player.getUniqueId();
        var _ =
                kit.api()
                        .database()
                        .async(
                                c ->
                                        ProfileRepository.browse(
                                                c,
                                                sort,
                                                BROWSE_LIMIT,
                                                kit.api().time().gameDay().minusDays(6),
                                                viewer,
                                                kit.balance()))
                        .thenAcceptAsync(
                                rows -> showBrowse(player, sort, rows, page), kit.tasks().main());
    }

    private void showBrowse(
            Player player,
            ProfileRepository.Sort sort,
            List<ProfileRepository.BrowseRow> rows,
            int page) {
        if (!player.isOnline()) {
            return;
        }
        int pages = Math.max(1, (rows.size() + PER_PAGE - 1) / PER_PAGE);
        int pg = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        t(
                                "browse_title",
                                Placeholder.component("sort", t("sort." + sort.key())),
                                Placeholder.unparsed("page", String.valueOf(pg + 1)),
                                Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        for (int i = 0; i < PER_PAGE && pg * PER_PAGE + i < rows.size(); i++) {
            ProfileRepository.BrowseRow r = rows.get(pg * PER_PAGE + i);
            int rank = pg * PER_PAGE + i + 1;
            String name =
                    r.name().isEmpty()
                            ? plain(
                                    kit.api()
                                            .messages()
                                            .get(
                                                    "world.housing.default_name",
                                                    Placeholder.unparsed("owner", r.ownerName())))
                            : r.name();
            List<Component> lore = new ArrayList<>();
            lore.add(t("level", levelTags(r.progress())));
            lore.add(t("weekly", Placeholder.unparsed("count", "" + r.weekly())));
            lore.add(t("plot.owner", Placeholder.unparsed("owner", r.ownerName())));
            lore.add(
                    t(
                            "plot.stats",
                            Placeholder.unparsed("likes", String.valueOf(r.likes())),
                            Placeholder.unparsed("visits", String.valueOf(r.visits())),
                            Placeholder.unparsed("size", String.valueOf(r.size()))));
            if (!r.greeting().isEmpty()) {
                lore.add(t("plot.greeting", Placeholder.unparsed("greeting", r.greeting())));
            }
            lore.add(Component.empty());
            lore.add(t("plot.click"));
            ItemStack stack =
                    head(
                            Icons.of(
                                    Material.PLAYER_HEAD,
                                    t(
                                            "plot.name",
                                            Placeholder.unparsed("rank", String.valueOf(rank)),
                                            Placeholder.unparsed("name", name)),
                                    lore),
                            r.owner());
            UUID owner = r.owner();
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, rows.size() - pg * PER_PAGE, 1, 4, COLUMNS),
                    stack,
                    e -> {
                        player.closeInventory();
                        var _ = housing.visit(player, owner, false);
                    });
        }
        if (rows.isEmpty()) {
            String empty =
                    switch (sort) {
                        case TEAM -> "empty_team";
                        case RECENT -> "empty_recent";
                        case LIKED -> "empty_liked";
                        default -> "empty";
                    };
            menu.button(22, icon(Material.MAP, empty), null);
        }
        menu.button(
                49,
                icon(Material.HEART_OF_THE_SEA, "random"),
                e -> close(player, this::randomVisit));
        if (pg > 0) {
            menu.button(45, arrow("previous"), e -> showBrowse(player, sort, rows, pg - 1));
        }
        if (pg < pages - 1) {
            menu.button(53, arrow("next"), e -> showBrowse(player, sort, rows, pg + 1));
        }
        menu.button(47, icon(Material.ARROW, "back"), e -> housing.openMenu(player));
        // Top row: sort tabs
        ProfileRepository.Sort[] sorts = ProfileRepository.Sort.values();
        for (int i = 0; i < sorts.length && i < SORT_SLOTS.length; i++) {
            ProfileRepository.Sort s = sorts[i];
            boolean selected = s == sort;
            Component name = t("sort." + s.key());
            ItemStack tab =
                    Icons.of(
                            switch (s) {
                                case WEEK -> Material.CLOCK;
                                case LIKES -> Material.PINK_TULIP;
                                case VISITS -> Material.SPYGLASS;
                                case NEW -> Material.OAK_SAPLING;
                                case LEVEL -> Material.NETHER_STAR;
                                case TEAM -> Material.BRICKS;
                                case RECENT -> Material.COMPASS;
                                case LIKED -> Material.HEART_OF_THE_SEA;
                            },
                            selected
                                    ? t("sort_selected", Placeholder.component("name", name))
                                    : name,
                            lore(selected ? "sort_on" : "sort_off"));
            if (selected) {
                tab.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
            }
            menu.button(SORT_SLOTS[i], tab, e -> browse(player, s, 0));
        }
        menu.open(player);
    }

    private static String plain(Component c) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(c);
    }

    void activity(Player player) {
        UUID viewer = player.getUniqueId();
        LocalDate today = kit.api().time().gameDay();
        var _ =
                kit.api()
                        .database()
                        .async(c -> ProfileRepository.activity(c, viewer, today))
                        .thenAcceptAsync(
                                rows -> {
                                    if (!player.isOnline()) return;
                                    Menu menu = new Menu(t("report.title"), 4);
                                    menu.band(0).band(3);
                                    int visits = 0;
                                    int likes = 0;
                                    int notes = 0;
                                    for (int i = 0; i < 7; i++) {
                                        LocalDate day = today.minusDays(6 - i);
                                        var row =
                                                rows.stream()
                                                        .filter(r -> day.equals(r.day()))
                                                        .findFirst()
                                                        .orElse(
                                                                new ProfileRepository.Daily(
                                                                        day, 0, 0, 0));
                                        visits += row.visits();
                                        likes += row.likes();
                                        notes += row.notes();
                                        ItemStack card =
                                                Icons.of(
                                                        i == 6 ? Material.CLOCK : Material.PAPER,
                                                        t(
                                                                "report.day",
                                                                Placeholder.unparsed(
                                                                        "day", day.toString())),
                                                        counts(
                                                                row.visits(),
                                                                row.likes(),
                                                                row.notes()));
                                        menu.button(10 + i, card, null);
                                    }
                                    menu.button(
                                            4,
                                            Icons.of(
                                                    Material.FILLED_MAP,
                                                    t("report.total"),
                                                    counts(visits, likes, notes)),
                                            null);
                                    menu.button(
                                            22,
                                            icon(Material.FEATHER, "guestbook"),
                                            e -> housing.guestbook(player));
                                    menu.button(
                                            31,
                                            icon(Material.ARROW, "back"),
                                            e -> housing.openMenu(player));
                                    menu.open(player);
                                },
                                kit.tasks().main())
                        .exceptionally(
                                error -> {
                                    kit.log().warn("부두 통계 조회 실패", error);
                                    kit.tasks()
                                            .main()
                                            .execute(
                                                    () -> kit.send(player, "world.housing.failed"));
                                    return null;
                                });
    }

    private List<Component> counts(int visits, int likes, int notes) {
        return List.of(
                t("report.visits", Placeholder.unparsed("count", "" + visits)),
                t("report.likes", Placeholder.unparsed("count", "" + likes)),
                t("report.notes", Placeholder.unparsed("count", "" + notes)));
    }
}
