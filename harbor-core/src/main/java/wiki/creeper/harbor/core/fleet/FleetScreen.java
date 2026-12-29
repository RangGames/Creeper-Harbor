package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetRules.*;
import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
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
                                            || api.players().frozen(id)) return;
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
        if (!p.isOnline()) return;
        Crew m = view.crew();
        String cmd = a.cmd();
        if (m != null && java.util.Set.of("의뢰", "증표", "혜택", "기여도").contains(cmd)) {
            FleetRewards.show(api, p, cmd, view.rows());
            return;
        }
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
            boolean edit = cmd.equals("문양");
            if (edit) {
                fleet.drafts.put(p.getUniqueId(), badge);
                p.sendMessage(FleetText.line("badge_help"));
            }
            badge.show(p, edit, view.rows().contains("깃발"), view.rows().contains("액자"));
            return;
        }

        int page = FleetText.PAGES.contains(cmd) ? Math.max(1, FleetPlay.quantity(a.arg())) : 1;
        p.sendMessage(
                Component.text(
                        FleetText.PAGES.contains(cmd)
                                ? FleetText.text("page", cmd, page)
                                : FleetText.text("heading", cmd),
                        NamedTextColor.AQUA));
        if (view.rows().isEmpty())
            p.sendMessage(FleetText.line(page > 1 ? "no_page" : FleetText.empty(cmd)));
        for (String row : view.rows()) {
            Component entry =
                    Component.text(row, net.kyori.adventure.text.format.TextColor.color(0xD3D3D3));
            if (cmd.equals("목록") && m == null) {
                String name = row.split(" ", 2)[0];
                if (validName(name))
                    entry =
                            entry.append(
                                    FleetBadge.link(
                                            FleetText.text("apply_btn"), "가입 " + name, true));
            }
            String ticket = view.tickets().get(row);
            if (ticket != null) entry = buttons(entry, cmd, row, ticket);
            var person = view.members().get(row);
            if (person != null && m != null) {
                UUID member = person.id();
                String name = person.name();
                entry = entry.appendSpace().append(roster.location(member));
                if (!member.equals(p.getUniqueId())
                        && roster.name(member).isPresent()
                        && p.hasPermission("harbor.party")
                        && fleet.canInvite(p.getUniqueId(), member)) {
                    String line = "/파티 초대 " + name;
                    entry =
                            entry.append(
                                    FleetText.line("party_btn")
                                            .hoverEvent(Component.text(line))
                                            .clickEvent(GroupButtons.run(line)));
                }
                if (canManage(m.rank(), person.grade())) {
                    entry =
                            entry.append(
                                            FleetBadge.link(
                                                    FleetText.text("rank_btn"),
                                                    "직책 " + name,
                                                    false))
                                    .append(
                                            FleetBadge.link(
                                                    FleetText.text("kick_btn"),
                                                    "추방 " + name,
                                                    false));
                    if (m.rank() == 4)
                        entry =
                                entry.append(
                                        FleetBadge.link(
                                                FleetText.text("transfer_btn"),
                                                "위임 " + name,
                                                true));
                }
            }
            p.sendMessage(entry);
        }
        if (page > 1)
            p.sendMessage(
                    FleetBadge.link(
                            "[" + FleetText.text("back") + "]", cmd + " " + (page - 1), false));
        if (view.more() && page < 99)
            p.sendMessage(
                    FleetBadge.link(
                            "[" + FleetText.text("arrow") + "]", cmd + " " + (page + 1), false));
        switch (cmd) {
            case "명단" -> {
                if (m != null && m.rank() >= 3)
                    p.sendMessage(
                            FleetBadge.link(FleetText.text("invite_btn"), "초대", false)
                                    .append(
                                            FleetBadge.link(
                                                    FleetText.text("outbox_btn"), "보낸초대", false))
                                    .append(
                                            FleetBadge.link(
                                                    FleetText.text("requests_btn"), "신청", false)));
            }
            case "목록" -> {
                p.sendMessage(FleetText.line("policy"));
                if (m == null)
                    p.sendMessage(
                            FleetBadge.link(FleetText.text("my_btn"), "내신청", false)
                                    .append(
                                            FleetBadge.link(
                                                    FleetText.text("inbox_btn"), "초대장", false)));
            }
            case "내신청" -> p.sendMessage(FleetBadge.link(FleetText.text("browse_btn"), "목록", false));
            case "보낸초대" ->
                    p.sendMessage(FleetBadge.link(FleetText.text("invite_btn"), "초대", false));
            case "초대장", "신청" -> {
                p.sendMessage(
                        cmd.equals("신청")
                                ? FleetBadge.link(FleetText.text("outbox_btn"), "보낸초대", false)
                                : FleetBadge.link(FleetText.text("my_btn"), "내신청", false));
                if (!view.rows().isEmpty())
                    p.sendMessage(
                            FleetText.line(cmd.equals("신청") ? "review_tip" : "invitation_tip"));
            }
            case "보급고" -> {
                p.sendMessage(FleetText.line("storage_help", a.rules().daily()));
                p.sendMessage(
                        FleetBadge.link(FleetText.text("deposit_btn"), "창고 입고 ", true)
                                .append(
                                        FleetBadge.link(
                                                FleetText.text("take_btn"), "창고 출고 ", true)));
            }
            case "대화" -> {
                boolean on =
                        api.flags()
                                .hasPlayer(
                                        p.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FleetService.CHAT_FLAG);
                p.sendMessage(
                        FleetBadge.link(FleetText.text("write"), "채팅", false)
                                .append(
                                        FleetBadge.link(
                                                FleetText.text(
                                                        on ? "channel_stop" : "channel_start"),
                                                on ? "채널 끄기" : "채널 켜기",
                                                false)));
            }
            case "원정대" -> {
                if (view.rows().isEmpty()) {
                    if (m != null && m.rank() >= 2)
                        p.sendMessage(
                                FleetBadge.link(FleetText.text("recruit_btn"), "원정 모집", false));
                } else {
                    String ticket = view.tickets().getOrDefault("trip", "");
                    boolean host =
                            p.getUniqueId()
                                    .toString()
                                    .equalsIgnoreCase(view.tickets().get("leader"));
                    if (!host) p.sendMessage(button("join_trip_btn", "원정 참가 " + ticket));
                    if (m != null && m.rank() >= 2)
                        p.sendMessage(button("end_trip_btn", "원정 종료 " + ticket));
                }
            }
            case "조회" -> {
                if (Objects.requireNonNull(m).visitors())
                    p.sendMessage(
                            FleetBadge.link(
                                    FleetText.text("visit"),
                                    "방문 " + Objects.requireNonNull(m).name(),
                                    false));
                else p.sendMessage(FleetText.line("private_dock"));
            }
            default -> {}
        }
    }
}
