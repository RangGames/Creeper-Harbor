package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.Dialogs;

/** Bind a management dialog to the selected crew member, their tenure and both grades. */
record FleetManagement(
        UUID fleet,
        UUID member,
        int officer,
        int grade,
        long since,
        boolean closing,
        long officerSince) {
    static boolean interactive(String cmd, String detail) {
        return detail.isEmpty() && Set.of("위임", "추방", "직책").contains(cmd);
    }

    static FleetManagement load(Connection c, UUID actor, UUID target, boolean lock)
            throws SQLException {
        var me = get(c, actor, lock);
        if (me == null || me.rank() < 3 || actor.equals(target))
            throw new Denied(FleetText.text("manage"));
        try (var q =
                        prepare(
                                c,
                                "SELECT grade,joined_at FROM social_crew WHERE fleet=? AND uuid=?"
                                        + (lock ? " FOR UPDATE" : ""),
                                me.id(),
                                target);
                var row = q.executeQuery()) {
            if (!row.next() || !canManage(me.rank(), row.getInt(1)))
                throw new Denied(FleetText.text("manage"));
            return new FleetManagement(
                    me.id(),
                    target,
                    me.rank(),
                    row.getInt(1),
                    row.getTimestamp(2).getTime(),
                    me.closing() != 0,
                    me.since());
        }
    }

    void verify(Connection c, Action a) throws SQLException {
        if (!member.equals(a.target()) || !equals(load(c, a.who(), member, true)))
            throw new Denied(FleetText.text("member_changed"));
    }

    List<String> grades() {
        return RANKS.subList(0, officer).stream()
                .filter(rank -> !rank.equals(RANKS.get(grade)))
                .toList();
    }

    void open(
            Dialogs dialogs,
            Player p,
            String cmd,
            String name,
            Consumer<String> done,
            Runnable back) {
        var title = FleetText.line("member_title", name, RANKS.get(grade));
        var cancel = FleetText.line("dialog_cancel");
        switch (cmd) {
            case "직책" -> {
                var options = grades();
                var choices = new ArrayList<Dialogs.Choice>();
                for (String option : options)
                    choices.add(
                            new Dialogs.Choice(
                                    Component.text(option),
                                    FleetText.line("set_grade", name, option)));
                choices.add(new Dialogs.Choice(cancel, Component.empty()));
                dialogs.choose(
                        p,
                        title,
                        List.of(FleetText.line("select_grade", name)),
                        choices,
                        1,
                        i -> {
                            if (i >= 0 && i < options.size()) done.accept(options.get(i));
                            else if (i == options.size()) back.run();
                        });
            }
            case "위임" -> {
                if (officer != 4 || closing) {
                    p.sendMessage(FleetText.line("transfer_denied"));
                    return;
                }
                dialogs.confirm(
                        p,
                        title,
                        List.of(FleetText.line("handoff", name)),
                        FleetText.line("handoff_yes"),
                        cancel,
                        ok -> {
                            if (ok) done.accept("확인");
                            else back.run();
                        });
            }
            case "추방" ->
                    dialogs.input(
                            p,
                            title,
                            List.of(FleetText.line("kick_note", name)),
                            FleetText.line("kick_reason"),
                            "",
                            80,
                            false,
                            FleetText.line("review"),
                            cancel,
                            value -> {
                                String reason = value.strip();
                                if (reason.isEmpty()
                                        || reason.length() > 80
                                        || reason.chars().anyMatch(Character::isISOControl)) {
                                    dialogs.notice(
                                            p,
                                            title,
                                            List.of(FleetText.line("reason", name)),
                                            FleetText.line("ui_return"),
                                            back);
                                    return;
                                }
                                dialogs.confirm(
                                        p,
                                        title,
                                        List.of(FleetText.line("kick_review", name, reason)),
                                        FleetText.line("kick_yes"),
                                        cancel,
                                        ok -> {
                                            if (ok) done.accept(reason);
                                            else back.run();
                                        });
                            },
                            back);
            default -> throw new IllegalArgumentException(cmd);
        }
    }
}
