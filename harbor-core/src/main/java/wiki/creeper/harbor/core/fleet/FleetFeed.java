package wiki.creeper.harbor.core.fleet;

import static wiki.creeper.harbor.core.fleet.FleetStore.*;

import java.sql.*;
import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.gson.GsonComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.task.Tasks;

/** Build recipient lists inside the membership transaction, deliver only after commit. */
final class FleetFeed {
    record Post(
            List<String> targets,
            String text,
            @Nullable String rich,
            @Nullable String action,
            @Nullable String name,
            @Nullable String ticket) {
        Component message() {
            if (rich != null) {
                try {
                    return GsonComponentSerializer.gson().deserialize(rich);
                } catch (RuntimeException ignored) {
                    /* Keep plain text compatible with older backends. */
                }
            }
            var line = FleetText.plain(text);
            if (action == null || name == null || ticket == null) return line;
            return FleetScreen.buttons(line, action, name, ticket);
        }
    }

    record Refresh(List<String> players, boolean badges) {}

    record Done(Reply reply, @Nullable Post post, @Nullable Refresh refresh) {}

    private static final Channel<Post> POSTS = new Channel<>("harbor:social", Post.class);
    private static final Channel<Refresh> UPDATES = new Channel<>("harbor:social", Refresh.class);
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final FleetScreen screen;
    private final FleetSuggestions suggestions;

    FleetFeed(
            HarborApi api,
            Tasks tasks,
            Logger log,
            FleetScreen screen,
            FleetSuggestions suggestions) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.screen = screen;
        this.suggestions = suggestions;
        api.bus()
                .subscribe(
                        POSTS,
                        env -> {
                            if (!env.server().equals(api.infra().serverId()))
                                tasks.main().execute(() -> deliver(env.payload()));
                        });
        api.bus()
                .subscribe(
                        UPDATES,
                        env -> {
                            if (!env.server().equals(api.infra().serverId()))
                                tasks.main().execute(() -> update(env.payload()));
                        });
    }

    private static void deliver(Post post) {
        Component line = null;
        for (String id : post.targets()) {
            Player p = Bukkit.getPlayer(UUID.fromString(id));
            if (p == null || !p.isOnline()) continue;
            if (line == null) line = post.message();
            p.sendMessage(line);
        }
    }

    private void update(Refresh change) {
        suggestions.invalidate();
        for (String id : change.players()) screen.refresh(UUID.fromString(id));
    }

    void refresh(Refresh change) {
        update(change);
        api.bus().publish(UPDATES, change);
        if (change.badges())
            api.bus().publish(FleetPixels.CHANGES, new FleetPixels.FleetBadgeChanged());
    }

    void send(Player sender, Done done) {
        var refresh = done.refresh();
        if (refresh != null) refresh(refresh);
        var post = done.post();
        if (post == null) return;
        deliver(post);
        var _ =
                api.bus()
                        .publishChecked(POSTS, post)
                        .orTimeout(3, TimeUnit.SECONDS)
                        .whenCompleteAsync(
                                (count, failure) -> {
                                    if (failure != null || count == null || count == 0) {
                                        log.warn(
                                                "Fleet notice could not reach the network",
                                                failure);
                                        if (sender.isOnline())
                                            sender.sendMessage(FleetText.line("delivery"));
                                    }
                                },
                                tasks.main());
    }

    private static List<String> recipients(Connection c, UUID fleet, UUID actor, boolean officers)
            throws SQLException {
        return lines(
                c,
                "SELECT uuid FROM social_crew t WHERE fleet=? AND grade>=? AND NOT EXISTS (SELECT 1 FROM social_block b WHERE (b.owner=t.uuid AND b.target=?) OR (b.target=t.uuid AND b.owner=?)) FOR UPDATE",
                fleet,
                officers ? 3 : 0,
                actor,
                actor);
    }

    static Done execute(
            Connection c,
            Action a,
            FleetDock port,
            @Nullable SqlConsumer mail,
            String sender,
            Component head)
            throws SQLException {
        String cmd = a.cmd();
        UUID actor = a.who();
        boolean dissolving = cmd.equals("해산") && a.arg().equals("확정");
        boolean leaving = cmd.equals("탈퇴") || dissolving;
        Crew before = leaving ? get(c, actor, true) : null;
        List<String> former =
                before == null
                        ? List.of()
                        : lines(
                                c,
                                "SELECT uuid FROM social_crew WHERE fleet=? FOR UPDATE",
                                before.id());
        String decided = cmd.equals("초대거절") ? FleetRequests.single(c, a) : a.arg();
        Reply reply = act(c, a, port, mail);
        if (reply.visit() != null || reply.leader() != null || cmd.equals("응원"))
            return new Done(reply, null, null);
        if (cmd.equals("가입") && reply.refresh() < 0) {
            UUID id =
                    UUID.fromString(
                            one(c, "SELECT id FROM social_fleet WHERE name=? FOR UPDATE", a.arg()));
            var admins = recipients(c, id, actor, true);
            String stamp = FleetRequests.token(id, a.now() + 24 * HOUR);
            var notice =
                    new Post(
                            admins, FleetText.text("applicant", sender), null, "신청", sender, stamp);
            return new Done(reply, notice, new Refresh(admins, false));
        }
        if (cmd.equals("초대거절") || cmd.equals("신청취소")) {
            String fleetName = decided;
            UUID fleetId =
                    UUID.fromString(
                            one(
                                    c,
                                    "SELECT id FROM social_fleet WHERE name=? FOR UPDATE",
                                    fleetName));
            var officers = recipients(c, fleetId, actor, true);
            var label = cmd.equals("초대거절") ? "declined_member" : "withdrew_member";
            var post = new Post(officers, FleetText.text(label, sender), null, null, null, null);
            List<String> affected = new ArrayList<>(officers);
            affected.add(actor.toString());
            return new Done(reply, post, new Refresh(List.copyOf(affected), false));
        }
        Crew m = Objects.requireNonNull(leaving ? before : get(c, actor, false));
        UUID id = m.id();
        boolean badge = List.of("가입", "수락", "승인", "탈퇴", "추방", "문양저장", "해산").contains(cmd);
        if (cmd.equals("채팅")) {
            String body = (a.arg() + " " + a.detail()).trim();
            wiki.creeper.harbor.core.playerlog.PlayerLogs.get()
                    .chatInTx(
                            c,
                            actor,
                            wiki.creeper.harbor.common.chat.ChatChannel.FLEET,
                            "fleet=" + id + " name=" + m.name(),
                            body);
            var line =
                    FleetText.line("chat_prefix", m.name())
                            .append(FleetPixels.render(m.badge()))
                            .append(head)
                            .append(Component.text(sender, NamedTextColor.WHITE))
                            .append(Component.text(": " + body));
            return new Done(
                    reply,
                    new Post(
                            recipients(c, id, actor, false),
                            FleetText.text("broadcast", m.name(), cmd, sender, body),
                            GsonComponentSerializer.gson().serialize(line),
                            null,
                            null,
                            null),
                    null);
        }
        UUID person = a.target();
        if (FleetRequests.OFFICER.contains(cmd) && !cmd.equals("승인")) {
            String label =
                    switch (cmd) {
                        case "초대" -> "incoming";
                        case "초대취소" -> "revoked";
                        default -> "refused";
                    };
            String to = Objects.requireNonNull(person).toString();
            boolean invite = cmd.equals("초대");
            var notice =
                    new Post(
                            List.of(to),
                            FleetText.text(label, m.name(), sender),
                            null,
                            invite ? "초대장" : null,
                            m.name(),
                            FleetRequests.token(id, a.now() + 24 * HOUR));
            return new Done(reply, notice, new Refresh(List.of(to), false));
        }
        List<String> members =
                leaving
                        ? former
                        : lines(c, "SELECT uuid FROM social_crew WHERE fleet=? FOR UPDATE", id);
        Set<String> affected = new HashSet<>(members);
        if (person != null) affected.add(person.toString());
        var change = new Refresh(List.copyOf(affected), badge);
        String body =
                switch (cmd) {
                    case "가입", "수락" -> FleetText.text("welcome", sender);
                    case "승인" -> FleetText.text("welcome", a.arg());
                    case "탈퇴" -> FleetText.text("departed", sender);
                    case "추방" -> FleetText.text("expelled", a.arg(), a.detail());
                    case "공지" -> (a.arg() + " " + a.detail()).trim();
                    case "위임" -> FleetText.text("captain_changed", a.arg());
                    case "승계" -> FleetText.text("captain_changed", sender);
                    case "직책", "해산", "원정", "축제", "버프", "공개", "모집" -> reply.text();
                    default -> "";
                };
        if (body.isEmpty()) return new Done(reply, null, change);
        Set<String> audience =
                new LinkedHashSet<>(dissolving ? members : recipients(c, id, actor, false));
        if (person != null) audience.add(person.toString());
        audience.remove(actor.toString());
        boolean trip = cmd.equals("원정") && a.arg().equals("모집");
        return new Done(
                reply,
                new Post(
                        List.copyOf(audience),
                        FleetText.text("broadcast", m.name(), cmd, sender, body),
                        null,
                        trip ? "원정대" : null,
                        sender,
                        trip ? FleetRequests.token(id, a.now() + 600000L) : null),
                change);
    }
}
