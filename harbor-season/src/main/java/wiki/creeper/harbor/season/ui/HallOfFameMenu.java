package wiki.creeper.harbor.season.ui;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.season.api.HallOfFameEntry;
import wiki.creeper.harbor.season.api.SeasonNames;
import wiki.creeper.harbor.season.content.HallOfFameCategory;
import wiki.creeper.harbor.season.hof.HallOfFameManager;
import wiki.creeper.harbor.season.hof.HofMath;
import wiki.creeper.harbor.season.hof.RecordLabels;

/**
 * Hall of fame screen (/명예의전당, docs 20 11.4 display). Chest GUI (season and category tabs);
 * hovering an entry shows details (record, date, name at the time). The page is in the title.
 *
 * <pre>
 * Top row:    category tabs (up to 7, centred; the open one glints with "▶")
 * Rows 1-4:   records (by rank per subject) in 7 columns with a margin on both sides
 * Bottom row: [prev page] . [older season] . . . [newer season] . [next page]
 * </pre>
 */
public final class HallOfFameMenu {

    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;
    private static final int MAX_TABS = 7;

    private final HarborApi api;
    private final HallOfFameManager hof;
    private final Tasks tasks;

    public HallOfFameMenu(HarborApi api, HallOfFameManager hof, Tasks tasks) {
        this.api = api;
        this.hof = hof;
        this.tasks = tasks;
    }

    /** If season is 0, the most recent season that has records. */
    public void open(Player viewer, int season, int categoryIndex) {
        List<HallOfFameCategory> categories = hof.categories();
        if (categories.isEmpty()) {
            api.messages().send(viewer, "season.hof.no_categories");
            return;
        }
        HallOfFameCategory cat =
                categories.get(Math.clamp(categoryIndex, 0, categories.size() - 1));
        var _ =
                hof.seasons()
                        .thenCompose(
                                seasons -> {
                                    int s = season > 0 ? season : seasons.getFirst();
                                    return hof.entries(s, cat.category())
                                            .thenAcceptAsync(
                                                    entries ->
                                                            render(
                                                                    viewer,
                                                                    seasons,
                                                                    s,
                                                                    categories,
                                                                    cat,
                                                                    entries,
                                                                    0),
                                                    tasks.main());
                                });
    }

    private void render(
            Player viewer,
            List<Integer> seasons,
            int season,
            List<HallOfFameCategory> categories,
            HallOfFameCategory cat,
            List<HallOfFameEntry> entries,
            int page) {
        if (!viewer.isOnline()) {
            return;
        }
        MessageService msg = api.messages();
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.clamp(page, 0, pages - 1);
        Menu menu =
                new Menu(
                        msg.get(
                                "season.hof.title",
                                Placeholder.unparsed("season", SeasonNames.shortName(api, season)),
                                Placeholder.parsed("category", cat.name()),
                                Placeholder.unparsed("page", String.valueOf(p + 1)),
                                Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);

        // Top row: category tabs
        int tabs = Math.min(MAX_TABS, categories.size());
        int tabStart = 1 + (MAX_TABS - tabs) / 2;
        for (int i = 0; i < tabs; i++) {
            HallOfFameCategory c = categories.get(i);
            int target = i;
            boolean selected = c.equals(cat);
            menu.selected(tabStart + i, selected);
            menu.button(
                    tabStart + i,
                    Icons.icon(
                            Material.GOLDEN_HELMET,
                            msg.get(
                                    selected ? "season.hof.tab_selected" : "season.hof.tab",
                                    Placeholder.component(
                                            "name",
                                            MiniMessage.miniMessage().deserialize(c.name()))),
                            selected ? List.of() : List.of(msg.get("season.hof.tab_hint")),
                            selected),
                    selected ? null : ev -> open(viewer, season, target));
        }

        // Rows 1-4: records
        for (int i = 0; i < PER_PAGE && p * PER_PAGE + i < entries.size(); i++) {
            HallOfFameEntry e = entries.get(p * PER_PAGE + i);
            List<Component> lore = new ArrayList<>();
            lore.add(
                    msg.get(
                            "season.hof.value",
                            Placeholder.unparsed("value", HofMath.format(e.value(), cat.unit()))));
            lore.add(
                    msg.get(
                            "season.hof.date",
                            Placeholder.unparsed(
                                    "date", Formats.date(e.recordedAt(), api.infra().zone()))));
            lore.add(msg.get(e.finalized() ? "season.hof.final" : "season.hof.provisional"));
            for (var d : e.detail().entrySet()) {
                String value = RecordLabels.detail(d.getKey(), d.getValue());
                if (!value.isEmpty()) {
                    lore.add(
                            msg.get(
                                    "season.hof.detail." + d.getKey(),
                                    Placeholder.unparsed("value", value)));
                }
            }
            String subject = hof.subjectName(e.subject());
            Component name =
                    msg.get(
                            subject.isEmpty() ? "season.hof.entry_plain" : "season.hof.entry",
                            Placeholder.unparsed("rank", String.valueOf(e.rank())),
                            Placeholder.unparsed("subject", subject),
                            Placeholder.unparsed(
                                    "player",
                                    RecordLabels.player(
                                            api.messages(), e.player(), e.nameAtTime())));
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, entries.size() - p * PER_PAGE, 1, 4, COLUMNS),
                    Icons.head(e.player(), name, lore),
                    null);
        }
        if (entries.isEmpty()) {
            menu.button(
                    22,
                    Icons.icon(Material.PAPER, msg.get("season.hof.empty"), List.of(), false),
                    null);
        }

        // Bottom row: paging at the ends, season switches inside
        if (p > 0) {
            menu.button(
                    45,
                    Icons.icon(Material.ARROW, msg.get("season.menu.previous"), List.of(), false),
                    ev -> render(viewer, seasons, season, categories, cat, entries, p - 1));
        }
        if (p < pages - 1) {
            menu.button(
                    53,
                    Icons.icon(Material.ARROW, msg.get("season.menu.next"), List.of(), false),
                    ev -> render(viewer, seasons, season, categories, cat, entries, p + 1));
        }
        List<Component> seasonHint = List.of(msg.get("season.hof.season_hint"));
        int index = seasons.indexOf(season);
        if (index >= 0 && index + 1 < seasons.size()) {
            int older = seasons.get(index + 1);
            menu.button(
                    47,
                    Icons.icon(
                            Material.CLOCK,
                            msg.get(
                                    "season.hof.prev_season",
                                    Placeholder.unparsed(
                                            "season", SeasonNames.shortName(api, older))),
                            seasonHint,
                            false),
                    ev -> open(viewer, older, categories.indexOf(cat)));
        }
        if (index > 0) {
            int newer = seasons.get(index - 1);
            menu.button(
                    51,
                    Icons.icon(
                            Material.CLOCK,
                            msg.get(
                                    "season.hof.next_season",
                                    Placeholder.unparsed(
                                            "season", SeasonNames.shortName(api, newer))),
                            seasonHint,
                            false),
                    ev -> open(viewer, newer, categories.indexOf(cat)));
        }
        menu.open(viewer);
    }
}
