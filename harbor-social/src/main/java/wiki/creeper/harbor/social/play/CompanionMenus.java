package wiki.creeper.harbor.social.play;

import static wiki.creeper.harbor.social.Social.text;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialPage;
import wiki.creeper.harbor.social.SocialPrompt;

/**
 * The home screen is entirely local: a pending invitation must not wait on a quest history query.
 */
final class CompanionMenus {
    private final Social social;
    private final Companions hub;
    private final BondStore store;
    private final MessageService messages;

    CompanionMenus(Social social, Companions hub, BondStore store) {
        this.social = social;
        this.hub = hub;
        this.store = store;
        messages = social.api().messages();
    }

    private Component msg(String key, TagResolver... args) {
        return messages.get("companions." + key, args);
    }

    private Component bond(String key, TagResolver... args) {
        return messages.get("companion_bonds." + key, args);
    }

    private <T> void read(Player p, CompletableFuture<T> work, Consumer<T> render) {
        new SocialPrompt(social, p)
                .read(
                        work,
                        result -> {
                            if (hub.access(p)) render.accept(result);
                        });
    }

    private DialogMenu menu(Player p) {
        return new DialogMenu(social.api(), p, "harbor.social").guide(GuideTopic.CREW);
    }

    private Runnable home(Player p) {
        return () -> p.performCommand("동행 퀘스트");
    }

    void open(Player p, @Nullable Component notice) {
        if (!hub.access(p)) return;
        UUID id = p.getUniqueId();
        long now = System.currentTimeMillis();
        var session = hub.pairs.session(id, now);
        var menu = menu(p);
        List<Component> body = new ArrayList<>();
        if (notice != null) body.add(notice);
        boolean off = hub.disabled(id);
        if (off) {
            body.add(msg("paused"));
            menu.add(msg("resume"), () -> p.performCommand("동행 퀘스트 켜기"));
        } else if (hub.enabled(p)) {
            sessionControls(p, session, now, body, menu);
        } else body.add(msg("retry"));
        menu.add(msg("today"), () -> p.performCommand("동행 퀘스트 선택"));
        menu.add(msg("records"), () -> p.performCommand("동행 퀘스트 기록"));
        if (!off) {
            menu.add(msg("fishing"), () -> p.performCommand("동행 낚시"));
            menu.add(msg("table"), () -> p.performCommand("동행 식탁"));
        }
        menu.add(msg("friend"), () -> p.performCommand("동행 친밀도"));
        if (session.kind() != Pairing.Kind.SEARCHING && session.kind() != Pairing.Kind.SENT)
            menu.add(messages.get("group.board.refresh"), home(p));
        menu.add(msg("board_back"), () -> p.performCommand("동행"));
        if (!off && hub.enabled(p)) {
            menu.add(msg("pause"), () -> confirmPause(p, session));
        }
        menu.show(msg("title"), body, 2);
    }

    private void sessionControls(
            Player p, Pairing.Session session, long now, List<Component> body, DialogMenu menu) {
        var peerId = session.peer();
        var peer = peerId == null ? null : Bukkit.getPlayer(peerId);
        var name =
                peer == null || !p.canSee(peer) || !peer.canSee(p)
                        ? messages.plainText("companions.unavailable_peer")
                        : peer.getName();
        var who = text("name", name);
        var seconds = text("seconds", session.seconds(now));
        switch (session.kind()) {
            case RECEIVED -> {
                body.add(msg("received", who, seconds));
                body.add(msg("goal_tip"));
                menu.add(msg("accept"), () -> act(p, session, "수락", session.ticket().toString()));
                menu.add(msg("decline"), () -> act(p, session, "거절", session.ticket().toString()));
            }
            case SENT -> {
                body.add(msg("outgoing", who, seconds));
                menu.add(msg("withdraw"), () -> act(p, session, "해제"));
                menu.add(messages.get("group.board.refresh"), home(p));
            }
            case SEARCHING -> {
                body.add(msg("searching", seconds));
                menu.add(msg("stop_search"), () -> act(p, session, "해제"));
                menu.add(messages.get("group.board.refresh"), home(p));
            }
            case PAIRED -> {
                body.add(msg("matched", text("value", name)));
                menu.add(msg("say_hello"), () -> act(p, session, "인사"));
                menu.add(msg("perform"), () -> act(p, session, "연출"));
                menu.add(msg("bond"), () -> profile(p, Objects.requireNonNull(peerId), name));
                menu.add(
                        msg("separate"),
                        () ->
                                menu(p).add(msg("separate"), () -> act(p, session, "해제"))
                                        .add(messages.get("group.cancel"), home(p))
                                        .show(
                                                msg("title"),
                                                List.of(msg("separate_confirm", who)),
                                                2));
            }
            case IDLE -> {
                body.add(msg("start_tip"));
                menu.add(msg("find"), () -> act(p, session, "매칭"));
                menu.add(msg("invite"), () -> p.performCommand("동행 퀘스트 초대"));
            }
        }
    }

    private void confirmPause(Player p, Pairing.Session session) {
        menu(p).add(
                        msg("pause"),
                        () -> {
                            if (!hub.pairs
                                    .session(p.getUniqueId(), System.currentTimeMillis())
                                    .equals(session)) {
                                open(p, msg("changed"));
                                return;
                            }
                            p.performCommand("동행 퀘스트 끄기");
                        })
                .add(messages.get("group.cancel"), home(p))
                .show(msg("title"), List.of(msg("pause_confirm")), 2);
    }

    private void act(Player p, Pairing.Session expected, String... args) {
        if (!hub.access(p)) return;
        var current = hub.pairs.session(p.getUniqueId(), System.currentTimeMillis());
        if (!current.equals(expected) || !hub.enabled(p)) {
            open(p, msg("changed"));
            return;
        }
        hub.session(p, args, result -> open(p, result));
    }

    void nearby(Player p, int requested) {
        if (!hub.access(p) || !hub.enabled(p)) return;
        UUID id = p.getUniqueId();
        var snapshot = hub.pairs.session(id, System.currentTimeMillis());
        if (snapshot.kind() != Pairing.Kind.IDLE) {
            open(p, msg("busy"));
            return;
        }
        var party = social.api().parties().map(service -> service.membersOf(id)).orElse(List.of());
        var peers =
                Bukkit.getOnlinePlayers().stream()
                        .filter(
                                other ->
                                        hub.allowed(p, other, 48)
                                                && !hub.pairs.busy(other.getUniqueId()))
                        .sorted(
                                Comparator.comparing(
                                                (Player other) ->
                                                        !party.contains(other.getUniqueId()))
                                        .thenComparing(
                                                Player::getName, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        var page = SocialPage.of(peers.size(), requested);
        var menu = menu(p);
        List<Component> body = new ArrayList<>();
        body.add(msg(peers.isEmpty() ? "empty" : "nearby_tip"));
        for (var peer : peers.subList(page.first(), page.end())) {
            String name = peer.getName();
            UUID target = peer.getUniqueId();
            menu.add(
                    msg(party.contains(target) ? "party_member" : "nearby", text("name", name)),
                    () -> {
                        var found = Bukkit.getPlayerExact(name);
                        if (found == null || !found.getUniqueId().equals(target))
                            open(p, msg("invalid"));
                        else act(p, snapshot, "초대", name);
                    });
        }
        page.controls(menu, messages, body, n -> nearby(p, n));
        menu.add(messages.get("group.board.refresh"), () -> nearby(p, page.number()));
        menu.add(msg("back"), home(p));
        menu.show(msg("invite"), body, 2);
    }

    void goals(Player p, List<Component> feedback) {
        if (!hub.access(p)) return;
        read(
                p,
                store.quests(p.getUniqueId()),
                quests -> {
                    var menu = menu(p);
                    var body = new ArrayList<>(feedback);
                    body.add(bond("choices", text("arg0", quests.selected())));
                    body.add(msg("goal_reward"));
                    for (var goal : quests.goals()) {
                        Component label =
                                bond(
                                        "row",
                                        text("arg0", goal.slot()),
                                        text(
                                                "arg1",
                                                messages.plainText(
                                                        "companion_bonds.task_" + goal.slot())),
                                        text("arg2", goal.progress()),
                                        text("arg3", goal.goal()),
                                        text(
                                                "arg4",
                                                messages.plainText(
                                                        "companion_bonds." + goal.state())));
                        if (quests.available(goal, BondStore.day())) {
                            menu.add(label, () -> confirmGoal(p, quests, goal, label));
                        } else body.add(label);
                    }
                    menu.add(msg("back"), home(p));
                    menu.show(msg("today"), body, 1);
                });
    }

    private void confirmGoal(
            Player p, BondStore.Quests quests, BondStore.Goal goal, Component label) {
        menu(p).add(
                        msg("choose"),
                        () -> {
                            if (!quests.available(goal, BondStore.day())) {
                                goals(p, List.of(msg("new_day")));
                                return;
                            }
                            p.performCommand("동행 퀘스트 선택 " + goal.slot());
                        })
                .add(messages.get("group.cancel"), () -> goals(p, List.of()))
                .show(msg("today"), List.of(label, msg("goal_confirm")), 2);
    }

    void select(Player p, int slot) {
        read(
                p,
                store.select(p.getUniqueId(), slot),
                rows -> goals(p, rows.stream().<Component>map(Component::text).toList()));
    }

    void history(Player p) {
        read(
                p,
                store.history(p.getUniqueId()),
                rows -> {
                    var body = new ArrayList<Component>();
                    rows.forEach(row -> body.add(Component.text(row)));
                    body.add(bond("extra"));
                    menu(p).add(msg("fishing"), () -> p.performCommand("동행 낚시"))
                            .add(msg("back"), home(p))
                            .show(msg("records"), body, 2);
                });
    }

    void bonds(Player p) {
        if (!hub.access(p)) return;
        read(
                p,
                store.bonds(p.getUniqueId()),
                friends -> {
                    var menu = menu(p);
                    for (var f : friends) {
                        menu.add(
                                bond(
                                        "friend",
                                        text("arg0", f.name()),
                                        text("arg1", f.level()),
                                        text("arg2", f.points())),
                                () -> profile(p, f.id(), f.name()));
                    }
                    menu.add(msg("back"), home(p));
                    menu.show(
                            msg("friend"),
                            List.of(friends.isEmpty() ? bond("empty_friends") : bond("friends")),
                            1);
                });
    }

    void profile(Player p, UUID id, String name) {
        if (!hub.access(p)) return;
        read(
                p,
                store.profile(p.getUniqueId(), id),
                rows -> {
                    var body = new ArrayList<Component>();
                    rows.forEach(row -> body.add(Component.text(row)));
                    menu(p).add(msg("friend"), () -> p.performCommand("동행 친밀도"))
                            .add(msg("back"), home(p))
                            .show(msg("with", text("value", name)), body, 2);
                });
    }
}
