package wiki.creeper.harbor.core.party;

import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component;
import static net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed;
import static wiki.creeper.harbor.core.party.PartyChange.Kind.*;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.DialogPage;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.PartyService;
import wiki.creeper.harbor.core.party.PartyManager.Invite;

/** Invitations use the displayed UUID and nonce, never a later occupant of the same row. */
final class PartyInvites {
    private final PartyMenu ui;
    private final Player player;
    private final MessageService messages;

    PartyInvites(PartyMenu ui) {
        this.ui = ui;
        player = ui.player;
        messages = ui.api.messages();
    }

    static long seconds(long expiry, long now) {
        return Math.max(0L, Math.ceilDiv(expiry - now, 1000L));
    }

    void received(PartyManager state, Invite offer, List<Component> body) {
        String leader = ui.service.name(offer.from());
        body.add(
                messages.get(
                        "boss.party.invited",
                        unparsed("player", leader),
                        unparsed(
                                "seconds",
                                Long.toString(
                                        seconds(offer.expiresAt(), System.currentTimeMillis())))));
        state.partyOf(offer.from())
                .ifPresent(
                        team ->
                                body.add(
                                        ui.text(
                                                "inviter",
                                                component(
                                                        "server", ui.roster.location(offer.from())),
                                                unparsed(
                                                        "count",
                                                        Integer.toString(team.members().size())),
                                                unparsed(
                                                        "max",
                                                        Integer.toString(
                                                                PartyService.MAX_MEMBERS)))));
        ui.menu()
                .add(ui.text("accept"), () -> respond(ACCEPT, offer.from(), leader, offer))
                .add(ui.text("decline"), () -> respond(DECLINE, offer.from(), leader, offer))
                .add(ui.text("refresh"), ui::refresh)
                .add(ui.text("help"), ui::help)
                .show(ui.text("received"), body, 2);
    }

    private void respond(PartyChange.Kind action, UUID target, String name, Invite offer) {
        ui.submit(
                new PartyChange(action, ui.id, player.getName(), target, name, null, offer.token()),
                null);
    }

    void sent(int requested) {
        ui.read(
                state -> {
                    var entries =
                            state.sent(ui.id).entrySet().stream()
                                    .sorted(
                                            Comparator.<Map.Entry<UUID, Invite>>comparingLong(
                                                            e -> e.getValue().expiresAt())
                                                    .thenComparing(Map.Entry::getKey))
                                    .toList();
                    var page = DialogPage.of(entries, requested, 6);
                    var menu = ui.menu();
                    long now = System.currentTimeMillis();
                    for (var row : page.items()) {
                        UUID target = row.getKey();
                        String name = ui.service.name(target);
                        var offer = row.getValue();
                        var label =
                                messages.get(
                                        "boss.party.sent",
                                        unparsed("player", name),
                                        unparsed(
                                                "seconds",
                                                Long.toString(seconds(offer.expiresAt(), now))));
                        menu.add(
                                label,
                                ui.text("withdraw"),
                                () ->
                                        ui.api
                                                .dialogs()
                                                .afterRegistration()
                                                .confirm(
                                                        player,
                                                        ui.text("withdraw"),
                                                        List.of(
                                                                ui.text(
                                                                        "withdraw_ask",
                                                                        unparsed("player", name))),
                                                        ui.text("withdraw_yes"),
                                                        ui.text("keep"),
                                                        yes -> {
                                                            if (yes)
                                                                respond(
                                                                        CANCEL, target, name,
                                                                        offer);
                                                            else sent(page.index());
                                                        }));
                    }
                    page.navigation(menu, messages, this::sent);
                    menu.add(ui.text("refresh"), () -> sent(page.index()))
                            .add(ui.text("back"), ui::refresh);
                    menu.show(
                            page.title(messages, ui.text("sent")),
                            List.of(
                                    entries.isEmpty()
                                            ? messages.get("boss.party.no_sent")
                                            : ui.text("outbox_tip")),
                            1);
                });
    }

    void picker(int requested) {
        ui.read(
                state -> {
                    var team = state.partyOf(ui.id);
                    if (team.isPresent() && !team.get().leader().equals(ui.id)) {
                        ui.home(state, messages.get("boss.party.error.not_leader"));
                        return;
                    }
                    if (team.isPresent()
                            && team.get().members().size() >= PartyService.MAX_MEMBERS) {
                        ui.home(state, messages.get("boss.party.error.full"));
                        return;
                    }
                    if (state.invitation(ui.id, System.currentTimeMillis()).isPresent()) {
                        ui.home(state, ui.text("answer_first"));
                        return;
                    }
                    var selection = PartySelection.of(state, ui.id);
                    var sent = state.sent(ui.id);
                    var rows =
                            ui.roster.online().stream()
                                    .filter(
                                            ref ->
                                                    !ref.uuid().equals(ui.id)
                                                            && !sent.containsKey(ref.uuid())
                                                            && !team.map(
                                                                            t ->
                                                                                    t.contains(
                                                                                            ref
                                                                                                    .uuid()))
                                                                    .orElse(false)
                                                            && ui.service
                                                                    .partyOf(ref.uuid())
                                                                    .isEmpty()
                                                            && ui.service
                                                                    .pendingInvite(ref.uuid())
                                                                    .isEmpty())
                                    .sorted(
                                            Comparator.comparing(
                                                    PlayerRef::name, String.CASE_INSENSITIVE_ORDER))
                                    .toList();
                    var page = DialogPage.of(rows, requested, 10);
                    var menu = ui.menu();
                    for (PlayerRef ref : page.items()) {
                        menu.add(
                                Component.text(ref.name()),
                                ui.roster.location(ref.uuid()),
                                () -> invite(ref, selection));
                    }
                    page.navigation(menu, messages, this::picker);
                    menu.add(
                                    ui.text("by_name"),
                                    () -> input(selection, page.index(), Component.empty()))
                            .add(ui.text("refresh"), () -> picker(page.index()))
                            .add(ui.text("back"), ui::refresh);
                    menu.show(
                            page.title(messages, ui.text("invite")),
                            List.of(
                                    rows.isEmpty()
                                            ? ui.text("no_candidates")
                                            : ui.text("invite_tip")),
                            2);
                });
    }

    private void input(PartySelection selection, int page, Component error) {
        ui.api
                .dialogs()
                .afterRegistration()
                .input(
                        player,
                        ui.text("invite"),
                        List.of(error.equals(Component.empty()) ? ui.text("input_tip") : error),
                        messages.get("group.nickname"),
                        "",
                        16,
                        false,
                        ui.text("send"),
                        messages.get("group.cancel"),
                        value -> {
                            if (!ui.available()) return;
                            if (!value.matches("[A-Za-z0-9_]{1,16}")) {
                                input(selection, page, ui.text("bad_name"));
                                return;
                            }
                            var match = ui.roster.byName(value);
                            if (match.isPresent()) invite(match.get(), selection);
                            else
                                input(
                                        selection,
                                        page,
                                        messages.get(
                                                "boss.party.not_found", unparsed("player", value)));
                        },
                        () -> picker(page));
    }

    private void invite(PlayerRef ref, PartySelection selection) {
        ui.submit(
                new PartyChange(INVITE, ui.id, player.getName(), ref.uuid(), ref.name(), null, ""),
                selection);
    }
}
