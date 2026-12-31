package wiki.creeper.harbor.mahjong;

import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executor;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.DecisionButton;
import wiki.creeper.harbor.core.api.DialogHeader;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.mahjong.engine.BotLevel;
import wiki.creeper.harbor.mahjong.engine.Game;
import wiki.creeper.harbor.mahjong.engine.Rules;

/**
 * The room screen between matches (a dialog in place of the inventory lobby of a plain plugin): who
 * sits where, the rules, and buttons. The host starts the match and changes the rules and the bot
 * level; everyone can turn their coach on or off. ESC or "back" returns to the table.
 */
final class RoomDialog {

    /** What a button does; applied by {@link Tables#roomAction}. */
    enum Action {
        START(0),
        LENGTH(Rules.F_SOUTH),
        KUITAN(Rules.F_KUITAN),
        URA(Rules.F_URA),
        IPPATSU(Rules.F_IPPATSU),
        RED(Rules.F_RED),
        ABORTIVE(Rules.F_ABORTIVE),
        NAGASHI(Rules.F_NAGASHI),
        DOUBLE_RON(Rules.F_DOUBLE_RON),
        DOUBLE_YAKUMAN(Rules.F_DOUBLE_YAKUMAN),
        RENHOU(Rules.F_RENHOU),
        WEST(Rules.F_WEST),
        BOTS(0),
        COACH(0),
        BACK(0);

        /** The rule bit this button toggles (0: not a rule). */
        final int flag;

        Action(int flag) {
            this.flag = flag;
        }

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    /** Rule toggles in screen order (the length has its own button). */
    private static final List<Action> TOGGLES =
            List.of(
                    Action.KUITAN,
                    Action.URA,
                    Action.IPPATSU,
                    Action.RED,
                    Action.ABORTIVE,
                    Action.NAGASHI,
                    Action.DOUBLE_RON,
                    Action.DOUBLE_YAKUMAN,
                    Action.RENHOU,
                    Action.WEST);

    private static final ClickCallback.Options ONCE =
            ClickCallback.Options.builder().uses(1).lifetime(Duration.ofMinutes(10)).build();

    private final MessageService msg;
    private final Executor main;

    RoomDialog(MessageService msg, Executor main) {
        this.msg = msg;
        this.main = main;
    }

    void open(Player p, Session s, Consumer<Action> onAction) {
        Table t = s.table;
        boolean host = t.host.equals(s.id) && !t.ranked;
        List<DialogBody> body = new ArrayList<>();
        body.add(DialogBody.plainMessage(header(t), 300));
        for (int seat = 0; seat < 4; seat++) {
            body.add(DialogBody.plainMessage(seatLine(t, seat), 300));
        }
        body.add(DialogBody.plainMessage(rulesLine(t.rules, t.level), 300));
        if (!host && !t.ranked) {
            body.add(DialogBody.plainMessage(msg.get("mahjong.room.wait_host"), 300));
        }
        List<ActionButton> buttons = new ArrayList<>();
        if (host) {
            buttons.add(button(p, "start", Action.START, onAction));
            buttons.add(
                    button(
                            p,
                            t.rules.south() ? "length_south" : "length_east",
                            Action.LENGTH,
                            onAction));
            for (Action rule : TOGGLES) {
                buttons.add(toggle(p, rule.key(), t.rules.has(rule.flag), rule, onAction));
            }
            buttons.add(
                    labeled(
                            p,
                            msg.get(
                                    "mahjong.room.bots",
                                    Placeholder.component("level", level(t.level))),
                            msg.get("mahjong.room.bots_tip"),
                            Action.BOTS,
                            onAction));
        }
        buttons.add(toggle(p, "coach", s.coach, Action.COACH, onAction));
        ActionButton back = button(p, "back", Action.BACK, onAction);
        DialogBase base =
                DialogHeader.builder(msg.get("mahjong.room.title"))
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(body)
                        .build();
        Dialog d =
                Dialog.create(
                        f ->
                                f.empty()
                                        .base(base)
                                        .type(
                                                DialogType.multiAction(buttons)
                                                        .exitAction(back)
                                                        .columns(2)
                                                        .build()));
        s.inRoom = true;
        p.showDialog(d);
    }

    /** Nine terminals on the first draw: ask the player once per turn (bots decide alone). */
    void askNineTerminals(Player p, Session s, java.util.function.BooleanSupplier stillSeated) {
        Game g = s.table.game;
        if (s.inRoom || !g.canNineTerminals(s.seat)) {
            return;
        }
        String key = g.round() + ":" + g.honba() + ":" + g.remaining();
        if (key.equals(s.nineKey)) {
            return;
        }
        s.nineKey = key;
        ask(
                p,
                s,
                msg.get("mahjong.abort.ask_title"),
                msg.get("mahjong.abort.ask_body"),
                msg.get("mahjong.abort.ask_yes"),
                msg.get("mahjong.abort.ask_no"),
                yes -> {
                    if (!stillSeated.getAsBoolean()) {
                        return;
                    }
                    if (yes) {
                        var _ = g.declareNineTerminals(s.seat);
                    }
                    s.inRoom = false;
                    s.reopenIn = 1;
                });
    }

    /** A yes/no question over the table; ESC counts as no. */
    void ask(
            Player p,
            Session s,
            Component title,
            Component body,
            Component yes,
            Component no,
            Consumer<Boolean> answer) {
        ActionButton yesButton =
                labeled(
                        p,
                        DecisionButton.face(yes, 150, true),
                        Component.empty(),
                        Action.START,
                        a -> answer.accept(true));
        ActionButton noButton =
                labeled(
                        p,
                        DecisionButton.face(no, 150, false),
                        Component.empty(),
                        Action.BACK,
                        a -> answer.accept(false));
        DialogBase base =
                DialogHeader.builder(title)
                        .canCloseWithEscape(true)
                        .pause(false)
                        .afterAction(DialogBase.DialogAfterAction.CLOSE)
                        .body(List.of(DialogBody.plainMessage(body, 300)))
                        .build();
        s.inRoom = true;
        p.showDialog(
                Dialog.create(
                        f ->
                                f.empty()
                                        .base(base)
                                        .type(
                                                DialogType.multiAction(List.of(yesButton))
                                                        .exitAction(noButton)
                                                        .build())));
    }

    private Component header(Table t) {
        if (t.ranked) {
            return msg.get("mahjong.room.header_ranked");
        }
        String code = t.code;
        return code == null
                ? msg.get("mahjong.room.header_solo")
                : msg.get("mahjong.room.header_code", Placeholder.unparsed("code", code));
    }

    private Component seatLine(Table t, int seat) {
        Session o = t.seats[seat];
        Component who =
                o != null
                        ? msg.get(
                                t.host.equals(o.id)
                                        ? "mahjong.room.seat_host"
                                        : "mahjong.room.seat_player",
                                Placeholder.unparsed("player", o.name))
                        : msg.get(
                                "mahjong.room.seat_bot",
                                Placeholder.component("level", level(t.level)));
        return msg.get(
                "mahjong.room.seat",
                Placeholder.unparsed("n", Integer.toString(seat + 1)),
                Placeholder.component("who", who));
    }

    Component rulesLine(Rules r, BotLevel bots) {
        var on = Component.text();
        for (Action rule : TOGGLES) {
            if (r.has(rule.flag)) {
                if (!on.children().isEmpty()) {
                    on.append(Component.text(" · "));
                }
                on.append(msg.get("mahjong.room.short." + rule.key()));
            }
        }
        return msg.get(
                "mahjong.room.rules",
                Placeholder.component(
                        "length", msg.get(r.south() ? "mahjong.room.south" : "mahjong.room.east")),
                Placeholder.component("on", on.build()),
                Placeholder.component("level", level(bots)));
    }

    Component level(BotLevel l) {
        return msg.get("mahjong.level." + l.name().toLowerCase(java.util.Locale.ROOT));
    }

    private Component onOff(boolean on) {
        return msg.get(on ? "mahjong.room.on" : "mahjong.room.off");
    }

    private ActionButton toggle(
            Player p, String key, boolean on, Action action, Consumer<Action> onAction) {
        return labeled(
                p,
                msg.get("mahjong.room." + key, Placeholder.component("state", onOff(on))),
                msg.get("mahjong.room." + key + "_tip"),
                action,
                onAction);
    }

    private ActionButton button(Player p, String key, Action action, Consumer<Action> onAction) {
        return labeled(
                p,
                msg.get("mahjong.room." + key),
                msg.get("mahjong.room." + key + "_tip"),
                action,
                onAction);
    }

    private ActionButton labeled(
            Player p, Component label, Component tip, Action action, Consumer<Action> onAction) {
        return ActionButton.builder(label)
                .tooltip(tip)
                .width(150)
                .action(
                        DialogAction.customClick(
                                (response, audience) ->
                                        main.execute(
                                                () -> {
                                                    if (p.isOnline()) {
                                                        onAction.accept(action);
                                                    }
                                                }),
                                ONCE))
                .build();
    }
}
