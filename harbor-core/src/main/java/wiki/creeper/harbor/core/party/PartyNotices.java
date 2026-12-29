package wiki.creeper.harbor.core.party;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.group.GroupButtons;
import wiki.creeper.harbor.core.party.PartyManager.Invite;

/** Resolve callbacks on the receiving Paper server, never in the sending server's serializer. */
final class PartyNotices {
    private final HarborApi api;
    private final NetworkParties service;
    private final Map<UUID, String> shown = new HashMap<>();

    PartyNotices(HarborApi api, NetworkParties service) {
        this.api = api;
        this.service = service;
    }

    void quit(UUID id) {
        shown.remove(id);
    }

    private Component button(String key, String command) {
        return api.messages()
                .get("boss.party." + key)
                .clickEvent(GroupButtons.run("/파티 " + command));
    }

    void invitation(Player p, Invite invite) {
        long seconds = (invite.expiresAt() - System.currentTimeMillis() + 999) / 1000;
        if (seconds <= 0 || !p.isOnline() || api.players().frozen(p.getUniqueId())) return;
        if (invite.token().equals(shown.put(p.getUniqueId(), invite.token()))) return;
        p.sendMessage(
                api.messages()
                        .get(
                                "boss.party.invited",
                                Placeholder.unparsed("player", service.name(invite.from())),
                                Placeholder.unparsed("seconds", Long.toString(seconds)))
                        .append(
                                api.messages()
                                        .get("party_menu.reopen")
                                        .clickEvent(GroupButtons.run("파티"))));
    }

    private void other(UUID id, String key, String player) {
        Player p = Bukkit.getPlayer(id);
        if (p != null)
            api.messages().send(p, "boss.party." + key, Placeholder.unparsed("player", player));
    }

    private Component role(PartyChange change) {
        return api.messages()
                .get("boss.role." + PartyRoles.key(Objects.requireNonNull(change.role())));
    }

    private void changed(UUID id, PartyChange op) {
        Player p = Bukkit.getPlayer(id);
        if (p == null) return;
        if (op.kind() == PartyChange.Kind.PROMOTE) other(id, "promoted", op.targetName());
        else
            api.messages()
                    .send(
                            p,
                            "boss.party.role_set",
                            Placeholder.unparsed("player", op.targetName()),
                            Placeholder.component("role", role(op)));
    }

    void notifyOthers(PartyStore.Commit commit) {
        PartyChange op = commit.change();
        UUID actor = op.actor();
        commit.withdrawn()
                .forEach((guest, leader) -> other(guest, "closed_invite", service.name(leader)));
        var team = service.membersOf(actor);
        switch (op.kind()) {
            case INVITE -> {
                Player guest = Bukkit.getPlayer(op.target());
                if (guest != null)
                    service.invitation(op.target())
                            .filter(i -> i.from().equals(actor))
                            .ifPresent(i -> invitation(guest, i));
            }
            case DECLINE -> other(op.target(), "declined_other", op.name());
            case CANCEL -> other(op.target(), "cancelled_other", op.name());
            case ACCEPT, EXPEDITION -> {
                for (UUID id : team) if (!id.equals(actor)) other(id, "joined_other", op.name());
            }
            case LEAVE, DROP, KICK -> {
                boolean kick = op.kind() == PartyChange.Kind.KICK;
                UUID removed = kick ? op.target() : actor;
                if (kick) other(removed, "kicked_you", op.name());
                for (UUID id : commit.previous()) {
                    if (id.equals(removed) || id.equals(actor)) continue;
                    other(
                            id,
                            kick ? "kicked_other" : "left_other",
                            kick ? op.targetName() : op.name());
                    if (commit.previous().size() <= 2) other(id, "auto_disband", "");
                    else if (!kick && actor.equals(commit.previous().getFirst()))
                        service.partyOf(id)
                                .ifPresent(
                                        party ->
                                                other(
                                                        id,
                                                        "promoted",
                                                        service.name(party.leader())));
                }
            }
            case DISBAND -> {
                for (UUID id : commit.previous())
                    if (!id.equals(actor)) other(id, "disbanded", op.name());
            }
            case PROMOTE, ROLE -> {
                for (UUID id : team) if (!id.equals(actor)) changed(id, op);
            }
            default -> {}
        }
    }

    Component summary(PartyChange op, PartyStore.Outcome outcome) {
        var result = outcome.result();
        String problem = outcome.problem();
        if (problem != null)
            return api.messages()
                    .get("boss.party." + problem, Placeholder.unparsed("player", op.targetName()));
        if (result != PartyService.Result.OK)
            return api.messages().get("boss.party.error." + result.name().toLowerCase(Locale.ROOT));
        if (op.kind() == PartyChange.Kind.ROLE)
            return api.messages()
                    .get(
                            "boss.party.role_set",
                            Placeholder.unparsed("player", op.targetName()),
                            Placeholder.component("role", role(op)));
        String key =
                switch (op.kind()) {
                    case CREATE -> "created";
                    case INVITE -> "invite_sent";
                    case ACCEPT, EXPEDITION -> "joined";
                    case DECLINE -> "declined";
                    case CANCEL -> "cancelled";
                    case LEAVE, DROP -> "left";
                    case KICK -> "kicked";
                    case DISBAND -> "disbanded";
                    case PROMOTE -> "promoted";
                    case ROLE -> "role_set";
                };
        return api.messages()
                .get("boss.party." + key, Placeholder.unparsed("player", op.targetName()));
    }

    void feedback(Player player, PartyChange op, PartyStore.Outcome outcome) {
        if (!player.isOnline()) return;
        Component line = summary(op, outcome);
        if (outcome.result() != PartyService.Result.OK) {
            player.sendMessage(line);
            return;
        }
        if (op.kind() == PartyChange.Kind.INVITE) {
            var invite = service.invitation(op.target());
            if (invite.isPresent())
                line =
                        line.append(
                                button(
                                        "cancel_button",
                                        "초대취소 " + op.targetName() + " " + invite.get().token()));
        } else if (op.kind() == PartyChange.Kind.CREATE || op.kind() == PartyChange.Kind.ACCEPT) {
            line = line.append(button("list_button", "목록"));
            if (op.kind() == PartyChange.Kind.ACCEPT
                    && player.hasPermission("harbor.social")
                    && player.hasPermission("harbor.party")
                    && api.service(CompanionService.class).isPresent())
                line =
                        line.appendSpace()
                                .append(
                                        api.messages()
                                                .get("companions.board")
                                                .clickEvent(GroupButtons.run("동행 퀘스트")));
        }
        player.sendMessage(line);
        if (op.kind() == PartyChange.Kind.KICK && service.partyOf(op.actor()).isEmpty())
            other(op.actor(), "auto_disband", "");
    }
}
