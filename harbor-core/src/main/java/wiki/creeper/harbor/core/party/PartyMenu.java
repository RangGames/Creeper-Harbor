package wiki.creeper.harbor.core.party;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;
import static wiki.creeper.harbor.core.party.PartyChange.Kind.*;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.api.PartyService.Party;
import wiki.creeper.harbor.core.group.GroupQueue;
import wiki.creeper.harbor.core.group.NetworkRoster;

/** One viewer's party screens. Only explicit navigation opens a dialog. */
final class PartyMenu {
    private static final String PERMISSION = "harbor.party";

    final HarborApi api;
    final NetworkParties service;
    final NetworkRoster roster;
    final Player player;
    final UUID id;
    private final PartyNotices notices;
    private final GroupQueue queue;
    private final PartyCommands.Chat chat;
    private final PartyInvites invites;

    PartyMenu(
            HarborApi api,
            NetworkParties service,
            NetworkRoster roster,
            PartyNotices notices,
            GroupQueue queue,
            PartyCommands.Chat chat,
            Player player) {
        this.api = api;
        this.service = service;
        this.roster = roster;
        this.notices = notices;
        this.queue = queue;
        this.chat = chat;
        this.player = player;
        id = player.getUniqueId();
        invites = new PartyInvites(this);
    }

    static boolean handles(String command, int words) {
        return switch (command) {
            case "관리" -> words == 1 || words == 2;
            case "", "목록", "도움말", "초대", "초대목록", "초대취소", "역할", "채팅", "위임", "추방" -> words == 1;
            default -> false;
        };
    }

    void open(String command, String target) {
        switch (command) {
            case "도움말" -> help();
            case "초대목록", "초대취소" -> invites.sent(0);
            case "초대" -> invites.picker(0);
            case "채팅", "나가기", "해산" ->
                    read(
                            state -> {
                                var party = state.partyOf(id);
                                if (party.isEmpty()) {
                                    home(
                                            state,
                                            api.messages().get("boss.party.error.not_in_party"));
                                    return;
                                }
                                var shown = party.get();
                                if (command.equals("채팅")) {
                                    if (shown.members().size() < 2)
                                        home(state, api.messages().get("boss.party.chat_alone"));
                                    else chat(shown);
                                } else if (command.equals("해산") && !shown.leader().equals(id)) {
                                    home(state, api.messages().get("boss.party.error.not_leader"));
                                } else {
                                    confirm(
                                            shown,
                                            PartySelection.of(state, id),
                                            command.equals("해산") ? DISBAND : LEAVE,
                                            id);
                                }
                            });
            case "역할" -> read(state -> roles(state, id));
            case "관리", "위임", "추방" -> read(state -> manage(state, command, target));
            default -> refresh();
        }
    }

    Component text(String key, TagResolver... values) {
        return api.messages().get("party_menu." + key, values);
    }

    DialogMenu menu() {
        return new DialogMenu(api, player, PERMISSION).guide(GuideTopic.PARTY);
    }

    boolean available() {
        return player.isOnline() && !api.players().frozen(id) && player.hasPermission(PERMISSION);
    }

    void refresh() {
        read(state -> home(state, null));
    }

    void read(Consumer<PartyManager> screen) {
        if (!available()) return;
        var pending = api.dialogs().reserve(player);
        queue.run(
                player,
                () ->
                        service.command(
                                player,
                                true,
                                state -> {
                                    if (pending.getAsBoolean() && available()) screen.accept(state);
                                    return CompletableFuture.completedFuture(null);
                                }));
    }

    void submit(PartyChange op, @Nullable PartySelection selection) {
        if (!available()) return;
        var pending = api.dialogs().reserve(player);
        queue.run(
                player,
                () -> {
                    if (!available() || !pending.getAsBoolean())
                        return CompletableFuture.completedFuture(null);
                    return service.submit(op, selection)
                            .thenAccept(
                                    outcome -> {
                                        if (!available()) return;
                                        if (!pending.getAsBoolean()) {
                                            notices.feedback(player, op, outcome);
                                            return;
                                        }
                                        Component result = notices.summary(op, outcome);
                                        read(state -> home(state, result));
                                    });
                });
    }

    void home(PartyManager state, @Nullable Component result) {
        List<Component> body = new ArrayList<>();
        if (result != null) body.add(result);
        var team = state.partyOf(id);
        var selection = PartySelection.of(state, id);
        if (team.isEmpty()) {
            var offer = state.invitation(id, System.currentTimeMillis());
            if (offer.isPresent()) {
                invites.received(state, offer.get(), body);
                return;
            }
            body.add(text("solo"));
            body.add(text("solo_tip"));
            menu().add(text("create"), () -> submit(service.change(CREATE, id, id), selection))
                    .add(text("invite"), () -> invites.picker(0))
                    .add(text("find"), this::board)
                    .add(text("help"), this::help)
                    .add(text("refresh"), this::refresh)
                    .show(text("title"), body, 2);
            return;
        }

        Party party = team.get();
        boolean leader = id.equals(party.leader());
        for (var member : party.players()) body.add(memberLine(state, member, party.leader()));
        var actions = menu();
        if (leader) {
            if (party.members().size() < PartyService.MAX_MEMBERS)
                actions.add(text("invite"), () -> invites.picker(0));
            int count = state.sent(id).size();
            actions.add(
                    text("outbox", unparsed("count", Integer.toString(count))),
                    () -> invites.sent(0));
        } else {
            travel(party.leader())
                    .ifPresent(
                            route ->
                                    actions.add(
                                            text(route.equals("출항") ? "depart" : "lobby"),
                                            () -> follow(party, route)));
        }
        actions.add(text("role"), () -> open("역할", ""));
        if (leader && party.members().size() > 1) actions.add(text("manage"), () -> open("관리", ""));
        actions.add(text("find"), this::board);
        if (party.members().size() > 1) actions.add(text("chat"), () -> chat(party));
        actions.add(text("refresh"), this::refresh)
                .add(text("more"), text("more_tip"), () -> more(party, selection))
                .show(
                        api.messages()
                                .get(
                                        "boss.party.header",
                                        unparsed("count", Integer.toString(party.members().size())),
                                        unparsed(
                                                "max", Integer.toString(PartyService.MAX_MEMBERS))),
                        body,
                        2);
    }

    private Component memberLine(PartyManager state, UUID member, UUID leader) {
        return text(
                "member",
                unparsed("crown", member.equals(leader) ? "★ " : ""),
                unparsed("player", service.name(member)),
                component("self", id.equals(member) ? text("self") : Component.empty()),
                component("role", role(state, member)),
                component("server", roster.location(member)));
    }

    private Component role(PartyManager state, UUID member) {
        return api.messages()
                .get("boss.role." + state.roleOf(member).map(PartyRoles::key).orElse("none"));
    }

    private void board() {
        player.performCommand("동행");
    }

    private Optional<String> travel(UUID leader) {
        String backend = roster.backend(leader).orElse("");
        if (api.infra().role() == ServerRole.LOBBY && backend.equals("play"))
            return Optional.of("출항");
        if (api.infra().role() == ServerRole.MAIN && backend.equals(api.infra().lobbyServer()))
            return Optional.of("로비");
        return Optional.empty();
    }

    private void follow(Party shown, String route) {
        read(
                state -> {
                    if (state.partyOf(id)
                                    .filter(
                                            team ->
                                                    team.id().equals(shown.id())
                                                            && team.leader().equals(shown.leader()))
                                    .isEmpty()
                            || travel(shown.leader()).filter(route::equals).isEmpty()) {
                        home(state, text("moved"));
                        return;
                    }
                    if (route.equals("출항")) {
                        api.messages().send(player, "group.depart");
                        api.proxy().requestDepart(id);
                    } else {
                        api.messages().send(player, "group.returning");
                        var _ =
                                api.proxy()
                                        .requestLobby(id, "party")
                                        .whenComplete(
                                                (move, error) -> {
                                                    if (player.isOnline()
                                                            && (error != null
                                                                    || move == null
                                                                    || !move.ok()))
                                                        api.messages()
                                                                .send(player, "group.move_failed");
                                                });
                    }
                });
    }

    private void more(Party party, PartySelection selection) {
        var actions = menu().add(text("help"), this::help);
        if (player.hasPermission("harbor.social")
                && api.service(CompanionService.class).isPresent())
            actions.add(
                    api.messages().get("companions.board"), () -> player.performCommand("동행 퀘스트"));
        if (!party.leader().equals(id) || party.members().size() > 1)
            actions.add(text("leave"), () -> confirm(party, selection, LEAVE, id));
        if (party.leader().equals(id))
            actions.add(text("disband"), () -> confirm(party, selection, DISBAND, id));
        actions.add(text("back"), this::refresh).show(text("more_title"), List.of(), 2);
    }

    private void manage(PartyManager state, String command, String target) {
        var team = state.partyOf(id);
        if (team.isEmpty() || !team.get().leader().equals(id)) {
            home(
                    state,
                    api.messages()
                            .get(
                                    team.isEmpty()
                                            ? "boss.party.error.not_in_party"
                                            : "boss.party.error.not_leader"));
            return;
        }
        var party = team.get();
        if (!target.isEmpty()) {
            var member =
                    party.players().stream()
                            .filter(u -> service.name(u).equalsIgnoreCase(target))
                            .findFirst();
            if (member.isPresent()) roles(state, member.get());
            else home(state, api.messages().get("boss.party.no_member"));
            return;
        }
        if (party.members().size() == 1) {
            home(state, text("no_members"));
            return;
        }
        var selection = PartySelection.of(state, id);
        var actions = menu();
        for (UUID member : party.players()) {
            if (member.equals(id)) continue;
            actions.add(
                    Component.text(service.name(member)),
                    memberLine(state, member, party.leader()),
                    () -> {
                        switch (command) {
                            case "추방" -> confirm(party, selection, KICK, member);
                            case "위임" -> confirm(party, selection, PROMOTE, member);
                            default -> roles(state, member);
                        }
                    });
        }
        String heading =
                switch (command) {
                    case "추방" -> "kick";
                    case "위임" -> "promote";
                    default -> "manage";
                };
        actions.add(text("back"), this::refresh)
                .show(text(heading), List.of(text("choose_member")), 2);
    }

    private void roles(PartyManager state, UUID target) {
        var team = state.partyOf(id);
        if (team.isEmpty()) {
            home(state, api.messages().get("boss.party.error.not_in_party"));
            return;
        }
        var party = team.get();
        var selection = PartySelection.of(state, id);
        var actions = menu();
        String name = service.name(target);
        for (var role : PartyRoles.ROLES) {
            String key = PartyRoles.key(role);
            Component label = api.messages().get("boss.role." + key);
            boolean selected = state.roleOf(target).filter(role::equals).isPresent();
            actions.add(
                    selected ? text("selected", component("role", label)) : label,
                    api.messages().get("boss.role.desc." + key),
                    () -> {
                        if (selected) refresh();
                        else
                            submit(
                                    new PartyChange(
                                            ROLE, id, player.getName(), target, name, role, ""),
                                    selection);
                    });
        }
        if (!target.equals(id) && party.leader().equals(id)) {
            actions.add(text("members"), () -> open("관리", ""));
            actions.add(text("promote"), () -> confirm(party, selection, PROMOTE, target));
            actions.add(text("kick"), () -> confirm(party, selection, KICK, target));
        }
        actions.add(text("back"), this::refresh)
                .show(
                        id.equals(target)
                                ? text("role")
                                : text("manage_title", unparsed("player", name)),
                        List.of(memberLine(state, target, party.leader()), text("role_tip")),
                        2);
    }

    private void confirm(
            Party party, PartySelection selection, PartyChange.Kind kind, UUID target) {
        String key =
                switch (kind) {
                    case PROMOTE -> "promote";
                    case KICK -> "kick";
                    case LEAVE -> "leave";
                    case DISBAND -> "disband";
                    default -> throw new IllegalArgumentException(kind.name());
                };
        var body = new ArrayList<Component>();
        body.add(
                text(
                        key + "_ask",
                        unparsed("player", service.name(target)),
                        unparsed("count", String.valueOf(party.members().size()))));
        if ((kind == LEAVE || kind == KICK) && party.members().size() <= 2)
            body.add(text("will_disband"));
        if (kind == LEAVE && party.members().size() > 2 && party.leader().equals(id))
            body.add(text("successor", unparsed("player", service.name(party.players().get(1)))));
        if (kind == PROMOTE) body.add(text("will_transfer"));
        api.dialogs()
                .afterRegistration()
                .confirm(
                        player,
                        text(key),
                        body,
                        text(key + "_yes"),
                        api.messages().get("group.cancel"),
                        yes -> {
                            if (!available()) return;
                            if (yes) submit(service.change(kind, id, target), selection);
                            else refresh();
                        });
    }

    private void chat(Party shown) {
        api.dialogs()
                .afterRegistration()
                .input(
                        player,
                        text("chat"),
                        List.of(
                                text(
                                        "chat_tip",
                                        unparsed(
                                                "count",
                                                Integer.toString(shown.members().size())))),
                        api.messages().get("group.message"),
                        "",
                        240,
                        false,
                        api.messages().get("group.send"),
                        api.messages().get("group.cancel"),
                        value -> {
                            if (!available()) return;
                            if (value.isBlank()
                                    || value.length() > 240
                                    || value.chars().anyMatch(Character::isISOControl)) {
                                chat(shown);
                                return;
                            }
                            chat.send(player, value, shown);
                        },
                        this::refresh);
    }

    void help() {
        var actions = menu().add(text("back"), this::refresh).add(text("find"), this::board);
        actions.show(
                text("help_title"),
                List.of(
                        text("help_invite"),
                        text("help_role"),
                        text("help_more"),
                        api.messages().get("boss.party.help_chat")),
                2);
    }
}
