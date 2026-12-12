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
                        choice("records"));
        api.dialogs()
                .choose(
                        p,
                        msg.get("mahjong.title"),
                        List.of(msg.get("mahjong.menu.body")),
                        choices,
                        3,
                        120,
                        i -> {
                            switch (i) {
                                case 0 -> tables.solo(p, BotLevel.EASY);
                                case 1 -> tables.solo(p, BotLevel.NORMAL);
                                case 2 -> tables.solo(p, BotLevel.HARD);
                                case 3 -> tables.create(p, BotLevel.NORMAL);
                                case 4 -> askCode(p);
                                default -> showRecords(p);
                            }
                        });
    }

    private Dialogs.Choice choice(String key) {
        return new Dialogs.Choice(
                msg.get("mahjong.menu." + key), msg.get("mahjong.menu." + key + "_tip"));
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

    void showRecords(Player p) {
        var _ =
                tables.records()
                        .load(p.getUniqueId())
                        .whenCompleteAsync(
                                (lines, err) -> {
                                    if (!p.isOnline()) {
                                        return;
                                    }
                                    if (err != null || lines == null) {
                                        msg.send(p, "mahjong.records.failed");
                                        return;
                                    }
                                    List<Component> body = new ArrayList<>();
                                    for (String mode : List.of("easy", "normal", "hard", "room")) {
                                        for (Records.Line l : lines) {
                                            if (l.mode().equals(mode) && l.games() > 0) {
                                                body.add(line(l));
                                            }
                                        }
                                    }
                                    if (body.isEmpty()) {
                                        body.add(msg.get("mahjong.records.none"));
                                    }
                                    api.dialogs().notice(p, msg.get("mahjong.records.title"), body);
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
