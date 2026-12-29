package wiki.creeper.harbor.quest.ui;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.content.QuestType;
import wiki.creeper.harbor.quest.data.BoardState;
import wiki.creeper.harbor.quest.service.QuestEngine;
import wiki.creeper.harbor.quest.service.QuestServices;

/**
 * Fishermen's guild board screens (daily and weekly request lists) used by {@link QuestDialogs}.
 */
final class BoardDialogs {

    private final HarborApi api;
    private final QuestServices q;
    private final QuestDialogs dialogs;

    BoardDialogs(HarborApi api, QuestServices q, QuestDialogs dialogs) {
        this.api = api;
        this.q = q;
        this.dialogs = dialogs;
    }

    private MessageService msg() {
        return api.messages();
    }

    private QuestEngine engine() {
        return q.engine();
    }

    /** Board home screen: daily and weekly. */
    void boardRoot(Player player) {
        HarborPlayer hp = api.players().get(player);
        List<Dialogs.Choice> choices =
                List.of(
                        new Dialogs.Choice(
                                msg().get(
                                                "quest.board.daily",
                                                Placeholder.unparsed(
                                                        "left",
                                                        String.valueOf(
                                                                q.remainingPicks(
                                                                        hp, QuestType.DAILY)))),
                                Component.empty()),
                        new Dialogs.Choice(
                                msg().get(
                                                "quest.board.weekly",
                                                Placeholder.unparsed(
                                                        "left",
                                                        String.valueOf(
                                                                q.remainingPicks(
                                                                        hp, QuestType.WEEKLY)))),
                                Component.empty()));
        ChoiceMenu.show(
                api,
                ChoiceMenu.Theme.BOARD,
                player,
                msg().get("quest.board.title"),
                List.of(msg().get("quest.board.body")),
                choices,
                i -> board(player, i == 0 ? QuestType.DAILY : QuestType.WEEKLY));
    }

    /** Board candidates (drawn on the first open after a reset). */
    void board(Player player, QuestType kind) {
        var _ =
                q.ensureBoard(player, kind)
                        .whenComplete(
                                (board, error) -> {
                                    if (error != null || board == null) {
                                        msg().send(player, "quest.error.save");
                                        return;
                                    }
                                    showBoard(player, board);
                                });
    }

    private void showBoard(Player player, BoardState board) {
        HarborPlayer hp = api.players().get(player);
        List<QuestDef> offers = new ArrayList<>();
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (var id : board.offers()) {
            var definition = engine().def(id);
            if (definition.isEmpty()) continue;
            QuestDef def = definition.get();
            offers.add(def);
            QuestState state = engine().avail(hp, def).state();
            boolean taken = state == QuestState.AVAILABLE && !q.board().canChoose(hp, def);
            var display = QuestDisplay.capture(api, q, player, def, state);
            String key =
                    switch (display.state()) {
                        case ACTIVE, COMPLETING -> "quest.board.offer_active";
                        case READY -> "quest.read.board_ready";
                        case COMPLETED -> "quest.board.offer_done";
                        case AVAILABLE -> taken ? "quest.board.offer_locked" : "quest.board.offer";
                        default -> "quest.board.offer_locked";
                    };
            var lines = new ArrayList<Component>();
            if (taken) lines.add(msg().get("quest.board.no_pick"));
            if (state.open() || state == QuestState.AVAILABLE || state == QuestState.COMPLETED)
                lines.addAll(QuestRewards.rows(msg(), display.rewards()));
            choices.add(
                    new Dialogs.Choice(
                            msg().get(key, Placeholder.unparsed("name", def.name())),
                            Component.join(JoinConfiguration.newlines(), lines)));
        }
        if (offers.isEmpty()) {
            msg().send(player, "quest.board.empty");
            return;
        }
        ChoiceMenu.show(
                api,
                switch (board.kind()) {
                    case WEEKLY -> ChoiceMenu.Theme.WEEKLY;
                    case COLLECT -> ChoiceMenu.Theme.COLLECT;
                    default -> ChoiceMenu.Theme.DAILY;
                },
                player,
                msg().get("quest.board.title_" + board.kind().key()),
                List.of(
                        msg().get(
                                        "quest.board.pick",
                                        Placeholder.unparsed(
                                                "left",
                                                String.valueOf(
                                                        q.remainingPicks(hp, board.kind()))))),
                choices,
                i -> {
                    QuestDef def = offers.get(i);
                    if (!player.isOnline()
                            || player.isDead()
                            || api.players().frozen(player.getUniqueId())) return;
                    if (engine().def(def.id()).filter(def::equals).isEmpty()
                            || !board.current(q.board().cycle(board.kind()))) {
                        board(player, board.kind());
                        return;
                    }
                    var current = api.players().get(player);
                    var availability = engine().avail(current, def);
                    var state = availability.state();
                    if (state.open() || state == QuestState.COMPLETED) {
                        dialogs.info(
                                player,
                                def,
                                state == QuestState.COMPLETED,
                                () -> board(player, board.kind()));
                    } else if (state == QuestState.AVAILABLE) {
                        if (q.board().canChoose(current, def)) dialogs.offer(player, def);
                        else msg().send(player, "quest.board.no_pick");
                    } else {
                        engine().explainLocked(player, def, availability);
                    }
                });
    }
}
