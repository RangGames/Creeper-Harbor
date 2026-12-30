package wiki.creeper.harbor.season.ui;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.BareScreen;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.season.hof.RecordLabels;
import wiki.creeper.harbor.season.ranking.HarborRanks;
import wiki.creeper.harbor.season.ranking.HarborRanks.Board;
import wiki.creeper.harbor.season.ranking.HarborRanks.Kind;
import wiki.creeper.harbor.season.ranking.HarborRanks.Row;

/** The approved harbor panel. The three podium slots stay fixed across pages. */
public final class HarborRankMenu {
    private static final String PREFIX = "season.harbor_rank.";
    static final List<Kind> ORDER =
            List.of(
                    Kind.LEVEL,
                    Kind.CODEX,
                    Kind.AQUARIUM,
                    Kind.INCOME,
                    Kind.LIKES,
                    Kind.VISITS,
                    Kind.HEARTS,
                    Kind.CLEANUP);
    private final HarborApi api;
    private final HarborRanks ranks;
    private final Tasks tasks;

    public HarborRankMenu(HarborApi api, HarborRanks ranks, Tasks tasks) {
        this.api = api;
        this.ranks = ranks;
        this.tasks = tasks;
    }

    private static final class Panel extends Menu implements BareScreen {
        Panel(String glyphs) {
            super(
                    Component.text(glyphs, NamedTextColor.WHITE)
                            .font(Key.key("harbor:ranking"))
                            .shadowColor(ShadowColor.none()),
                    6);
            guide(GuideTopic.RANKINGS);
        }

        void hit(Player player, int slot, Component label, List<Component> lore, Runnable action) {
            ItemStack item = Icons.icon(Material.PAPER, label, lore, false);
            item.setData(DataComponentTypes.ITEM_MODEL, Key.key("harbor:ui/blank"));
            button(slot, item, e -> afterClick(player, action));
        }
    }

    private Component label(String key) {
        return api.messages().get(PREFIX + key);
    }

    private String plain(String key) {
        return plain(label(key));
    }

    private static String plain(Component text) {
        return PlainTextComponentSerializer.plainText().serialize(text);
    }

    static int tile(int index) {
        return 1 + 2 * (index % 4) + 18 * (index / 4);
    }

    public void home(Player p, boolean all) {
        int start = all ? 4 : 0;
        Panel menu = new Panel(pair(start) + pair(start + 2));
        for (int i = 0; i < ORDER.size(); i++) {
            Kind kind = ORDER.get(i);
            Component name =
                    api.messages()
                            .get(
                                    PREFIX + "board",
                                    unparsed("name", plain(kind.key())),
                                    unparsed("period", plain(all ? "lifetime" : "season")));
            Runnable action = () -> load(p, menu, kind, all);
            List<Component> lore = List.of(label("rules." + kind.key()));
            menu.hit(p, tile(i), name, lore, action);
            menu.hit(p, tile(i) + 9, name, lore, action);
        }
        for (int j = -1; j <= 1; j++) {
            menu.hit(p, 47 + j, label("season"), List.of(), () -> home(p, false));
            menu.hit(p, 51 + j, label("lifetime"), List.of(), () -> home(p, true));
        }
        RankingMenu.leagueButton(api, p, menu);
        menu.open(p);
    }

    private void load(Player p, Panel menu, Kind kind, boolean all) {
        var _ =
                ranks.board(kind, all)
                        .whenCompleteAsync(
                                (board, error) -> {
                                    if (!menu.showing(p)) return;
                                    if (error != null) {
                                        api.messages().send(p, PREFIX + "failure");
                                        return;
                                    }
                                    show(p, board, all, 0);
                                },
                                tasks.main());
    }

    static int pages(int size) {
        return Math.max(1, (Math.min(100, size) - 3 + 9) / 10);
    }

    static int pageFor(int rank) {
        return rank <= 3 || rank > 100 ? 0 : (rank - 4) / 10;
    }

    static int slot(int rank) {
        return switch (rank) {
            case 1 -> 4;
            case 2 -> 2;
            case 3 -> 6;
            default -> 20 + (rank - 4) % 5 + 9 * ((rank - 4) % 10 / 5);
        };
    }

    private void show(Player p, Board board, boolean all, int page) {
        List<Row> rows = board.rows();
        int pages = pages(rows.size());
        int mine = board.rank(p.getUniqueId());
        int body = all ? 12 : 8;
        Panel menu =
                new Panel(
                        pair(16 + 2 * ORDER.indexOf(board.kind()))
                                + pair(body)
                                + pair(body + 2)
                                + pageText((page + 1) + "/" + pages)
                                + badges(page, rows.size())
                                + stats(summary(board, mine)));
        for (int i = 0; i < Math.min(3, rows.size()); i++) head(menu, board, i);
        for (int i = 3 + page * 10; i < Math.min(Math.min(100, rows.size()), 13 + page * 10); i++)
            head(menu, board, i);
        if (page > 0)
            menu.hit(
                    p,
                    45,
                    api.messages().get("season.menu.previous"),
                    List.of(),
                    () -> show(p, board, all, page - 1));
        if (page + 1 < pages)
            menu.hit(
                    p,
                    53,
                    api.messages().get("season.menu.next"),
                    List.of(),
                    () -> show(p, board, all, page + 1));
        Component own = mine == 0 ? label("none") : entry(board, mine - 1);
        for (int j = -1; j <= 1; j++) {
            menu.hit(
                    p,
                    47 + j,
                    label("mine"),
                    List.of(own),
                    () -> {
                        if (mine > 0 && mine <= 100) show(p, board, all, pageFor(mine));
                        else p.sendMessage(own);
                    });
            menu.hit(p, 51 + j, label("back"), List.of(), () -> home(p, all));
        }
        menu.open(p);
    }

    private Component entry(Board board, int i) {
        Row row = board.rows().get(i);
        return api.messages()
                .get(
                        "season.ranking.entry",
                        unparsed("rank", Integer.toString(i + 1)),
                        unparsed(
                                "player",
                                RecordLabels.player(api.messages(), row.id(), row.name())))
                .append(Component.space())
                .append(value(board, row));
    }

    private Component value(Board board, Row row) {
        String value = board.value(row.score());
        if (board.kind() == Kind.LEVEL) value += " · " + row.exp() + " EXP";
        if (board.kind() == Kind.CODEX) value += " (" + row.score() + "/" + board.species() + ")";
        return api.messages().get("season.ranking.value", unparsed("value", value));
    }

    private void head(Panel menu, Board board, int i) {
        Row row = board.rows().get(i);
        Component name =
                api.messages()
                        .get(
                                "season.ranking.entry",
                                unparsed("rank", Integer.toString(i + 1)),
                                unparsed(
                                        "player",
                                        RecordLabels.player(api.messages(), row.id(), row.name())));
        ItemStack head = Icons.head(row.id(), name, List.of(value(board, row)));
        if (i >= 3) head.setData(DataComponentTypes.ITEM_MODEL, Key.key("harbor:ui/rank_head"));
        menu.button(slot(i + 1), head, null);
    }

    private String summary(Board board, int rank) {
        if (board.rows().isEmpty()) return plain("empty");
        if (rank == 0) return plain("none");
        if (rank == 1) return plain("first");
        Row before = board.rows().get(rank - 2), me = board.rows().get(rank - 1);
        long diff = before.score() - me.score();
        String gap = board.value(diff);
        boolean tied = diff == 0;
        if (tied && board.kind() == Kind.LEVEL && before.exp() > me.exp()) {
            gap = (before.exp() - me.exp()) + " 경험치";
            tied = false;
        }
        if (board.kind() == Kind.CODEX) gap = diff + "종";
        return plain(
                api.messages()
                        .get(
                                PREFIX + (tied ? "tie" : "gap"),
                                unparsed("rank", "" + rank),
                                unparsed("prev", "" + (rank - 1)),
                                unparsed("gap", gap)));
    }

    // Title origin is (17,43) in the 197x255 frame. Both glyphs have one pixel of advance padding.
    static char move(int pixels) {
        return (char) (0xe800 + pixels);
    }

    static String pair(int id) {
        return "" + move(-17) + (char) (0xe000 + id) + move(-1) + (char) (0xe001 + id) + move(-181);
    }

    static String badges(int page, int size) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < 10; i++) {
            int rank = page * 10 + 4 + i;
            if (rank > Math.min(100, size)) break;
            int left = 35 + i % 5 * 18;
            out.append(move(left))
                    .append((char) (0xe200 + 100 * (i / 5) + rank - 1))
                    .append(move(-left - 11));
        }
        return out.toString();
    }

    static String pageText(String text) {
        StringBuilder out = new StringBuilder();
        int left = 148 - 2 * text.length();
        out.append(move(left));
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            out.append((char) (0xe500 + (ch == '/' ? 10 : ch - '0')));
        }
        return out.append(move(-left - 4 * text.length())).toString();
    }

    static String stats(String text) {
        int width = 0;
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch == ' ') {
                width += 2;
                out.append(move(2));
            } else {
                width += (ch < 128 && ch != '%') || ch == '·' ? 4 : 7;
                out.append(ch);
            }
        }
        int left = 80 - width / 2;
        return "" + move(left) + out + move(-left - width);
    }
}
