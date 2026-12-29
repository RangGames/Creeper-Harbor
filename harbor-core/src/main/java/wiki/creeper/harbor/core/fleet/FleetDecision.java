package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetStore.*;
import static wiki.creeper.harbor.core.fleet.FleetText.*;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.List;
import java.util.function.BooleanSupplier;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.*;

/** A dialog's return route and the facts that must still hold inside its write transaction. */
record FleetDecision(String back, Check check, BooleanSupplier current) {
    @FunctionalInterface
    interface Check {
        void verify(Connection connection, Action action) throws SQLException;
    }

    FleetDecision(String back) {
        this(back, (connection, action) -> {});
    }

    FleetDecision(String back, Check check) {
        this(back, check, () -> true);
    }

    FleetDecision reserve(Player p) {
        return new FleetDecision(back, check, Harbor.api().dialogs().reserve(p));
    }

    static boolean matches(Crew shown, Crew current) {
        return current.id().equals(shown.id())
                && current.rank() == shown.rank()
                && current.since() == shown.since()
                && current.closing() == shown.closing();
    }

    private static boolean unchanged(String cmd, Crew shown, Crew current) {
        return switch (cmd) {
            case "모집" -> shown.policy().equals(current.policy());
            case "공개" -> shown.visitors() == current.visitors();
            case "소개" -> shown.intro().equals(current.intro());
            case "공지" -> shown.notice().equals(current.notice());
            default -> true;
        };
    }

    static FleetDecision member(String back, Crew shown) {
        return new FleetDecision(
                back,
                (c, a) -> {
                    Crew current = get(c, a.who(), true);
                    if (current == null || !matches(shown, current))
                        throw new Denied(text("member_changed"));
                    require(unchanged(a.cmd(), shown, current), text("ui_settings_changed"));
                });
    }

    static boolean available(Player p) {
        return p.isOnline()
                && p.hasPermission("harbor.social")
                && !Harbor.api().players().frozen(p.getUniqueId());
    }

    static void open(Player p, String command) {
        if (available(p)) p.performCommand(command.isEmpty() ? "선단" : "선단 " + command);
    }

    static DialogMenu menu(Player p) {
        return new DialogMenu(Harbor.api(), p, "harbor.social");
    }

    static void link(DialogMenu menu, Player p, String label, String command) {
        menu.add(line(label), () -> open(p, command));
    }

    static void home(DialogMenu menu, Player p) {
        link(menu, p, "ui_home", "");
    }

    void result(Player p, Component message, boolean ok) {
        if (!available(p)) return;
        if (!current.getAsBoolean()) {
            p.sendMessage(message);
            return;
        }
        DialogMenu menu = menu(p);
        if (!back.isEmpty()) link(menu, p, "ui_return", back);
        home(menu, p);
        menu.show(line(ok ? "ui_done" : "ui_error"), List.of(message), back.isEmpty() ? 1 : 2);
    }
}
