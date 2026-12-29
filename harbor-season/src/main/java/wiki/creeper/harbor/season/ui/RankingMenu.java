package wiki.creeper.harbor.season.ui;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.season.api.League;
import wiki.creeper.harbor.season.api.RankEntry;
import wiki.creeper.harbor.season.api.RankingBoard;
import wiki.creeper.harbor.season.api.RankingService;
import wiki.creeper.harbor.season.content.RankingBoardDef;
import wiki.creeper.harbor.season.hof.RecordLabels;

/**
 * Ranking screen (/랭킹, docs 20 11.5). Reads only the cache, so there is no DB access. The page is
 * in the title.
 *
 * <pre>
 * Top row:    [prev board] . . [league tabs, centred; open one glints with "▶"] . . [next board]
 * Rows 1-4:   ranks (head icons) in 7 columns with a margin on both sides
 * Bottom row: [prev page] . . [my rank] . [computed at] . . [next page]
 * </pre>
 */
public final class RankingMenu {

    private static final int COLUMNS = 7;
    private static final int PER_PAGE = 4 * COLUMNS;

    /** League tabs in the top row by number of leagues (1-4), centred. */
    private static final int[][] LEAGUE_SLOTS = {{4}, {3, 5}, {3, 4, 5}, {1, 3, 5, 7}};

    private final HarborRankMenu harbor;

    public void home(Player player) {
        harbor.home(player, false);
    }

    private final HarborApi api;
    private final RankingService rankings;

    public RankingMenu(HarborApi api, RankingService rankings, HarborRankMenu harbor) {
        this.harbor = harbor;
        this.api = api;
        this.rankings = rankings;
    }

    public void open(Player viewer, String boardId, League league, int page) {
        MessageService msg = api.messages();
        List<RankingBoardDef> boards = rankings.boards();
        if (boards.isEmpty()) {
            msg.send(viewer, "season.ranking.no_boards");
            return;
        }
        int index = 0;
        for (int i = 0; i < boards.size(); i++) {
            if (boards.get(i).id().equals(boardId)) {
                index = i;
            }
        }
        RankingBoardDef def = boards.get(index);
        League shown = def.leagues().contains(league) ? league : def.defaultLeague();
        RankingBoard board = rankings.board(def.id(), shown);
        List<RankEntry> entries = board.entries();
        int pages = Math.max(1, (entries.size() + PER_PAGE - 1) / PER_PAGE);
        int p = Math.clamp(page, 0, pages - 1);

        Menu menu =
                new Menu(
                        msg.get(
                                "season.ranking.title",
                                Placeholder.parsed("board", def.name()),
                                Placeholder.component("league", leagueName(shown)),
                                Placeholder.unparsed("page", String.valueOf(p + 1)),
                                Placeholder.unparsed("pages", String.valueOf(pages))),
                        6);
        menu.band(0).band(5);
        for (int i = 0; i < PER_PAGE && p * PER_PAGE + i < entries.size(); i++) {
            RankEntry e = entries.get(p * PER_PAGE + i);
            menu.button(
                    wiki.creeper.harbor.core.gui.MenuGrid.slot(
                            i, entries.size() - p * PER_PAGE, 1, 4, COLUMNS),
                    entryIcon(def, e),
                    null);
        }

        // Top row: board switches at the ends, league tabs in the middle
        int boardIndex = index;
        if (boards.size() > 1) {
            RankingBoardDef prev = boards.get((boardIndex - 1 + boards.size()) % boards.size());
            RankingBoardDef next = boards.get((boardIndex + 1) % boards.size());
            List<Component> boardHint = List.of(msg.get("season.ranking.board_hint"));
            menu.button(
                    0,
                    Icons.model(
                            Icons.icon(
                                    Material.ARROW,
                                    msg.get(
                                            "season.ranking.prev_board",
                                            Placeholder.parsed("board", prev.name())),
                                    boardHint,
                                    false),
                            prev.icon()),
                    ev -> open(viewer, prev.id(), prev.defaultLeague(), 0));
            menu.button(
                    8,
                    Icons.model(
                            Icons.icon(
                                    Material.ARROW,
                                    msg.get(
                                            "season.ranking.next_board",
                                            Placeholder.parsed("board", next.name())),
                                    boardHint,
                                    false),
                            next.icon()),
                    ev -> open(viewer, next.id(), next.defaultLeague(), 0));
        }
        List<League> leagues = def.leagues();
        int[] leagueSlots = LEAGUE_SLOTS[Math.clamp(leagues.size(), 1, 4) - 1];
        for (int i = 0; i < leagues.size() && i < leagueSlots.length; i++) {
            League target = leagues.get(i);
            boolean selected = target == shown;
            menu.selected(leagueSlots[i], selected);
            menu.button(
                    leagueSlots[i],
                    Icons.icon(
                            target == League.ALL
                                    ? Material.NAUTILUS_SHELL
                                    : Material.PRISMARINE_SHARD,
                            msg.get(
                                    selected ? "season.ranking.tab_selected" : "season.ranking.tab",
                                    Placeholder.component("name", leagueName(target))),
                            selected ? List.of() : List.of(msg.get("season.ranking.league_hint")),
                            selected),
                    selected ? null : ev -> open(viewer, def.id(), target, 0));
        }

        // Bottom row: paging at the ends, my rank and the computed time in the middle
        int nav = 45;
        if (p > 0) {
            menu.button(
                    nav,
                    Icons.icon(Material.ARROW, msg.get("season.menu.previous"), List.of(), false),
                    ev -> open(viewer, def.id(), shown, p - 1));
        }
        if (p < pages - 1) {
            menu.button(
                    nav + 8,
                    Icons.icon(Material.ARROW, msg.get("season.menu.next"), List.of(), false),
                    ev -> open(viewer, def.id(), shown, p + 1));
        }
        Optional<RankEntry> mine = rankings.rankOf(viewer.getUniqueId(), def.id(), shown);
        Component missing =
                msg.get(
                        "season.ranking.mine_none",
                        Placeholder.unparsed("size", String.valueOf(def.size())));
        if ("season_league".equals(def.source())) {
            var me = rankings.standing(viewer.getUniqueId());
            if (shown != League.ALL && shown != me.division()) {
                missing =
                        Component.text("내 리그 · " + me.division().label + " (" + me.points() + "점)");
            } else if (me.rank() == 0) {
                missing = Component.text("공식 대회 첫 득점 후 순위가 표시됩니다");
            } else if (shown == League.ALL) {
                missing = Component.text("내 순위 " + me.rank() + "위 (" + me.points() + "점)");
            }
        }
        menu.button(
                nav + 3,
                Icons.head(
                        viewer.getUniqueId(),
                        mine.map(
                                        e ->
                                                msg.get(
                                                        "season.ranking.mine",
                                                        Placeholder.unparsed(
                                                                "rank", String.valueOf(e.rank())),
                                                        Placeholder.unparsed(
                                                                "value",
                                                                Formats.rankValue(
                                                                        def.source(), e))))
                                .orElse(missing),
                        List.of()),
                null);
        menu.button(
                nav + 5,
                Icons.icon(
                        Material.CLOCK,
                        msg.get(
                                "season.ranking.updated",
                                Placeholder.unparsed(
                                        "time",
                                        Formats.date(board.computedAt(), api.infra().zone()))),
                        List.of(
                                msg.get(
                                        "season.ranking.refresh_hint",
                                        Placeholder.unparsed(
                                                "minutes", String.valueOf(def.refreshMinutes())))),
                        false),
                null);
        leagueButton(api, viewer, menu);
        menu.open(viewer);
    }

    static void leagueButton(HarborApi api, Player viewer, Menu menu) {
        if (!viewer.hasPermission("harbor.season")) return;
        menu.button(
                49,
                Icons.icon(
                        Material.FISHING_ROD,
                        api.messages().get("season.dialog.league"),
                        List.of(api.messages().get("season.dialog.league_hint")),
                        false),
                event ->
                        menu.afterClick(
                                viewer,
                                () -> {
                                    if (!viewer.hasPermission("harbor.season")
                                            || api.players().frozen(viewer.getUniqueId())) return;
                                    viewer.closeInventory();
                                    viewer.performCommand("리그");
                                }));
    }

    private ItemStack entryIcon(RankingBoardDef def, RankEntry e) {
        MessageService msg = api.messages();
        List<Component> lore = new ArrayList<>();
        lore.add(
                msg.get(
                        "season.ranking.value",
                        Placeholder.unparsed("value", Formats.rankValue(def.source(), e))));
        if (e.members() > 1) {
            lore.add(
                    msg.get(
                            "season.ranking.party",
                            Placeholder.unparsed("count", String.valueOf(e.members() - 1))));
        }
        if (!e.achievedAt().equals(Instant.EPOCH)) {
            lore.add(
                    msg.get(
                            "season.ranking.date",
                            Placeholder.unparsed(
                                    "date", Formats.date(e.achievedAt(), api.infra().zone()))));
        }
        return Icons.head(
                e.uuid(),
                msg.get(
                        "season.ranking.entry",
                        Placeholder.unparsed("rank", String.valueOf(e.rank())),
                        Placeholder.unparsed(
                                "player", RecordLabels.player(api.messages(), e.uuid(), e.name()))),
                lore);
    }

    Component leagueName(League league) {
        return api.messages().get("season.league." + league.key());
    }
}
