package wiki.creeper.harbor.core.party;

import static wiki.creeper.harbor.core.party.PartyChange.Kind.*;

import io.papermc.paper.command.brigadier.Commands;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.BiConsumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.group.*;

/** All backends expose the same party commands, including servers without Boss. */
public final class PartyCommands {
    static final List<String> ACTIONS =
            List.of(
                    "목록", "모집", "초대", "수락", "거절", "초대취소", "초대목록", "만들기", "채팅", "역할", "관리", "위임",
                    "추방", "나가기", "해산", "도움말");
    private final HarborApi api;
    private final NetworkParties service;
    private final NetworkRoster roster;
    private final PartyNotices notices;
    private final GroupQueue queue;
    private final BiConsumer<Player, String> chat;

    PartyCommands(
            HarborApi api,
            NetworkParties service,
            NetworkRoster roster,
            PartyNotices notices,
            GroupQueue queue,
            BiConsumer<Player, String> chat) {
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
        if (key(space < 0 ? line : line.substring(0, space)).equals("채팅")) {
            if (space < 0) prompt(p, false);
            else chat.accept(p, line.substring(space + 1).strip());
            return 1;
        }
        String[] parts = line.split(" +", 4);
        boolean read =
                switch (key(parts[0])) {
                    case "", "목록", "수락", "거절", "초대목록", "초대취소", "관리", "위임", "추방" -> true;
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
        switch (cmd) {
            case "", "목록" -> info(p, state);
            case "도움말" -> help(p);
            case "만들기" -> {
                return submit(p, service.change(CREATE, id, id));
            }
            case "나가기" -> {
                return submit(p, service.change(LEAVE, id, id));
            }
            case "해산" -> {
                return submit(p, service.change(DISBAND, id, id));
            }
            case "초대" -> {
                if (arg.isEmpty()) {
                    prompt(p, true);
                    break;
                }
                if (!arg.matches("[A-Za-z0-9_]{1,16}")) return hint(p, "usage_invite");
                var match = roster.byName(arg);
                CompletableFuture<Optional<PlayerRef>> lookup =
                        match.isPresent()
                                ? CompletableFuture.completedFuture(match)
                                : api.players().find(arg);
                return lookup.thenCompose(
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
                if (pending.isEmpty()) return hint(p, "error.no_invite");
                var offer = pending.get();
                String name = service.name(offer.from());
                if (!arg.isEmpty() && !offer.token().equals(arg) && !arg.equalsIgnoreCase(name))
                    return hint(p, "error.no_invite");
                return submit(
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
            case "초대목록" -> invitations(p, state);
            case "초대취소" -> {
                if (arg.isEmpty()) {
                    invitations(p, state);
                    break;
                }
                for (var entry : state.sent(id).entrySet()) {
                    String name = service.name(entry.getKey());
                    if (!name.equalsIgnoreCase(arg)) continue;
                    String token = entry.getValue().token();
                    if (!other.isEmpty() && !token.equals(other)) return hint(p, "expired_sent");
                    return submit(
                            p,
                            new PartyChange(
                                    CANCEL, id, p.getName(), entry.getKey(), name, null, token));
                }
                return hint(p, "expired_sent");
            }
            case "관리" -> {
                if (arg.isEmpty()) {
                    info(p, state);
                    break;
                }
                var target = member(state, id, arg);
                if (target.isEmpty()) return hint(p, "no_member");
                if (state.partyOf(id).filter(t -> t.leader().equals(id)).isEmpty())
                    return hint(p, "error.not_leader");
                String to = service.name(target.get());
                p.sendMessage(roles(to));
                if (!id.equals(target.get()))
                    p.sendMessage(
                            link("promote_button", "위임 " + to, true)
                                    .append(link("kick_button", "추방 " + to, true)));
            }
            case "위임", "추방" -> {
                if (arg.isEmpty())
                    return hint(p, cmd.equals("위임") ? "usage_promote" : "usage_kick");
                var target = member(state, id, arg);
                if (target.isEmpty()) return hint(p, "no_member");
                return submit(
                        p, service.change(cmd.equals("위임") ? PROMOTE : KICK, id, target.get()));
            }
            case "역할" -> {
                if (arg.isEmpty()) {
                    p.sendMessage(roles());
                    break;
                }
                boolean reversed =
                        !other.isEmpty()
                                && PartyRoles.parse(arg).isEmpty()
                                && PartyRoles.parse(other).isPresent();
                var role = PartyRoles.parse(reversed ? other : arg);
                if (role.isEmpty()) return hint(p, "usage_role");
                var target =
                        other.isEmpty()
                                ? Optional.of(id)
                                : member(state, id, reversed ? arg : other);
                if (target.isEmpty()) return hint(p, "no_member");
                return submit(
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
            default -> {
                return hint(p, "invalid");
            }
        }
        return CompletableFuture.completedFuture(null);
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

    private Component link(String key, String action, boolean suggest) {
        String cmd = "/파티 " + action;
        return api.messages()
                .get("boss.party." + key)
                .hoverEvent(Component.text(cmd))
                .clickEvent(suggest ? ClickEvent.suggestCommand(cmd) : GroupButtons.run(cmd));
    }

    private void prompt(Player p, boolean invite) {
        String title = invite ? "invite_button" : "chat_button";
        String help = invite ? "usage_invite" : "usage_chat";
        api.dialogs()
                .afterRegistration()
                .input(
                        p,
                        api.messages().get("boss.party." + title),
                        List.of(api.messages().get("boss.party." + help)),
                        api.messages().get(invite ? "group.nickname" : "group.message"),
                        "",
                        invite ? 16 : 240,
                        false,
                        api.messages().get("group.send"),
                        api.messages().get("group.cancel"),
                        value -> {
                            if (!p.isOnline() || !p.hasPermission("harbor.party")) return;
                            if (value.isEmpty()
                                    || value.chars().anyMatch(Character::isISOControl)) {
                                api.messages().send(p, "boss.party." + help);
                                return;
                            }
                            run(p, (invite ? "초대 " : "채팅 ") + value);
                        });
    }

    private Component roles() {
        return roles("");
    }

    private Component roles(String name) {
        String suffix = name.isEmpty() ? "" : " " + name;
        Component buttons =
                api.messages()
                        .get(
                                name.isEmpty() ? "boss.party.roles" : "boss.party.member_role",
                                Placeholder.unparsed("player", name));
        for (var role : PartyRoles.ROLES) {
            buttons =
                    buttons.appendSpace()
                            .append(
                                    api.messages()
                                            .get("boss.role." + PartyRoles.key(role))
                                            .hoverEvent(
                                                    api.messages()
                                                            .get(
                                                                    "boss.role.desc."
                                                                            + PartyRoles.key(role)))
                                            .clickEvent(
                                                    GroupButtons.run(
                                                            "파티 역할 "
                                                                    + PartyRoles.label(role)
                                                                    + suffix)));
        }
        return buttons;
    }

    private void invitations(Player p, PartyManager state) {
        var list = state.sent(p.getUniqueId());
        if (list.isEmpty()) api.messages().send(p, "boss.party.no_sent");
        list.forEach(
                (target, offer) -> {
                    String name = service.name(target);
                    long seconds =
                            Math.max(
                                    0,
                                    (offer.expiresAt() - System.currentTimeMillis() + 999) / 1000);
                    p.sendMessage(
                            api.messages()
                                    .get(
                                            "boss.party.sent",
                                            Placeholder.unparsed("player", name),
                                            Placeholder.unparsed("seconds", Long.toString(seconds)))
                                    .append(
                                            link(
                                                    "cancel_button",
                                                    "초대취소 " + name + " " + offer.token(),
                                                    false)));
                });
    }

    private void info(Player p, PartyManager state) {
        UUID id = p.getUniqueId();
        var party = state.partyOf(id);
        if (party.isEmpty()) {
            state.invitation(id, System.currentTimeMillis())
                    .ifPresentOrElse(
                            inv -> notices.invitation(p, inv, true),
                            () -> {
                                p.sendMessage(
                                        api.messages()
                                                .get("boss.party.none")
                                                .append(link("create_button", "만들기", false))
                                                .append(link("invite_button", "초대", false)));
                            });
            p.sendMessage(
                    link("board_button", "모집", false).append(link("help_button", "도움말", false)));
            return;
        }
        api.messages()
                .send(
                        p,
                        "boss.party.header",
                        Placeholder.unparsed(
                                "count", Integer.toString(party.get().members().size())),
                        Placeholder.unparsed("max", Integer.toString(PartyService.MAX_MEMBERS)));
        for (UUID member : party.get().players()) {
            String role = state.roleOf(member).map(PartyRoles::key).orElse("none");
            var row =
                    api.messages()
                            .get(
                                    "boss.party.line",
                                    Placeholder.unparsed("player", service.name(member)),
                                    Placeholder.component(
                                            "role", api.messages().get("boss.role." + role)),
                                    Placeholder.unparsed(
                                            "leader",
                                            party.get().leader().equals(member) ? "★" : ""),
                                    Placeholder.component("online", roster.location(member)));
            if (id.equals(party.get().leader()) && !member.equals(id))
                row = row.append(link("manage_button", "관리 " + service.name(member), false));
            p.sendMessage(row);
        }
        Component bar = link("chat_button", "채팅", false).append(link("role_button", "역할", false));
        if (id.equals(party.get().leader())) {
            bar =
                    bar.append(link("invite_button", "초대", false))
                            .append(link("board_button", "모집", false));
            if (!state.sent(id).isEmpty()) bar = bar.append(link("outbox_button", "초대목록", false));
        }
        p.sendMessage(bar.append(link("help_button", "도움말", false)));
        if (!id.equals(party.get().leader())) {
            String leader = roster.backend(party.get().leader()).orElse("");
            if (api.infra().role() == wiki.creeper.harbor.common.config.ServerRole.LOBBY
                    && leader.equals("play"))
                p.sendMessage(
                        api.messages()
                                .get("boss.party.to_play")
                                .clickEvent(GroupButtons.run("출항")));
            else if (api.infra().role() == wiki.creeper.harbor.common.config.ServerRole.MAIN
                    && leader.equals(api.infra().lobbyServer()))
                p.sendMessage(
                        api.messages()
                                .get("boss.party.to_lobby")
                                .clickEvent(GroupButtons.run("로비")));
        }
    }

    private void help(Player p) {
        api.messages().send(p, "boss.party.help_start");
        api.messages().send(p, "boss.party.help_board");
        api.messages().send(p, "boss.party.help_join");
        api.messages().send(p, "boss.party.help_manage");
        api.messages().send(p, "boss.party.help_chat");
        p.sendMessage(roles());
        p.sendMessage(link("list_button", "목록", false).append(link("invite_button", "초대", false)));
    }
}
