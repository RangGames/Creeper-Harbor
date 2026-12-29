package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetDecision.*;
import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;
import static wiki.creeper.harbor.core.fleet.FleetText.line;

import java.util.*;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.group.GroupButtons;
import wiki.creeper.harbor.core.group.NetworkRoster;
import wiki.creeper.harbor.core.gui.PortMenu;
import wiki.creeper.harbor.core.task.Tasks;

final class FleetScreen {
    private record Open(Action action, PortMenu menu, long revision) {}

    private final Map<UUID, Open> opened = new HashMap<>();
    private final HarborApi api;
    private final Tasks tasks;
    private final NetworkRoster roster;
    private final Fleet fleet;

    FleetScreen(HarborApi api, Tasks tasks, NetworkRoster roster, Fleet fleet) {
        this.api = api;
        this.tasks = tasks;
        this.roster = roster;
        this.fleet = fleet;
    }

    void quit(UUID id) {
        opened.remove(id);
    }

    /** Never reopen an inventory the player closed or replaced during the async query. */
    void refresh(UUID id) {
        var open = opened.get(id);
        if (open == null) return;
        Player player = Bukkit.getPlayer(id);
        if (player == null || !open.menu().showing(player)) {
            opened.remove(id);
            return;
        }
        Action prev = open.action();
        var a =
                new Action(
                        id,
                        prev.cmd(),
                        prev.arg(),
                        prev.detail(),
                        prev.target(),
                        prev.day(),
                        System.currentTimeMillis(),
                        fleet.rules());
        var queued = new Open(a, open.menu(), open.revision() + 1);
        opened.put(id, queued);
        var _ =
                api.database()
                        .async(c -> FleetViews.load(c, a))
                        .whenCompleteAsync(
                                (view, error) -> {
                                    if (!queued.equals(opened.get(id))
                                            || !open.menu().showing(player)
                                            || !available(player)) return;
                                    if (error == null) display(player, a, view);
                                    else fleet.error(player, error);
                                },
                                tasks.main());
    }

    static Component buttons(Component line, String action, String name, String ticket) {
        return switch (action) {
            case "초대장" ->
                    line.append(button("join_button", "수락 " + name + " " + ticket))
                            .append(button("decline", "초대거절 " + name + " " + ticket));
            case "신청" ->
                    line.append(button("accept", "승인 " + name + " " + ticket))
                            .append(button("decline", "거절 " + name + " " + ticket));
            case "보낸초대" -> line.append(button("cancel_btn", "초대취소 " + name + " " + ticket));
            case "내신청" -> line.append(button("withdraw_btn", "신청취소 " + name + " " + ticket));
            case "원정대" -> line.append(button("join_trip_btn", "원정 참가 " + ticket));
            default -> line;
        };
    }

    private static Component button(String key, String line) {
        String display = line.substring(0, line.lastIndexOf(' '));
        return FleetText.line(key)
                .hoverEvent(Component.text("/선단 " + display))
                .clickEvent(GroupButtons.run("선단 " + line));
    }

    void display(Player p, Action a, FleetViews.View view) {
        if (!available(p)) return;
        opened.remove(p.getUniqueId());
        Crew m = view.crew();
        String cmd = a.cmd();
        if (m != null && java.util.Set.of("의뢰", "증표", "혜택", "기여도").contains(cmd)) {
            FleetRewards.show(api, p, cmd, view.rows(), m, fleet.commands);
            return;
        }
        if (cmd.equals("가입 검토")) {
            listing(p, m, (FleetViews.Listing) view.entries().getFirst(), "목록");
            return;
        }
        if (cmd.isEmpty() && m == null && fleet.channel.recovery(p)) return;
        if (cmd.isEmpty() || cmd.equals("정보")) {
            opened.put(
                    p.getUniqueId(),
                    new Open(
                            a,
                            FleetViews.open(
                                    p,
                                    m,
                                    a.rules(),
                                    fleet.setting("found_level", 15),
                                    fleet.setting("found_gold", 20000)),
                            0));
            return;
        }
        if (cmd.equals("목록") || (m != null && (cmd.equals("깃발") || cmd.equals("문양")))) {
            if (!api.flags().hasPlayer(p.getUniqueId(), "journey/crew")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        p.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/crew");
            }
        }
        if (m != null && (cmd.equals("문양") || cmd.equals("깃발"))) {
            FleetBadge badge = new FleetBadge(m);
            if (cmd.equals("문양")) {
                FleetBadge draft = fleet.drafts.get(p.getUniqueId());
                if (draft != null && draft.matches(m)) badge = draft;
                fleet.drafts.put(p.getUniqueId(), badge);
                badge.editor(p);
            } else {
                badge.view(p, view.rows().contains("깃발"), view.rows().contains("액자"));
            }
            return;
        }

        var forms = new FleetForms(api, p, fleet);
        if (m != null && FleetViews.FORMS.contains(cmd)) {
            if (cmd.equals("초대") && m.rank() >= 3 && m.closing() == 0) invite(p, m, 1);
            else forms.show(a, m);
            return;
        }

        int page = page(cmd, a.arg());
        String back = route(cmd, page);
        DialogMenu menu = menu(p);
        List<Component> body = new ArrayList<>();
        if (view.rows().isEmpty() && !(cmd.equals("대화") && m == null))
            body.add(line(page > 1 ? "no_page" : FleetText.empty(cmd)));
        if (FleetRequests.INBOX.contains(cmd) && !view.entries().isEmpty()) {
            body.add(line("ui_pick_request"));
        }
        if (view.entries().isEmpty()) {
            for (String row : view.rows()) body.add(FleetText.plain(row));
        } else {
            for (var entry : view.entries()) {
                switch (entry) {
                    case FleetViews.Listing l ->
                            menu.add(
                                    line("ui_listing", l.name(), l.policy()),
                                    FleetText.plain(
                                            l.intro().isBlank()
                                                    ? FleetText.text("no_intro")
                                                    : l.intro()),
                                    () -> listing(p, m, l, back));
                    case FleetViews.Person person ->
                            menu.add(
                                    line("ui_member", person.name(), RANKS.get(person.grade())),
                                    memberInfo(person),
                                    () -> member(p, Objects.requireNonNull(m), person, back));
                    case FleetRequests.Request r ->
                            menu.add(
                                    line("ui_name", r.name()),
                                    remaining(r.expires()),
                                    () -> request(p, m, cmd, r, back));
                }
            }
        }
        switch (cmd) {
            case "목록" -> {
                body.add(line("ui_policy"));
                if (m == null) {
                    link(menu, p, "ui_join_by_name", "가입");
                    link(menu, p, "ui_mine", "내신청");
                    link(menu, p, "ui_inbox", "초대장");
                }
                link(menu, p, "ui_lookup", "조회");
            }
            case "명단" -> {
                Crew crew = Objects.requireNonNull(m);
                body.add(line("ui_roster", crew.name(), RANKS.get(crew.rank())));
                if (crew.rank() >= 3) {
                    link(menu, p, "ui_invite", "초대");
                    link(menu, p, "ui_outbox", "보낸초대");
                    link(menu, p, "ui_applications", "신청");
                    link(menu, p, "ui_manage", "운영");
                }
                if (crew.rank() < 4) link(menu, p, "ui_leave", "탈퇴");
            }
            case "초대장", "내신청" -> {
                link(menu, p, "ui_browse", "목록");
                if (cmd.equals("초대장")) link(menu, p, "ui_mine", "내신청");
                else link(menu, p, "ui_inbox", "초대장");
            }
            case "보낸초대", "신청" -> {
                link(menu, p, "ui_invite", "초대");
                if (cmd.equals("신청")) link(menu, p, "ui_outbox", "보낸초대");
                else link(menu, p, "ui_applications", "신청");
            }
            case "대화" -> fleet.channel.controls(p, menu, body, m, back);
            case "원정대" -> trip(menu, p, Objects.requireNonNull(m), view);
            case "보급고" -> forms.storage(menu, body, Objects.requireNonNull(m), a.rules());
            case "조회" -> {
                Crew crew = Objects.requireNonNull(m);
                if (crew.visitors()) link(menu, p, "ui_visit", "방문 " + crew.name());
                else body.add(line("private_dock"));
                link(menu, p, "ui_browse", "목록");
            }
            case "순위" -> link(menu, p, "ui_browse", "목록");
            default -> {}
        }
        if (page > 1) link(menu, p, "back", route(cmd, page - 1));
        if (view.more() && page < 99) link(menu, p, "arrow", route(cmd, page + 1));
        if (!cmd.equals("조회")) link(menu, p, "ui_refresh", back);
        home(menu, p);
        Component title =
                FleetText.PAGES.contains(cmd) ? line("ui_page", cmd, page) : line("ui_title", cmd);
        menu.show(title, body, 2);
    }

    static int page(String cmd, String arg) {
        return FleetText.PAGES.contains(cmd) ? Math.max(1, FleetPlay.quantity(arg)) : 1;
    }

    static String route(String cmd, int page) {
        return page == 1 ? cmd : cmd + " " + page;
    }

    private static Component remaining(long expiry) {
        return duration(expiry - System.currentTimeMillis());
    }

    static Component duration(long left) {
        if (left <= 0) return line("stale");
        long minutes = Math.ceilDiv(left, 60_000L);
        if (minutes < 60) return line("ui_remaining", minutes);
        if (minutes % 60 == 0) return line("ui_hours", minutes / 60);
        return line("ui_hours_minutes", minutes / 60, minutes % 60);
    }

    private void listing(Player p, @Nullable Crew m, FleetViews.Listing l, String back) {
        var menu = menu(p);
        var body = new ArrayList<Component>();
        body.add(line("ui_admission", l.policy()));
        body.add(l.intro().isBlank() ? line("no_intro") : FleetText.plain(l.intro()));
        if (l.festival()) body.add(line("ui_feast"));
        if (m == null) {
            if (l.invitation() > 0) {
                String ticket = FleetRequests.token(l.id(), l.invitation());
                body.add(remaining(l.invitation()));
                menu.add(
                        line("ui_accept_invite"),
                        () ->
                                fleet.commands.submit(
                                        p, "수락", l.name(), ticket, null, new FleetDecision(back)));
            } else if (l.policy().equals("초대")) {
                body.add(line("invite_only"));
                link(menu, p, "ui_inbox", "초대장");
            } else {
                menu.add(
                        line(l.policy().equals("자유") ? "ui_join" : "ui_apply"),
                        () ->
                                fleet.commands.submit(
                                        p,
                                        "가입",
                                        l.name(),
                                        "",
                                        null,
                                        new FleetDecision(back, l::verify)));
            }
        }
        if (l.visitors()) {
            link(menu, p, "ui_visit", "방문 " + l.name());
            if (m == null || !m.id().equals(l.id()))
                menu.add(
                        line("ui_cheer"),
                        () ->
                                fleet.commands.submit(
                                        p, "응원", l.name(), "", null, new FleetDecision(back)));
        }
        link(menu, p, "ui_browse", back);
        home(menu, p);
        menu.show(line("ui_fleet", l.name()), body, 2);
    }

    private void request(
            Player p, @Nullable Crew m, String cmd, FleetRequests.Request r, String back) {
        var menu = menu(p);
        var body = new ArrayList<Component>();
        if (cmd.equals("초대장")) body.add(line("ui_invited", r.name()));
        else if (cmd.equals("신청")) body.add(line("ui_requested", r.name()));
        else body.add(line(cmd.equals("보낸초대") ? "ui_sent_to" : "ui_applied_to", r.name()));
        if (!r.captain().isBlank()) body.add(line("ui_captain", r.captain()));
        body.add(remaining(r.expires()));
        if (r.expires() > System.currentTimeMillis()) {
            var decision = m == null ? new FleetDecision(back) : FleetDecision.member(back, m);
            switch (cmd) {
                case "초대장" -> {
                    menu.add(
                            line("ui_accept"),
                            () ->
                                    fleet.commands.submit(
                                            p, "수락", r.name(), r.ticket(), null, decision));
                    menu.add(
                            line("ui_decline"),
                            () ->
                                    fleet.commands.submit(
                                            p, "초대거절", r.name(), r.ticket(), null, decision));
                }
                case "신청" -> {
                    menu.add(
                            line("ui_approve"),
                            () ->
                                    fleet.commands.submit(
                                            p, "승인", r.name(), r.ticket(), r.guest(), decision));
                    menu.add(
                            line("ui_decline"),
                            () ->
                                    fleet.commands.submit(
                                            p, "거절", r.name(), r.ticket(), r.guest(), decision));
                }
                case "내신청" ->
                        menu.add(
                                line("ui_withdraw"),
                                () ->
                                        fleet.commands.submit(
                                                p, "신청취소", r.name(), r.ticket(), null, decision));
                case "보낸초대" ->
                        menu.add(
                                line("ui_revoke"),
                                () ->
                                        fleet.commands.submit(
                                                p,
                                                "초대취소",
                                                r.name(),
                                                r.ticket(),
                                                r.guest(),
                                                decision));
                default -> throw new IllegalArgumentException(cmd);
            }
        }
        link(menu, p, "ui_back_list", back);
        home(menu, p);
        menu.show(line("ui_title", cmd), body, 2);
    }

    private Component memberInfo(FleetViews.Person person) {
        return line("roster_line", person.name(), RANKS.get(person.grade()), person.credit())
                .appendSpace()
                .append(roster.location(person.id()));
    }

    private boolean partyInvite(Player p, FleetViews.Person person) {
        return !person.id().equals(p.getUniqueId())
                && roster.byName(person.name())
                        .filter(ref -> ref.uuid().equals(person.id()))
                        .isPresent()
                && p.hasPermission("harbor.party")
                && fleet.canInvite(p.getUniqueId(), person.id());
    }

    private void member(Player p, Crew m, FleetViews.Person person, String back) {
        var menu = menu(p);
        if (partyInvite(p, person)) {
            menu.add(
                    line("ui_party"),
                    () -> {
                        if (partyInvite(p, person)) p.performCommand("파티 초대 " + person.name());
                        else new FleetDecision(back).result(p, line("member_changed"), false);
                    });
        }
        if (canManage(m.rank(), person.grade()) && !p.getUniqueId().equals(person.id())) {
            var selection = person.management(m);
            menu.add(
                    line("ui_rank"),
                    () -> fleet.commands.manage(p, "직책", person.name(), selection, back));
            if (m.rank() == 4 && m.closing() == 0)
                menu.add(
                        line("ui_transfer"),
                        () -> fleet.commands.manage(p, "위임", person.name(), selection, back));
            menu.add(
                    line("ui_kick"),
                    () -> fleet.commands.manage(p, "추방", person.name(), selection, back));
        }
        link(menu, p, "ui_roster_back", back);
        home(menu, p);
        menu.show(line("ui_name", person.name()), List.of(memberInfo(person)), 2);
    }

    private void invite(Player p, Crew crew, int requestedPage) {
        var forms = new FleetForms(api, p, fleet);
        var available =
                roster.online().stream()
                        .filter(ref -> !ref.uuid().equals(p.getUniqueId()))
                        .sorted(
                                Comparator.comparing(
                                        PlayerRef::name, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        int pages = Math.max(1, Math.ceilDiv(available.size(), 10));
        int page = Math.clamp(requestedPage, 1, pages);
        int from = (page - 1) * 10;
        var menu = menu(p);
        for (var ref : available.subList(from, Math.min(from + 10, available.size()))) {
            menu.add(
                    line("ui_name", ref.name()),
                    roster.location(ref.uuid()),
                    () -> forms.invite(crew, ref, () -> invite(p, crew, page)));
        }
        if (page > 1) menu.add(line("back"), () -> invite(p, crew, page - 1));
        if (page < pages) menu.add(line("arrow"), () -> invite(p, crew, page + 1));
        menu.add(line("ui_nickname"), () -> forms.nickname(crew));
        link(menu, p, "ui_outbox", "보낸초대");
        link(menu, p, "ui_refresh", "초대");
        home(menu, p);
        menu.show(
                line("ui_page", "초대", page),
                List.of(line(available.isEmpty() ? "ui_no_online" : "ui_pick_online")),
                2);
    }

    private void trip(DialogMenu menu, Player p, Crew crew, FleetViews.View view) {
        String ticket = view.tickets().get("trip");
        if (ticket == null) {
            if (crew.rank() >= 2 && crew.closing() == 0) link(menu, p, "ui_recruit", "원정 모집");
            return;
        }
        var decision = FleetDecision.member("원정대", crew);
        if (!p.getUniqueId().toString().equalsIgnoreCase(view.tickets().get("leader")))
            menu.add(
                    line("ui_trip_join"),
                    line("help_3_1"),
                    () -> fleet.commands.submit(p, "원정", "참가", ticket, null, decision));
        if (crew.rank() >= 2)
            menu.add(
                    line("ui_trip_end"),
                    () ->
                            api.dialogs()
                                    .afterRegistration()
                                    .confirm(
                                            p,
                                            line("ui_trip_end"),
                                            List.of(
                                                    FleetText.plain(view.rows().getFirst()),
                                                    line("ui_trip_keep")),
                                            line("ui_trip_end"),
                                            line("dialog_cancel"),
                                            ok -> {
                                                if (ok)
                                                    fleet.commands.submit(
                                                            p, "원정", "종료", ticket, null, decision);
                                                else open(p, "원정대");
                                            }));
    }
}
