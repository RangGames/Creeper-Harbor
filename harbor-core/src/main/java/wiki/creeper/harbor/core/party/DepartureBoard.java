package wiki.creeper.harbor.core.party;

import static wiki.creeper.harbor.core.party.DepartureStore.*;

import java.util.*;
import java.util.concurrent.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.group.*;
import wiki.creeper.harbor.core.task.Tasks;

/** Main-thread projection and click routing. A delayed view can never authorize a write. */
final class DepartureBoard {
    final HarborApi api;
    final NetworkRoster roster;
    final NetworkParties parties;
    private final DepartureStore store;
    private final Tasks tasks;
    private final GroupQueue queue;
    private final PartyNotices notices;
    private final Logger log;
    private final DepartureChecks checks = new DepartureChecks();
    private final Map<UUID, Set<UUID>> delivered = new HashMap<>();
    private final Map<UUID, Departures.Page> pages = new HashMap<>();
    private List<Entry> listings = List.of();
    private boolean scheduled;
    private long generation;
    private long applied;

    DepartureBoard(
            HarborApi api,
            NetworkRoster roster,
            NetworkParties parties,
            Tasks tasks,
            GroupQueue queue,
            PartyNotices notices,
            Logger log) {
        this.api = api;
        this.roster = roster;
        roster.onChange(this::refreshPages);
        this.parties = parties;
        this.tasks = tasks;
        this.queue = queue;
        this.notices = notices;
        this.log = log;
        store = new DepartureStore(api.redis().sync(), api.infra().serverId());
        api.bus().subscribe(CHANGES, env -> tasks.main().execute(() -> receive(env.payload())));
        schedule();
        var _ =
                tasks.timer(
                        200,
                        200,
                        () -> {
                            if (!listings.isEmpty() || !pages.isEmpty()) schedule();
                        });
    }

    void quit(UUID player) {
        pages.remove(player);
        delivered.remove(player);
        checks.cancel(player);
    }

    // Click callbacks belong to one backend. Reissue pending actions after a transfer.
    void arrived(Player p) {
        UUID id = p.getUniqueId();
        if (!p.hasPermission("harbor.party")) return;
        var _ =
                tasks.supplyAsync(() -> store.hosting(id))
                        .thenComposeAsync(
                                hasPost -> {
                                    if (!hasPost || !p.isOnline())
                                        return CompletableFuture.completedFuture(null);
                                    return refresh().thenRun(() -> remind(p));
                                },
                                tasks.main())
                        .exceptionally(
                                ex -> {
                                    log.warn("Could not restore departure requests", ex);
                                    return null;
                                });
    }

    private void remind(Player p) {
        if (!ready(p)) return;
        UUID id = p.getUniqueId();
        var waiting = listings.stream().filter(e -> !e.posting() && e.leader().equals(id)).toList();
        if (waiting.size() == 1) inform(p, waiting.getFirst());
        else if (!waiting.isEmpty())
            p.sendMessage(
                    api.messages()
                            .get(
                                    "group.board.waiting",
                                    Placeholder.unparsed("count", Integer.toString(waiting.size())))
                            .append(action("open", "")));
    }

    private void inform(Player target, Entry e) {
        if (!delivered.computeIfAbsent(target.getUniqueId(), id -> new HashSet<>()).add(e.token()))
            return;
        target.sendMessage(
                line("incoming", e)
                        .append(action("approve", "초대 " + e.token()))
                        .append(action("deny", "거절 " + e.token()))
                        .append(action("open", "")));
    }

    void rosterChanged() {
        if (!listings.isEmpty() || !pages.isEmpty()) schedule();
    }

    void schedule() {
        if (scheduled) return;
        scheduled = true;
        var _ =
                tasks.later(
                        1,
                        () -> {
                            scheduled = false;
                            var _ =
                                    refresh()
                                            .exceptionally(
                                                    ex -> {
                                                        log.warn(
                                                                "Could not refresh the departure board",
                                                                ex);
                                                        return null;
                                                    });
                        });
    }

    private CompletableFuture<Void> refresh() {
        long revision = ++generation;
        return tasks.supplyAsync(store::list)
                .thenAcceptAsync(
                        result -> {
                            if (revision < applied) return;
                            applied = revision;
                            boolean changed = !result.equals(listings);
                            listings = result;
                            if (changed && !delivered.isEmpty()) {
                                var live = new HashSet<UUID>();
                                for (var entry : result) live.add(entry.token());
                                delivered
                                        .values()
                                        .removeIf(
                                                tokens -> {
                                                    tokens.retainAll(live);
                                                    return tokens.isEmpty();
                                                });
                            }
                            refreshPages();
                        },
                        tasks.main());
    }

    private void refreshPages() {
        if (pages.isEmpty()) return;
        long now = System.currentTimeMillis();
        for (var old : List.copyOf(pages.entrySet())) {
            Player viewer = Bukkit.getPlayer(old.getKey());
            var page = old.getValue();
            if (viewer == null || !page.menu().showing(viewer)) {
                pages.remove(old.getKey());
                continue;
            }
            if (!ready(viewer)) continue;
            // Only redraw this viewer's page. Other leaders' applicants are private.
            if (now - page.shownAt() >= 60000
                    || !page.roster().equals(snapshot(viewer.getUniqueId())))
                show(viewer, page.number());
        }
    }

    record Snapshot(
            List<Entry> posts,
            List<Entry> applicants,
            Map<UUID, Integer> sizes,
            Map<UUID, String> servers,
            @Nullable Entry mine) {}

    private Snapshot snapshot(UUID viewer) {
        var visible = listings.stream().filter(e -> roster.name(e.owner()).isPresent()).toList();
        var posts = visible.stream().filter(Entry::posting).toList();
        var applicants =
                visible.stream().filter(e -> !e.posting() && e.leader().equals(viewer)).toList();
        Map<UUID, Integer> sizes = new HashMap<>();
        Map<UUID, String> servers = new HashMap<>();
        for (var post : posts) {
            sizes.put(post.owner(), parties.membersOf(post.owner()).size());
            servers.put(post.owner(), roster.backend(post.owner()).orElse(""));
        }
        for (var applicant : applicants)
            servers.put(applicant.owner(), roster.backend(applicant.owner()).orElse(""));
        return new Snapshot(
                posts, applicants, Map.copyOf(sizes), Map.copyOf(servers), find(viewer));
    }

    private @Nullable Entry find(UUID id) {
        return listings.stream().filter(e -> e.owner().equals(id)).findFirst().orElse(null);
    }

    private void receive(Update update) {
        schedule();
        var e = update.entry();
        boolean apply = update.kind() == Kind.APPLY;
        if (!apply
                && update.kind() != Kind.DECLINE
                && !(update.kind() == Kind.CANCEL && !e.posting())) return;
        var target = Bukkit.getPlayer(update.kind() == Kind.DECLINE ? e.owner() : e.leader());
        if (target == null || !ready(target)) return;
        if (apply) {
            inform(target, e);
        } else if (update.kind() == Kind.DECLINE) target.sendMessage(line("declined", e));
        else target.sendMessage(line("withdrawn", e));
    }

    private Component action(String key, String cmd) {
        return api.messages()
                .get("group.board." + key)
                .clickEvent(GroupButtons.run(("동행 " + cmd).strip()));
    }

    Component line(String key, Entry e) {
        return api.messages()
                .get(
                        "group.board." + key,
                        Placeholder.unparsed("player", e.name()),
                        Placeholder.unparsed("goal", e.goal()));
    }

    private boolean ready(Player p) {
        return p.isOnline()
                && p.hasPermission("harbor.party")
                && !api.players().frozen(p.getUniqueId())
                && !parties.busy(p.getUniqueId());
    }

    private void show(Player p, int page) {
        if (!ready(p)) return;
        var selected = Departures.show(this, p, snapshot(p.getUniqueId()), page);
        if (selected.menu().showing(p)) {
            pages.put(p.getUniqueId(), selected);
            if (!api.flags().hasPlayer(p.getUniqueId(), "journey/crew")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        p.getUniqueId(), FlagService.Scope.SEASON, "journey/crew");
            }
        }
    }

    private CompletableFuture<Void> info(Player p, String key) {
        if (p.isOnline()) api.messages().send(p, "group.board." + key);
        return CompletableFuture.completedFuture(null);
    }

    List<String> choices(UUID viewer, String text) {
        var companion =
                api.service(wiki.creeper.harbor.core.api.CompanionService.class).orElse(null);
        var actor = org.bukkit.Bukkit.getPlayer(viewer);
        if (companion != null && actor != null && actor.hasPermission("harbor.social")) {
            if (!text.contains(" "))
                return java.util.stream.Stream.concat(
                                List.of("목록", "모집", "신청", "초대", "거절", "취소").stream(),
                                companion.actions().stream())
                        .toList();
            if (companion.actions().contains(text.split(" ", 2)[0]))
                return companion.choices(viewer, text);
        }
        String[] parts = text.split(" ", 2);
        if (parts.length == 1) return List.of("목록", "모집", "신청", "초대", "거절", "취소");
        if (parts[0].equals("모집")) return GOALS;
        boolean applying = parts[0].equals("신청");
        if (!applying && !Set.of("초대", "거절").contains(parts[0])) return List.of();
        return listings.stream()
                .filter(
                        e ->
                                applying
                                        ? e.posting() && !e.owner().equals(viewer)
                                        : !e.posting() && e.leader().equals(viewer))
                .filter(e -> roster.name(e.owner()).isPresent())
                .map(Entry::name)
                .toList();
    }

    int command(Player p, String text) {
        String line = text.strip();
        if (!ready(p)) {
            var _ = info(p, "busy");
            return 0;
        }
        var companion =
                api.service(wiki.creeper.harbor.core.api.CompanionService.class).orElse(null);
        if (companion != null
                && p.hasPermission("harbor.social")
                && companion.actions().contains(line.split(" ", 2)[0])) {
            companion.command(p, line);
            return 1;
        }
        boolean stopped = line.equals("취소") && checks.cancel(p.getUniqueId());
        queue.run(
                p,
                () -> {
                    if (line.isEmpty() || line.equals("목록"))
                        return refresh().thenRun(() -> show(p, 0));
                    if (line.equals("취소")) {
                        if (stopped) return info(p, "cancel_pending");
                        return refresh()
                                .thenCompose(
                                        ignored -> {
                                            var mine = find(p.getUniqueId());
                                            if (mine == null) return info(p, "empty");
                                            return write(p, Kind.CANCEL, mine);
                                        });
                    }
                    String[] args = line.split("\\s+", 2);
                    if (args.length != 2) return info(p, "usage");
                    String value = args[1];
                    if (args[0].equals("모집"))
                        return GOALS.contains(value)
                                ? write(
                                        p,
                                        Kind.POST,
                                        Entry.post(
                                                p.getUniqueId(),
                                                p.getName(),
                                                value,
                                                System.currentTimeMillis()))
                                : info(p, "usage");
                    if (!Set.of("신청", "초대", "거절").contains(args[0])) return info(p, "usage");
                    // A name entered immediately after a remote change may be ahead of the local
                    // projection.
                    return refresh()
                            .thenCompose(
                                    v -> {
                                        for (var e : listings) {
                                            if (!e.name().equalsIgnoreCase(value)
                                                    && !e.token().toString().equals(value))
                                                continue;
                                            if (args[0].equals("신청")
                                                    && e.posting()
                                                    && roster.name(e.owner()).isPresent())
                                                return write(
                                                        p,
                                                        Kind.APPLY,
                                                        e.apply(p.getUniqueId(), p.getName()));
                                            if (!e.posting() && e.leader().equals(p.getUniqueId()))
                                                return switch (args[0]) {
                                                    case "초대" -> approve(p, e);
                                                    case "거절" -> write(p, Kind.DECLINE, e);
                                                    default -> info(p, "stale");
                                                };
                                        }
                                        return info(p, "stale");
                                    });
                });
        return 1;
    }

    void page(Player p, int page) {
        if (!ready(p)) {
            var _ = info(p, "busy");
            return;
        }
        show(p, page);
    }

    void click(Player p, String action, Entry e) {
        if (!ready(p)) {
            var _ = info(p, "busy");
            return;
        }
        if (action.equals("취소")) checks.cancel(p.getUniqueId());
        queue.run(
                p,
                () ->
                        switch (action) {
                            case "초대" -> approve(p, e);
                            case "거절" -> write(p, Kind.DECLINE, e);
                            case "신청" ->
                                    write(p, Kind.APPLY, e.apply(p.getUniqueId(), p.getName()));
                            case "취소" -> write(p, Kind.CANCEL, e);
                            default -> info(p, "usage");
                        });
    }

    private CompletableFuture<Void> approve(Player p, Entry e) {
        if (!ready(p) || !p.getUniqueId().equals(e.leader()) || e.posting())
            return info(p, "stale");
        var op =
                new PartyChange(
                        PartyChange.Kind.INVITE,
                        p.getUniqueId(),
                        p.getName(),
                        e.owner(),
                        e.name(),
                        null,
                        e.token().toString());
        return parties.submit(op)
                .thenAccept(
                        result -> {
                            if (p.isOnline()) notices.feedback(p, op, result);
                            schedule();
                        });
    }

    private CompletableFuture<Void> write(Player p, Kind kind, Entry e) {
        UUID actor = p.getUniqueId();
        if (!ready(p)) return info(p, "busy");
        Object ticket = kind == Kind.APPLY ? checks.start(actor) : null;
        return tasks.supplyAsync(
                        () -> {
                            if (ticket != null) {
                                boolean allowed;
                                try {
                                    allowed =
                                            !actor.equals(e.leader())
                                                    && parties.allowed(actor, e.leader());
                                } catch (RuntimeException ex) {
                                    checks.finish(actor, ticket);
                                    throw ex;
                                }
                                if (!checks.finish(actor, ticket)) return "superseded";
                                if (!allowed) return "unavailable";
                            }
                            return store.change(actor, kind, e);
                        })
                .thenComposeAsync(
                        result -> {
                            if (result.equals("superseded"))
                                return CompletableFuture.completedFuture(null);
                            if (!result.equals("ok")) return info(p, result);
                            if (p.isOnline())
                                p.sendMessage(
                                        line(
                                                switch (kind) {
                                                    case POST -> "posted";
                                                    case APPLY -> "applied";
                                                    case CANCEL -> "cancelled";
                                                    case DECLINE -> "rejected";
                                                },
                                                e));
                            return refresh();
                        },
                        tasks.main());
    }
}
