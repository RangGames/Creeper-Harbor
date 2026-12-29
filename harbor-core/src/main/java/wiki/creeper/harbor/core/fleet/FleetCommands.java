package wiki.creeper.harbor.core.fleet;

import io.papermc.paper.command.brigadier.Commands;
import java.util.*;
import java.util.concurrent.*;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.group.*;
import wiki.creeper.harbor.core.task.Tasks;

/** Validate locally, resolve remote names, then queue one action per command. */
final class FleetCommands {
    private static final Set<String> PLAYER =
            Set.of("조회", "초대", "승인", "거절", "초대취소", "추방", "위임", "직책");
    private static final Set<String> EDIT = Set.of("추출", "지우개", "칸", "색", "초기화", "되돌리기", "저장");
    private final Fleet fleet;
    private final HarborApi api;
    private final Tasks tasks;
    private final GroupQueue queue;
    private final NetworkRoster roster;
    private final FleetSuggestions suggestions;

    FleetCommands(
            Fleet fleet,
            HarborApi api,
            Tasks tasks,
            GroupQueue queue,
            NetworkRoster roster,
            FleetSuggestions suggestions) {
        this.fleet = fleet;
        this.api = api;
        this.tasks = tasks;
        this.queue = queue;
        this.roster = roster;
        this.suggestions = suggestions;
    }

    void register(Commands commands) {
        new GroupCommand("선단", "harbor.social", "선단과 선단 부두", List.of("길드", "fleet"))
                .register(commands, this::run, suggestions::complete);
    }

    static String command(String input) {
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "퀘스트" -> "의뢰";
            case "창설", "만들기", "create" -> "생성";
            case "채트", "말", "chat" -> "채팅";
            case "channel" -> "채널";
            case "멤버", "선원", "선단원", "members" -> "명단";
            case "초대수락", "accept" -> "수락";
            case "decline" -> "초대거절";
            case "invite" -> "초대";
            case "승인대기", "신청목록" -> "신청";
            case "가입신청", "join" -> "가입";
            case "나가기", "leave" -> "탈퇴";
            case "위임하기", "transfer" -> "위임";
            case "kick" -> "추방";
            case "목록보기", "list" -> "목록";
            case "home", "이동" -> "부두";
            case "도움", "help", "?" -> "도움말";
            case "info" -> "정보";
            default -> input;
        };
    }

    int run(Player p, String text) {
        if (text.length() > 155 || text.chars().anyMatch(Character::isISOControl)) {
            p.sendMessage(FleetText.line("bad_input"));
            return 0;
        }
        String[] parts = text.strip().split("\\s+", 3);
        String cmd = command(parts[0]);
        String arg = parts.length > 1 ? parts[1] : "";
        String detail = parts.length > 2 ? parts[2] : "";
        if (cmd.equals("채널")) {
            if (detail.isEmpty() && (arg.isEmpty() || FleetChannel.MODES.contains(arg)))
                return fleet.channel.command(p, arg);
            p.sendMessage(FleetText.line("channel_usage"));
            return 0;
        }
        if (cmd.equals("채팅") && !arg.isEmpty()) {
            return fleet.channel.command(p, (arg + " " + detail).strip());
        }
        if (!cmd.isEmpty() && !FleetText.COMMANDS.contains(cmd)) {
            p.sendMessage(FleetText.line("unknown"));
            return 0;
        }
        if (FleetText.PAGES.contains(cmd)
                && (!detail.isEmpty() || (!arg.isEmpty() && FleetPlay.quantity(arg) == 0))) {
            p.sendMessage(FleetText.line("invalid_page", cmd));
            return 0;
        }
        if (arg.isBlank() && FleetViews.prompt(p, cmd)) return 1;
        if (cmd.equals("원정")
                && arg.equals("모집")
                && detail.isBlank()
                && FleetViews.prompt(p, "원정 모집")) return 1;
        if (cmd.equals("채팅") && arg.isBlank()) {
            api.dialogs()
                    .afterRegistration()
                    .input(
                            p,
                            FleetText.line("write"),
                            List.of(FleetText.line("hint_6")),
                            api.messages().get("group.message"),
                            "",
                            100,
                            false,
                            api.messages().get("group.send"),
                            api.messages().get("group.cancel"),
                            value -> {
                                if (!p.isOnline() || !p.hasPermission("harbor.social")) return;
                                if (value.isEmpty() || value.length() > 100) {
                                    p.sendMessage(FleetText.line("chat_length"));
                                    return;
                                }
                                fleet.channel.message(p, value);
                            });
            return 1;
        }
        if (arg.isBlank()
                && ((PLAYER.contains(cmd) && !cmd.equals("거절"))
                        || Set.of("생성", "가입", "방문", "응원", "채팅", "소개", "공지", "모집", "공개", "신청취소")
                                .contains(cmd))) {
            FleetText.usage(p, cmd);
            return 0;
        }
        if (!valid(cmd, arg, detail) && !FleetManagement.interactive(cmd, detail)) {
            FleetText.usage(p, cmd);
            return 0;
        }
        queue.run(
                p,
                () ->
                        dispatch(p, cmd, arg, detail)
                                .handleAsync(
                                        (v, error) -> {
                                            if (error != null) fleet.error(p, error);
                                            return null;
                                        },
                                        tasks.main()));
        return 1;
    }

    static boolean valid(String cmd, String arg, String detail) {
        if (FleetViews.READ.contains(cmd) && !FleetText.PAGES.contains(cmd) && !cmd.equals("조회"))
            return arg.isEmpty();
        if (Set.of("가입", "방문", "응원", "조회", "초대", "공개", "모집", "도움말", "해산", "버프", "상점").contains(cmd))
            return detail.isEmpty();
        if (Set.of("승인", "거절", "초대취소", "수락", "초대거절", "신청취소").contains(cmd))
            return detail.isEmpty() || detail.matches("[a-fA-F0-9-]{36}_[0-9]{1,19}");
        if (cmd.equals("생성") || cmd.equals("위임")) return detail.isEmpty() || detail.equals("확인");
        if (cmd.equals("탈퇴") || cmd.equals("승계"))
            return detail.isEmpty() && (arg.isEmpty() || arg.equals("확인"));
        if (cmd.equals("추방") || cmd.equals("직책")) return !detail.isEmpty();
        if (cmd.equals("원정"))
            return arg.equals("모집")
                    || detail.isEmpty()
                    || (Set.of("참가", "종료").contains(arg)
                            && detail.matches("[a-fA-F0-9-]{36}_[0-9]{1,19}"));
        if (cmd.equals("축제") || cmd.equals("부두")) return arg.isEmpty();
        return true;
    }

    private CompletableFuture<?> dispatch(Player p, String cmd, String arg, String d) {
        UUID u = p.getUniqueId();
        if (cmd.equals("도움말")) {
            FleetText.help(p, arg);
        } else if (EDIT.contains(cmd)) {
            FleetBadge badge = fleet.drafts.get(u);
            if (badge == null) p.sendMessage(FleetText.line("open_badge"));
            else if (cmd.equals("저장"))
                return fleet.execute(p, "문양저장", badge.grid, badge.id.toString(), null);
            else badge.edit(p, cmd, (arg + " " + d).trim());
        } else if (cmd.equals("거절") && d.isEmpty()) {
            return api.database()
                    .async(c -> FleetStore.get(c, u, false) == null)
                    .thenComposeAsync(
                            guest -> {
                                if (guest) return fleet.execute(p, "초대거절", arg, "", null);
                                if (arg.isBlank()) {
                                    FleetText.usage(p, cmd);
                                    return CompletableFuture.completedFuture(null);
                                }
                                return resolve(p, cmd, arg, d);
                            },
                            tasks.main());
        } else if (PLAYER.contains(cmd)) {
            return resolve(p, cmd, arg, d);
        } else if (cmd.equals("상점") && arg.isEmpty()) {
            return fleet.execute(p, "증표", "", "", null);
        } else if (cmd.equals("버프") && arg.isEmpty()) {
            var rules = fleet.rules();
            p.sendMessage(FleetText.line("boost", rules.cost(), rules.duration()));
            option(p, "순풍", "버프", "xp");
            option(p, "만선", "버프", "coins");
            option(p, "보급", "버프", "supplies");
        } else if (cmd.equals("창고") && arg.isEmpty()) return fleet.execute(p, "보급고", "", "", null);
        else if (cmd.equals("원정") && arg.isEmpty()) return fleet.execute(p, "원정대", "", "", null);
        else return fleet.execute(p, cmd, arg, d, null);
        return CompletableFuture.completedFuture(null);
    }

    private CompletableFuture<Void> resolve(Player p, String cmd, String name, String detail) {
        var match = roster.byName(name);
        CompletableFuture<Optional<PlayerRef>> ref =
                match.isPresent()
                        ? CompletableFuture.completedFuture(match)
                        : api.players().find(name);
        return ref.thenComposeAsync(
                found -> {
                    if (!p.isOnline()) return CompletableFuture.completedFuture(null);
                    if (found.isEmpty()) {
                        p.sendMessage(FleetText.line("unknown_player", name));
                        return CompletableFuture.completedFuture(null);
                    }
                    var player = found.get();
                    if (FleetManagement.interactive(cmd, detail)) {
                        UUID actor = p.getUniqueId();
                        return api.database()
                                .async(c -> FleetManagement.load(c, actor, player.uuid(), false))
                                .thenAcceptAsync(
                                        selection -> {
                                            if (!p.isOnline() || api.players().frozen(actor))
                                                return;
                                            selection.open(
                                                    api.dialogs().afterRegistration(),
                                                    p,
                                                    cmd,
                                                    player.name(),
                                                    value -> {
                                                        if (!p.isOnline()
                                                                || !p.hasPermission(
                                                                        "harbor.social")) return;
                                                        queue.run(
                                                                p,
                                                                () ->
                                                                        fleet.execute(
                                                                                        p,
                                                                                        cmd,
                                                                                        player
                                                                                                .name(),
                                                                                        value,
                                                                                        player
                                                                                                .uuid(),
                                                                                        selection)
                                                                                .handleAsync(
                                                                                        (v,
                                                                                                error) -> {
                                                                                            if (error
                                                                                                    != null)
                                                                                                fleet
                                                                                                        .error(
                                                                                                                p,
                                                                                                                error);
                                                                                            return null;
                                                                                        },
                                                                                        tasks
                                                                                                .main()));
                                                    });
                                        },
                                        tasks.main());
                    }
                    return fleet.execute(p, cmd, player.name(), detail, player.uuid());
                },
                tasks.main());
    }

    private static void option(Player p, String item, String category, String description) {
        p.sendMessage(
                FleetBadge.link("[" + item + "]  ", category + " " + item, true)
                        .append(FleetText.line(description)));
    }
}
