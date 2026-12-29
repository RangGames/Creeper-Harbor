package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetDecision.*;
import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;
import static wiki.creeper.harbor.core.fleet.FleetText.*;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.*;

/** Short, explicit forms for actions that would otherwise need a second chat command. */
record FleetForms(HarborApi api, Player player, Fleet fleet) {
    private Dialogs dialogs() {
        return api.dialogs().afterRegistration();
    }

    private void confirm(
            Component title, List<Component> body, String yes, Runnable submit, Runnable cancel) {
        dialogs()
                .confirm(
                        player,
                        title,
                        body,
                        line(yes),
                        line("dialog_cancel"),
                        ok -> {
                            if (!available(player)) return;
                            if (ok) submit.run();
                            else cancel.run();
                        });
    }

    private void write(Crew m, String command, String arg, String detail, String back) {
        fleet.commands.submit(player, command, arg, detail, null, member(back, m));
    }

    private void deny(String key) {
        new FleetDecision("").result(player, line(key), false);
    }

    void show(Action action, Crew m) {
        String cmd = action.cmd();
        switch (cmd) {
            case "초대" -> deny("recruit_rank");
            case "버프" -> buffs(m, action.rules());
            case "채팅" -> compose(m);
            case "원정 모집" -> {
                if (m.rank() < 2) deny("trip_role");
                else message(cmd, m, "help_3_2", "trip_input", 24, "원정대");
            }
            case "탈퇴" -> {
                if (m.rank() == 4) deny("leader_leave");
                else
                    confirm(
                            line("ui_leave_title", m.name()),
                            List.of(line("ui_leave_warn", action.rules().cooldown())),
                            "ui_leave",
                            () -> write(m, cmd, "확인", "", ""),
                            () -> open(player, "명단"));
            }
            case "승계" -> {
                if (m.rank() != 3 || m.closing() > 0) deny("succession");
                else
                    confirm(
                            line("ui_successor"),
                            List.of(line("help_5_3")),
                            "ui_successor",
                            () -> write(m, cmd, "확인", "", "명단"),
                            () -> open(player, "운영"));
            }
            case "해산" -> {
                if (m.rank() != 4) deny("leader_only");
                else dissolve(m);
            }
            case "축제 확인" -> {
                if (m.rank() < 3 || !m.visitors() || level(m.xp(), action.rules().step()) < 5)
                    deny("fest_req");
                else
                    confirm(
                            line("ui_festival"),
                            List.of(line("hint_11")),
                            "festival_start",
                            () -> write(m, "축제", "", "", ""),
                            () -> open(player, ""));
            }
            case "운영", "모집", "공개", "공지", "소개" -> {
                if (m.rank() < 3) {
                    deny("officer");
                    return;
                }
                switch (cmd) {
                    case "모집", "공개" -> settings(cmd, m);
                    case "공지" -> message(cmd, m, "hint_14", "notice_input", 60, "운영");
                    case "소개" -> message(cmd, m, "intro_hint", "intro_input", 60, "운영");
                    default -> manage(m);
                }
            }
            default -> throw new IllegalArgumentException(cmd);
        }
    }

    void found(String name, int price) {
        confirm(
                line("creation_review"),
                List.of(
                        line("ui_create_name", name),
                        line("ui_create_price", String.format(Locale.ROOT, "%,d", price))),
                "ui_create",
                () -> fleet.commands.found(player, name, price),
                () -> open(player, "생성"));
    }

    void invite(Crew m, PlayerRef person, Runnable cancel) {
        if (person.uuid().equals(player.getUniqueId())) {
            deny("other");
            return;
        }
        confirm(
                line("ui_invite"),
                List.of(line("ui_send_invite", person.name(), m.name())),
                "ui_send",
                () ->
                        fleet.commands.submit(
                                player, "초대", person.name(), "", person.uuid(), member("보낸초대", m)),
                cancel);
    }

    void nickname(Crew m) {
        dialogs()
                .input(
                        player,
                        line("ui_invite"),
                        List.of(line("hint_15")),
                        line("player_input"),
                        "",
                        16,
                        false,
                        line("review"),
                        line("dialog_cancel"),
                        value -> {
                            if (!available(player)) return;
                            if (!FleetViews.input("초대", value, 16)) {
                                retry(line("ui_bad_player"), () -> nickname(m));
                                return;
                            }
                            fleet.commands.findInvite(player, m, value);
                        },
                        () -> open(player, "초대"));
    }

    private void retry(Component error, Runnable retry) {
        dialogs()
                .notice(
                        player,
                        line("ui_error"),
                        List.of(error),
                        line("ui_again"),
                        () -> {
                            if (available(player)) retry.run();
                        });
    }

    void compose(Crew m) {
        if (!fleet.channel.ready(player, m)) {
            open(player, "대화");
            return;
        }
        message("채팅", m, "ui_channel_once", "group", 100, "대화");
    }

    private void message(String cmd, Crew m, String hint, String key, int limit, String back) {
        boolean chat = cmd.equals("채팅");
        boolean trip = cmd.equals("원정 모집");
        String initial =
                switch (cmd) {
                    case "공지" -> m.notice();
                    case "소개" -> m.intro();
                    default -> "";
                };
        dialogs()
                .input(
                        player,
                        line("ui_title", cmd),
                        List.of(chat ? line(hint, m.name()) : line(hint)),
                        chat ? api.messages().get("group.message") : line(key),
                        initial,
                        limit,
                        false,
                        line(chat ? "ui_send" : "dialog_confirm"),
                        line("dialog_cancel"),
                        value -> {
                            if (!available(player)) return;
                            if (!FleetViews.input(cmd, value, limit)) {
                                retry(
                                        line(chat ? "chat_length" : hint),
                                        () -> message(cmd, m, hint, key, limit, back));
                                return;
                            }
                            if (chat) fleet.channel.compose(player, m, value);
                            else if (trip) write(m, "원정", "모집", value, back);
                            else write(m, cmd, value, "", back);
                        },
                        () -> open(player, back));
    }

    void storage(DialogMenu menu, List<Component> body, Crew m, Params rules) {
        body.add(line("storage_help", rules.daily()));
        int lv = level(m.xp(), rules.step());
        if (lv < 2) body.add(line("store_level", lv));
        else if (m.closing() > 0) body.add(line("paused"));
        else {
            menu.add(line("ui_deposit"), () -> quantity(m, "입고"));
            if (m.rank() >= 1) menu.add(line("ui_take"), () -> quantity(m, "출고"));
            else body.add(line("take_rank"));
        }
    }

    static boolean validQuantity(String value) {
        int n = FleetPlay.quantity(value);
        return n >= 1 && n <= 64;
    }

    private void quantity(Crew m, String action) {
        dialogs()
                .input(
                        player,
                        line("ui_stock", action),
                        List.of(line("stock_info", m.cargo(), m.stock())),
                        line("ui_quantity"),
                        "",
                        2,
                        false,
                        line("review"),
                        line("dialog_cancel"),
                        value -> {
                            if (!available(player)) return;
                            if (!validQuantity(value)) {
                                retry(line("quantity"), () -> quantity(m, action));
                                return;
                            }
                            confirm(
                                    line("ui_stock", action),
                                    List.of(
                                            line(
                                                    action.equals("입고")
                                                            ? "ui_store_review"
                                                            : "ui_take_review",
                                                    value)),
                                    action.equals("입고") ? "ui_deposit" : "ui_take",
                                    () -> write(m, "창고", action, value, "보급고"),
                                    () -> open(player, "보급고"));
                        },
                        () -> open(player, "보급고"));
    }

    private void buffs(Crew m, Params rules) {
        var menu = menu(player);
        List<Component> body = new ArrayList<>();
        body.add(line("ui_buff_cost", m.supplies(), rules.cost(), rules.duration()));
        int lv = level(m.xp(), rules.step());
        long remaining = Math.max(m.until(), m.festival()) - System.currentTimeMillis();
        boolean eligible = lv >= 3 && m.rank() >= 2 && m.closing() == 0 && remaining <= 0;
        if (m.closing() != 0) body.add(line("paused"));
        else if (lv < 3) body.add(line("buff_level", lv));
        else if (m.rank() < 2) body.add(line("buff_role"));
        else if (remaining > 0) body.add(line("active", Math.ceilDiv(remaining, 60000L)));
        for (String name : FleetPlay.BUFFS) {
            Component effect =
                    line(
                            switch (name) {
                                case "순풍" -> "xp";
                                case "만선" -> "coins";
                                default -> "supplies";
                            });
            Component label = line("ui_buff", name).append(effect);
            if (eligible)
                menu.add(
                        label,
                        () ->
                                confirm(
                                        label,
                                        List.of(
                                                line(
                                                        "ui_buff_cost",
                                                        m.supplies(),
                                                        rules.cost(),
                                                        rules.duration())),
                                        "ui_start",
                                        () -> {
                                            var check = member("버프", m);
                                            var decision =
                                                    new FleetDecision(
                                                            "버프",
                                                            (c, a) -> {
                                                                check.check().verify(c, a);
                                                                require(
                                                                        rules.cost()
                                                                                        == a.rules()
                                                                                                .cost()
                                                                                && rules.duration()
                                                                                        == a.rules()
                                                                                                .duration(),
                                                                        text("ui_cost_changed"));
                                                            });
                                            fleet.commands.submit(
                                                    player, "버프", name, "", null, decision);
                                        },
                                        () -> open(player, "버프")));
            else body.add(label);
        }
        home(menu, player);
        menu.show(line("ui_title", "버프"), body, 1);
    }

    private void manage(Crew m) {
        var menu = menu(player);
        link(menu, player, "ui_applications", "신청");
        link(menu, player, "ui_outbox", "보낸초대");
        link(menu, player, "ui_admission_setting", "모집");
        link(menu, player, "ui_visibility", "공개");
        link(menu, player, "ui_intro", "소개");
        link(menu, player, "ui_notice", "공지");
        link(menu, player, "ui_roster_back", "명단");
        if (m.rank() == 4) link(menu, player, "ui_dissolve", "해산");
        else if (m.closing() == 0) link(menu, player, "ui_successor", "승계");
        home(menu, player);
        menu.show(
                line("ui_manage"),
                List.of(
                        line("ui_roster", m.name(), RANKS.get(m.rank())),
                        line("ui_admission", m.policy()),
                        line(m.visitors() ? "ui_public" : "ui_private")),
                2);
    }

    private void settings(String cmd, Crew m) {
        boolean policy = cmd.equals("모집");
        String active = policy ? m.policy() : m.visitors() ? "켜기" : "끄기";
        var menu = menu(player);
        for (String option : FleetText.choices(cmd + " ")) {
            if (option.equals(active)) continue;
            var label = line(policy ? "ui_set_policy" : "ui_set_visits", option);
            menu.add(
                    label,
                    () ->
                            confirm(
                                    label,
                                    List.of(line(policy ? "ui_policy" : "help_4_5")),
                                    "dialog_confirm",
                                    () -> write(m, cmd, option, "", "운영"),
                                    () -> open(player, cmd)));
        }
        link(menu, player, "ui_manage", "운영");
        home(menu, player);
        menu.show(
                line(policy ? "ui_admission_setting" : "ui_visibility"),
                List.of(line("ui_active", active), line(policy ? "ui_policy" : "help_4_5")),
                2);
    }

    static List<String> dissolution(long closing, long now) {
        if (closing == 0) return List.of("예약");
        return closing > now ? List.of("취소") : List.of("취소", "확정");
    }

    private void dissolve(Crew m) {
        var menu = menu(player);
        List<Component> body = new ArrayList<>();
        body.add(line("ui_dissolve_warn", m.name()));
        long now = System.currentTimeMillis();
        if (m.closing() > now)
            body.add(line("ui_dissolve_wait", Math.ceilDiv(m.closing() - now, 60000L)));
        for (String action : dissolution(m.closing(), now)) {
            var label = line("ui_dissolve_action", action);
            menu.add(
                    label,
                    () ->
                            confirm(
                                    label,
                                    List.of(
                                            line(
                                                    action.equals("취소")
                                                            ? "ui_dissolve_cancel"
                                                            : "ui_dissolve_warn",
                                                    m.name())),
                                    "dialog_confirm",
                                    () -> write(m, "해산", action, "", ""),
                                    () -> open(player, "해산")));
        }
        link(menu, player, "ui_manage", "운영");
        home(menu, player);
        menu.show(line("ui_dissolve"), body, 2);
    }
}
