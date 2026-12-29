package wiki.creeper.harbor.core.party;

import static wiki.creeper.harbor.core.party.PartyChange.Kind.*;

import io.papermc.paper.command.brigadier.Commands;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.group.*;

/** All backends expose the same party commands, including servers without Boss. */
public final class PartyCommands {
    @FunctionalInterface
    public interface Chat {
        void send(Player player, String text, PartyService.@Nullable Party audience);
    }

    static final List<String> ACTIONS =
            List.of(
                    "목록", "모집", "초대", "수락", "거절", "초대취소", "초대목록", "만들기", "채팅", "역할", "관리", "위임",
                    "추방", "나가기", "해산", "도움말");
    private final HarborApi api;
    private final NetworkParties service;
    private final NetworkRoster roster;
    private final PartyNotices notices;
    private final GroupQueue queue;
    private final Chat chat;

    PartyCommands(
            HarborApi api,
            NetworkParties service,
            NetworkRoster roster,
            PartyNotices notices,
            GroupQueue queue,
            Chat chat) {
        this.api = api;
        this.service = service;
        this.roster = roster;
        this.notices = notices;
        this.queue = queue;
        this.chat = chat;
    }

    public void register(Commands commands, Executor main) {
        Departures.register(commands, service.board, main);
        new GroupCommand("파티", "harbor.party", "파티", List.of("party"))
                .register(
                        commands,
                        this::run,
                        (id, text) -> CompletableFuture.supplyAsync(() -> choices(id, text), main));
    }

    static String key(String input) {
        return switch (input.toLowerCase(Locale.ROOT)) {
            case "정보", "명단", "list", "info" -> "목록";
            case "생성", "create" -> "만들기";
            case "invite" -> "초대";
            case "동행", "찾기", "find", "recruit" -> "모집";
            case "가입", "참가", "accept", "join" -> "수락";
            case "decline", "deny" -> "거절";
            case "취소", "cancel" -> "초대취소";
            case "invites" -> "초대목록";
            case "탈퇴", "leave" -> "나가기";
            case "kick" -> "추방";
            case "disband" -> "해산";
            case "promote", "transfer" -> "위임";
            case "role" -> "역할";
            case "manage" -> "관리";
            case "말", "chat" -> "채팅";
            case "도움", "help", "?" -> "도움말";
            default -> input;
        };
    }

    static List<String> actions(
            boolean member, boolean leader, boolean offered, boolean sent, boolean full) {
        return ACTIONS.stream()
                .filter(
                        name ->
                                switch (name) {
                                    case "만들기" -> !member;
                                    case "수락", "거절" -> offered;
                                    case "초대취소", "초대목록" -> sent;
                                    case "초대" -> (!member || leader) && !full;
                                    case "관리", "위임", "추방", "해산" -> leader;
                                    case "채팅", "나가기", "역할" -> member;
                                    default -> true;
                                })
                .toList();
    }

    List<String> choices(UUID actor, String rest) {
        String[] words = rest.stripLeading().split(" +", -1);
        var team = service.partyOf(actor);
        boolean leader = team.isPresent() && team.get().leader().equals(actor);
        if (words.length <= 1) {
            if (!words[0].isEmpty() && words[0].matches("[A-Za-z]+"))
                return List.of(
                        "list",
                        "invite",
                        "accept",
                        "decline",
                        "cancel",
                        "invites",
                        "recruit",
                        "create",
                        "chat",
                        "role",
                        "manage",
                        "transfer",
                        "kick",
                        "leave",
                        "disband",
                        "help");
            return actions(
                    team.isPresent(),
                    leader,
                    service.pendingInvite(actor).isPresent(),
                    leader && !service.sent(actor).isEmpty(),
                    team.map(t -> t.members().size() >= PartyService.MAX_MEMBERS).orElse(false));
        }
        String cmd = key(words[0]);
        if (cmd.equals("모집") && words.length >= 2) return DepartureStore.GOALS;
        if (cmd.equals("역할") && words.length == 2)
            return PartyRoles.ROLES.stream()
                    .map(words[1].matches("[A-Za-z]+") ? PartyRoles::key : PartyRoles::label)
                    .toList();
        if ((cmd.equals("관리") || cmd.equals("추방") || cmd.equals("위임")) && !leader) return List.of();
        if (cmd.equals("역할") && !leader) return List.of();
        if (cmd.equals("초대")
                && team.isPresent()
                && (!leader || team.get().members().size() >= PartyService.MAX_MEMBERS))
            return List.of();
        if (cmd.equals("역할") ? words.length != 3 : words.length != 2) return List.of();
        return switch (cmd) {
            case "초대" ->
                    roster.online().stream()
                            .filter(
                                    p ->
                                            !p.uuid().equals(actor)
                                                    && service.partyOf(p.uuid()).isEmpty()
                                                    && service.pendingInvite(p.uuid()).isEmpty())
                            .map(PlayerRef::name)
                            .sorted(String.CASE_INSENSITIVE_ORDER)
                            .toList();
            case "위임", "추방", "역할", "관리" ->
                    service.membersOf(actor).stream()
                            .filter(id -> !id.equals(actor) || cmd.equals("역할"))
                            .map(service::name)
                            .toList();
            case "초대취소" -> service.sent(actor).keySet().stream().map(service::name).toList();
            case "수락", "거절" ->
                    service.pendingInvite(actor)
                            .map(id -> List.of(service.name(id)))
                            .orElse(List.of());
            default -> List.of();
        };
    }

    private int run(Player p, String input) {
        if (input.length() > 256 || input.chars().anyMatch(Character::isISOControl)) {
            api.messages().send(p, "boss.party.invalid");
            return 0;
        }
        String line = input.strip();
        int space = line.indexOf(' ');
        if (key(space < 0 ? line : line.substring(0, space)).equals("모집"))
            return service.board.command(
                    p, space < 0 ? "" : "모집 " + line.substring(space + 1).strip());
        String[] parts = line.split(" +", 4);
        String cmd = key(parts[0]);
        if (cmd.equals("메뉴") && parts.length == 2) {
            new PartyMenu(api, service, roster, notices, queue, chat, p).open(key(parts[1]), "");
            return 1;
        }
        if (PartyMenu.handles(cmd, parts.length)) {
            new PartyMenu(api, service, roster, notices, queue, chat, p)
                    .open(cmd, parts.length == 2 ? parts[1] : "");
            return 1;
        }
        if (cmd.equals("채팅") && space >= 0) {
            chat.send(p, line.substring(space + 1).strip(), null);
            return 1;
        }
        boolean read =
                switch (cmd) {
                    case "수락", "거절", "초대취소", "위임", "추방" -> true;
                    case "역할" -> parts.length > 2;
                    default -> false;
                };
        queue.run(p, () -> service.command(p, read, state -> action(p, parts, state)));
        return 1;
    }

    private CompletableFuture<?> action(Player p, String[] args, PartyManager state) {
        UUID id = p.getUniqueId();
        String cmd = key(args[0]);
        String arg = args.length > 1 ? args[1] : "";
        String other = args.length > 2 ? args[2] : "";
        if (args.length > 3
                || (args.length == 3 && !cmd.equals("역할") && !cmd.equals("초대취소"))
                || (args.length == 2
                        && !List.of("초대", "수락", "거절", "위임", "추방", "역할", "관리", "초대취소")
                                .contains(cmd))) return hint(p, "invalid");
        return switch (cmd) {
            case "만들기" -> submit(p, service.change(CREATE, id, id));
            case "나가기" -> submit(p, service.change(LEAVE, id, id));
            case "해산" -> submit(p, service.change(DISBAND, id, id));
            case "초대" -> {
                if (!arg.matches("[A-Za-z0-9_]{1,16}")) yield hint(p, "usage_invite");
                var match = roster.byName(arg);
                CompletableFuture<Optional<PlayerRef>> lookup =
                        match.isPresent()
                                ? CompletableFuture.completedFuture(match)
                                : api.players().find(arg);
                yield lookup.thenCompose(
                        found -> {
                            if (!p.isOnline()) return CompletableFuture.completedFuture(null);
                            if (found.isEmpty()) {
                                api.messages()
                                        .send(
                                                p,
                                                "boss.party.not_found",
                                                Placeholder.unparsed("player", arg));
                                return CompletableFuture.completedFuture(null);
                            }
                            var target = found.get();
                            return submit(
                                    p,
                                    new PartyChange(
                                            INVITE,
                                            id,
                                            p.getName(),
                                            target.uuid(),
                                            target.name(),
                                            null,
                                            ""));
                        });
            }
            case "수락", "거절" -> {
                var pending = state.invitation(id, System.currentTimeMillis());
                if (pending.isEmpty()) yield hint(p, "error.no_invite");
                var offer = pending.get();
                String name = service.name(offer.from());
                if (!arg.isEmpty() && !offer.token().equals(arg) && !arg.equalsIgnoreCase(name))
                    yield hint(p, "error.no_invite");
                yield submit(
                        p,
                        new PartyChange(
                                cmd.equals("수락") ? ACCEPT : DECLINE,
                                id,
                                p.getName(),
                                offer.from(),
                                name,
                                null,
                                offer.token()));
            }
            case "초대취소" -> {
                for (var entry : state.sent(id).entrySet()) {
                    String name = service.name(entry.getKey());
                    if (!name.equalsIgnoreCase(arg)) continue;
                    String token = entry.getValue().token();
                    if (!other.isEmpty() && !token.equals(other)) yield hint(p, "expired_sent");
                    yield submit(
                            p,
                            new PartyChange(
                                    CANCEL, id, p.getName(), entry.getKey(), name, null, token));
                }
                yield hint(p, "expired_sent");
            }
            case "위임", "추방" -> {
                if (arg.isEmpty()) yield hint(p, cmd.equals("위임") ? "usage_promote" : "usage_kick");
                var target = member(state, id, arg);
                if (target.isEmpty()) yield hint(p, "no_member");
                yield submit(
                        p, service.change(cmd.equals("위임") ? PROMOTE : KICK, id, target.get()));
            }
            case "역할" -> {
                boolean reversed =
                        !other.isEmpty()
                                && PartyRoles.parse(arg).isEmpty()
                                && PartyRoles.parse(other).isPresent();
                var role = PartyRoles.parse(reversed ? other : arg);
                if (role.isEmpty()) yield hint(p, "usage_role");
                var target =
                        other.isEmpty()
                                ? Optional.of(id)
                                : member(state, id, reversed ? arg : other);
                if (target.isEmpty()) yield hint(p, "no_member");
                yield submit(
                        p,
                        new PartyChange(
                                ROLE,
                                id,
                                p.getName(),
                                target.get(),
                                service.name(target.get()),
                                role.get(),
                                ""));
            }
            default -> hint(p, "invalid");
        };
    }

    private Optional<UUID> member(PartyManager state, UUID actor, String name) {
        return state.membersOf(actor).stream()
                .filter(id -> service.name(id).equalsIgnoreCase(name))
                .findFirst();
    }

    private CompletableFuture<Void> submit(Player p, PartyChange change) {
        return service.submit(change).thenAccept(outcome -> notices.feedback(p, change, outcome));
    }

    private CompletableFuture<Void> hint(Player p, String key) {
        api.messages().send(p, "boss.party." + key);
        return CompletableFuture.completedFuture(null);
    }
}
