package wiki.creeper.harbor.mahjong;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Executor;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.mahjong.engine.BotLevel;

/** The start menu of /마작 and the records screen. */
final class MahjongMenu {

    private final HarborApi api;
    private final MessageService msg;
    private final Tables tables;
    private final Executor main;

    MahjongMenu(HarborApi api, Tables tables, Executor main) {
        this.api = api;
        this.msg = api.messages();
        this.tables = tables;
        this.main = main;
    }

    void open(Player p) {
        if (tables.session(p.getUniqueId()) != null) {
            msg.send(p, "mahjong.already");
            return;
        }
        List<Dialogs.Choice> choices =
                List.of(
                        choice("easy"),
                        choice("normal"),
                        choice("hard"),
                        choice("create"),
                        choice("join"),
                        rankedChoice(p),
                        choice("records"),
                        choice("top"));
        ChoiceMenu.show(
                api,
                ChoiceMenu.Theme.MAHJONG,
                p,
                msg.get("mahjong.title"),
                List.of(msg.get("mahjong.menu.body")),
                choices,
                i -> {
                    switch (i) {
                        case 0 -> tables.solo(p, BotLevel.EASY);
                        case 1 -> tables.solo(p, BotLevel.NORMAL);
                        case 2 -> tables.solo(p, BotLevel.HARD);
                        case 3 -> tables.create(p, BotLevel.NORMAL);
                        case 4 -> askCode(p);
                        case 5 -> tables.ranked().toggle(p);
                        case 6 -> showRecords(p);
                        default -> showTop(p);
                    }
                });
    }

    private Dialogs.Choice choice(String key) {
        return new Dialogs.Choice(
                msg.get("mahjong.menu." + key), msg.get("mahjong.menu." + key + "_tip"));
    }

    private Dialogs.Choice rankedChoice(Player p) {
        return tables.ranked().queued(p.getUniqueId())
                ? new Dialogs.Choice(
                        msg.get("mahjong.menu.ranked_cancel"), msg.get("mahjong.menu.ranked_tip"))
                : choice("ranked");
    }

    /** Top ten ranked players. */
    void showTop(Player p) {
        var _ =
                tables.records()
                        .top(10)
                        .whenCompleteAsync(
                                (list, err) -> {
                                    if (!p.isOnline()) {
                                        return;
                                    }
                                    if (err != null || list == null) {
                                        msg.send(p, "mahjong.records.failed");
                                        return;
                                    }
                                    List<Component> body = new ArrayList<>();
                                    int n = 1;
                                    for (Records.Rank r : list) {
                                        body.add(rankLine("mahjong.rank.top_line", n++, r));
                                    }
                                    if (body.isEmpty()) {
                                        body.add(msg.get("mahjong.rank.none"));
                                    }
                                    ChoiceMenu.records(
                                            api,
                                            ChoiceMenu.Theme.SCORES,
                                            p,
                                            msg.get("mahjong.rank.top_title"),
                                            body);
                                },
                                main);
    }

    private Component rankLine(String key, int n, Records.Rank r) {
        int[] pl = r.places();
        return msg.get(
                key,
                Placeholder.unparsed("n", Integer.toString(n)),
                Placeholder.unparsed("player", r.name()),
                Placeholder.unparsed("rating", Ranked.points(r.rating())),
                Placeholder.component("tier", tables.ranked().tier(r.rating())),
                Placeholder.unparsed("games", Integer.toString(r.games())),
                Placeholder.unparsed("firsts", Integer.toString(pl[0])),
                Placeholder.unparsed("seconds", Integer.toString(pl[1])),
                Placeholder.unparsed("thirds", Integer.toString(pl[2])),
                Placeholder.unparsed("fourths", Integer.toString(pl[3])));
    }

    private void askCode(Player p) {
        api.dialogs()
                .input(
                        p,
                        msg.get("mahjong.title"),
                        List.of(msg.get("mahjong.menu.join_tip")),
                        msg.get("mahjong.menu.join_label"),
                        "",
                        4,
                        false,
                        msg.get("mahjong.menu.join_ok"),
                        msg.get("mahjong.menu.join_cancel"),
                        code -> tables.join(p, code));
    }

    private record Both(List<Records.Line> lines, List<Records.Rank> rank) {}

    void showRecords(Player p) {
        var _ =
                tables.records()
                        .load(p.getUniqueId())
                        .thenCombine(tables.records().rank(p.getUniqueId()), Both::new)
                        .whenCompleteAsync(
                                (pair, err) -> {
                                    if (!p.isOnline()) {
                                        return;
                                    }
                                    if (err != null || pair == null) {
                                        msg.send(p, "mahjong.records.failed");
                                        return;
                                    }
                                    List<Records.Line> lines = pair.lines();
                                    List<Records.Rank> rank = pair.rank();
                                    List<Component> body = new ArrayList<>();
                                    for (Records.Rank r : rank) {
                                        body.add(rankLine("mahjong.rank.mine", 0, r));
                                    }
                                    for (String mode :
                                            List.of("rank", "easy", "normal", "hard", "room")) {
                                        for (Records.Line l : lines) {
                                            if (l.mode().equals(mode) && l.games() > 0) {
                                                body.add(line(l));
                                            }
                                        }
                                    }
                                    if (body.isEmpty()) {
                                        body.add(msg.get("mahjong.records.none"));
                                    }
                                    ChoiceMenu.records(
                                            api,
                                            ChoiceMenu.Theme.HISTORY,
                                            p,
                                            msg.get("mahjong.records.title"),
                                            body);
                                },
                                main);
    }

    private Component line(Records.Line l) {
        return msg.get(
                "mahjong.records.line",
                Placeholder.component("mode", msg.get("mahjong.records.mode." + l.mode())),
                Placeholder.unparsed("games", Integer.toString(l.games())),
                Placeholder.unparsed("firsts", Integer.toString(l.firsts())),
                Placeholder.unparsed(
                        "avg",
                        String.format(Locale.ROOT, "%.2f", (double) l.rankSum() / l.games())),
                Placeholder.unparsed("best", Integer.toString(l.best())));
    }
}
