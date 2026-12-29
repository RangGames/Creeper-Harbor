package wiki.creeper.harbor.social.play;

import static wiki.creeper.harbor.social.Social.text;

import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.stream.Collectors;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.fishing.api.CatchSource;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialPage;

/** Optional, main-thread co-op encounter after a successful rod catch (proposed). */
public final class TeamFishing {
    private static final String PREFIX = "team_fishing.";
    private final Social social;
    private final Companions hub;
    private final Map<UUID, TeamHaul> offers = new HashMap<>();
    private final Map<UUID, TeamHaul> active = new HashMap<>();
    private final Map<UUID, Long> cooldown = new HashMap<>();
    private boolean enabled;

    private final BondStore store;

    public TeamFishing(Social social, Companions hub, BondStore store) {
        this.store = store;
        this.social = social;
        this.hub = hub;
    }

    public void register(ModuleContext ctx) {
        if (!Bukkit.getPluginManager().isPluginEnabled("Harbor-Fishing")) return;
        enabled = true;
        ctx.listen(new Hook(this));
        var _ = ctx.tasks().timer(10, 10, this::tick);
    }

    record Hook(TeamFishing fishing) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
        public void caught(FishCaughtEvent event) {
            if (event.source() == CatchSource.ROD && !event.capped() && !event.released()) {
                fishing.offer(event.getPlayer(), event.fish().name());
            }
        }
    }

    public void close() {
        enabled = false;
        active.clear();
        offers.clear();
        cooldown.clear();
    }

    public void quit(UUID actor) {
        offers.remove(actor);
        leave(actor);
    }

    private void leave(UUID actor) {
        TeamHaul haul = active.get(actor);
        if (haul == null) return;
        if (haul.leaveLobby(actor)) {
            active.remove(actor);
            tellCrew(haul);
        } else end(haul, "ended");
    }

    private Component msg(String key, TagResolver... tags) {
        return social.api().messages().get(PREFIX + key, tags);
    }

    private Component link(String key, String command) {
        return msg(key).clickEvent(ClickEvent.runCommand("/동행 낚시 " + command));
    }

    private boolean available(Player p) {
        return p.isOnline()
                && !p.isDead()
                && p.hasPermission("harbor.social")
                && !social.api().players().frozen(p.getUniqueId());
    }

    private void offer(Player p, String species) {
        long now = System.currentTimeMillis();
        UUID id = p.getUniqueId();
        if (!enabled
                || !available(p)
                || !hub.enabled(p)
                || cooldown.getOrDefault(id, 0L) > now
                || active.containsKey(id)
                || offers.containsKey(id)) return;
        Balance b = social.api().content().snapshot().single(Balance.TYPE);
        if (ThreadLocalRandom.current().nextInt(100) >= b.integer(PREFIX + "chance_percent", 12))
            return;
        int range = Math.clamp(b.integer(PREFIX + "radius", 24), 4, 64);
        long window = Math.clamp(b.integer(PREFIX + "recruit_seconds", 30), 10, 120) * 1000L;
        long round = Math.clamp(b.integer(PREFIX + "round_seconds", 15), 5, 60) * 1000L;
        var haul = new TeamHaul(id, species, range, now + window, round);
        if (nearby(p, haul).isEmpty()) return;
        offers.put(id, haul);
        cooldown.put(
                id,
                now + 1000L * Math.clamp(b.integer(PREFIX + "cooldown_seconds", 120), 30, 3600));
        prompt(p, haul, now);
    }

    private void prompt(Player p, TeamHaul haul, long now) {
        p.sendMessage(
                msg("found", text("fish", haul.species), text("seconds", haul.seconds(now)))
                        .append(link("recruit", "모집 " + haul.token)));
    }

    private boolean paired(Player a, Player b, int range) {
        return a.canSee(b) && b.canSee(a) && hub.allowed(a, b, range);
    }

    private List<Player> nearby(Player host, TeamHaul haul) {
        return host
                .getWorld()
                .getNearbyPlayers(Objects.requireNonNull(host.getLocation()), haul.radius)
                .stream()
                .filter(
                        p ->
                                !p.getUniqueId().equals(host.getUniqueId())
                                        && !active.containsKey(p.getUniqueId())
                                        && available(p)
                                        && paired(host, p, haul.radius))
                .toList();
    }

    /** Check every pair, including existing helpers. No hidden participant is announced. */
    private List<Player> members(TeamHaul haul, @Nullable Player applicant) {
        List<Player> team = new ArrayList<>();
        for (UUID id : haul.crew()) {
            Player p = Bukkit.getPlayer(id);
            if (p == null || !available(p) || active.get(id) != haul) return List.of();
            if (applicant != null && !paired(p, applicant, haul.radius)) return List.of();
            for (Player peer : team) if (!paired(peer, p, haul.radius)) return List.of();
            team.add(p);
        }
        return team;
    }

    private void announce(Player p, TeamHaul haul, Player host, long now) {
        p.sendMessage(
                msg(
                                "announcement",
                                text("name", host.getName()),
                                text("fish", haul.species),
                                text("count", haul.crew().size()),
                                text("seconds", haul.seconds(now)))
                        .append(link("join", "참가 " + host.getName() + " " + haul.token)));
    }

    private Runnable action(Player p, TeamHaul haul, String command) {
        String ticket = haul.token;
        int stage = haul.stage();
        return () -> {
            var current = active.get(p.getUniqueId());
            if (current == null || !current.current(ticket, stage, System.currentTimeMillis())) {
                notice(p, "stale");
                return;
            }
            p.performCommand("동행 낚시 " + command);
        };
    }

    private void show(Player p, TeamHaul haul, long now, @Nullable String feedback) {
        if (!hub.access(p) || !hub.enabled(p)) return;
        UUID id = p.getUniqueId();
        var menu = new DialogMenu(social.api(), p, "harbor.social");
        List<Component> body = new ArrayList<>();
        if (feedback != null) body.add(msg(feedback));
        if (haul.recruiting()) {
            body.add(
                    msg(
                            "lobby",
                            text("count", haul.crew().size()),
                            text("seconds", haul.seconds(now)),
                            text("radius", haul.radius),
                            text("fish", haul.species)));
            if (haul.host().equals(id) && haul.crew().size() > 1) {
                menu.add(msg("begin"), action(p, haul, "시작 " + haul.token));
            } else body.add(msg(haul.host().equals(id) ? "waiting_host" : "waiting_helper"));
        } else if (haul.waiting(id)) {
            body.add(msg("ready"));
        } else {
            String role = "role" + haul.role(id) + ".";
            String command = "행동 " + haul.token + " " + haul.stage() + " ";
            body.add(
                    msg("prompt", text("stage", haul.stage()), text("seconds", haul.seconds(now))));
            body.add(msg(role + "ask" + haul.target(id)));
            menu.add(msg(role + "do0"), action(p, haul, command + "0"));
            menu.add(msg(role + "do1"), action(p, haul, command + "1"));
        }
        menu.add(
                social.api().messages().get("group.board.refresh"),
                () -> p.performCommand("동행 낚시"));
        if (haul.recruiting() && !haul.host().equals(id)) {
            menu.add(msg("leave"), action(p, haul, "취소 " + haul.token));
        } else {
            Runnable cancel = action(p, haul, "취소 " + haul.token);
            menu.add(
                    msg("stop"),
                    () ->
                            new DialogMenu(social.api(), p, "harbor.social")
                                    .add(msg("stop"), cancel)
                                    .add(msg("continue"), () -> p.performCommand("동행 낚시"))
                                    .show(msg("title"), List.of(msg("stop_tip")), 2));
        }
        menu.show(msg("title"), body, 2);
    }

    private void notice(Player p, String key) {
        if (!hub.access(p)) return;
        var menu = new DialogMenu(social.api(), p, "harbor.social");
        if (enabled)
            menu.add(
                    social.api().messages().get("group.board.refresh"),
                    () -> p.performCommand("동행 낚시"));
        menu.add(social.api().messages().get("companions.back"), () -> p.performCommand("동행 퀘스트"));
        menu.show(msg("title"), List.of(msg(key)), 2);
    }

    private void tellCrew(TeamHaul haul) {
        long now = System.currentTimeMillis();
        for (Player p : members(haul, null)) show(p, haul, now, null);
    }

    private void tick() {
        long now = System.currentTimeMillis();
        offers.values().removeIf(t -> t.expired(now));
        cooldown.values().removeIf(t -> t <= now);
        for (TeamHaul haul : new HashSet<>(active.values())) {
            if (haul.expired(now)) end(haul, "timeout");
            else if (members(haul, null).isEmpty()) end(haul, "ended");
        }
    }

    private void end(TeamHaul haul, String key) {
        for (UUID actor : haul.crew()) {
            if (!active.remove(actor, haul)) continue;
            Player p = Bukkit.getPlayer(actor);
            if (p != null && available(p)) p.sendMessage(msg(key));
        }
    }

    private void landed(TeamHaul haul, List<Player> crew) {
        for (UUID id : haul.crew()) active.remove(id, haul);
        String names = crew.stream().map(Player::getName).collect(Collectors.joining(", "));
        String info = "대형 " + haul.species + " · " + names;
        String detail = haul.token + "|" + info.substring(0, Math.min(info.length(), 128));
        var _ =
                store.haul(crew.stream().map(Player::getUniqueId).toList(), detail)
                        .whenCompleteAsync(
                                (lines, error) -> {
                                    if (error != null)
                                        social.log()
                                                .warn("Failed to record cooperative catch", error);
                                    for (Player player : crew) {
                                        if (!player.isOnline()) continue;
                                        if (error != null || lines == null || lines.isEmpty()) {
                                            player.sendMessage(msg("ended"));
                                            continue;
                                        }
                                        player.sendMessage(
                                                msg(
                                                        "success",
                                                        text("fish", haul.species),
                                                        text("crew", names)));
                                        for (String row :
                                                lines.getOrDefault(player.getUniqueId(), List.of()))
                                            player.sendMessage(Component.text(row));
                                    }
                                },
                                social.main());
    }

    private static boolean matches(TeamHaul haul, String[] args, int index) {
        return args.length == index || (args.length == index + 1 && args[index].equals(haul.token));
    }

    private void list(Player p, int requested) {
        if (!hub.access(p) || !hub.enabled(p)) return;
        if (active.containsKey(p.getUniqueId())) {
            p.performCommand("동행 낚시");
            return;
        }
        long now = System.currentTimeMillis();
        var menu = new DialogMenu(social.api(), p, "harbor.social");
        List<Component> body = new ArrayList<>();
        body.add(msg("help"));
        var offer = offers.get(p.getUniqueId());
        if (offer != null && !offer.expired(now)) {
            String action = "동행 낚시 모집 " + offer.token;
            body.add(
                    msg("found", text("fish", offer.species), text("seconds", offer.seconds(now))));
            menu.add(msg("gather"), () -> p.performCommand(action));
        }
        Map<String, TeamHaul> open = new TreeMap<>(String.CASE_INSENSITIVE_ORDER);
        for (TeamHaul haul : new HashSet<>(active.values())) {
            if (!haul.recruiting() || haul.expired(now)) continue;
            var joined = members(haul, p);
            if (!joined.isEmpty()) open.put(joined.getFirst().getName(), haul);
        }
        if (open.isEmpty()) body.add(msg("empty"));
        else body.add(msg("join_tip"));
        var page = SocialPage.of(open.size(), requested, 6);
        for (var entry : List.copyOf(open.entrySet()).subList(page.first(), page.end())) {
            var haul = entry.getValue();
            String name = entry.getKey();
            String action = "동행 낚시 참가 " + name + " " + haul.token;
            menu.add(
                    msg("crew", text("name", name), text("count", haul.crew().size())),
                    msg(
                            "candidate",
                            text("name", name),
                            text("fish", haul.species),
                            text("count", haul.crew().size()),
                            text("seconds", haul.seconds(now))),
                    () -> p.performCommand(action));
        }
        var messages = social.api().messages();
        page.controls(menu, messages, body, n -> list(p, n));
        menu.add(messages.get("group.board.refresh"), () -> list(p, page.number()));
        menu.add(messages.get("companions.back"), () -> p.performCommand("동행 퀘스트"));
        menu.show(msg("title"), body, 2);
    }

    public void command(Player p, String[] args) {
        if (!enabled) {
            notice(p, "disabled");
            return;
        }
        if (!available(p)) return;
        long now = System.currentTimeMillis();
        UUID id = p.getUniqueId();
        TeamHaul haul = active.get(id);
        if (haul == null) {
            if (args.length == 0 || args[0].isBlank()) {
                list(p, 0);
                return;
            }
            if (args[0].equals("모집")) {
                TeamHaul offer = offers.get(id);
                if (offer != null && !offer.expired(now) && matches(offer, args, 1)) {
                    List<Player> players = nearby(p, offer);
                    if (!players.isEmpty()) {
                        offers.remove(id);
                        active.put(id, offer);
                        show(p, offer, now, null);
                        for (Player other : players) announce(other, offer, p, now);
                        return;
                    }
                }
            } else if (args[0].equals("참가") && args.length >= 2) {
                Player host = Bukkit.getPlayerExact(args[1]);
                TeamHaul open = host == null ? null : active.get(host.getUniqueId());
                if (host != null
                        && open != null
                        && open.host().equals(host.getUniqueId())
                        && matches(open, args, 2)
                        && !members(open, p).isEmpty()
                        && open.join(id, now)) {
                    offers.remove(id);
                    active.put(id, open);
                    if (open.crew().size() == TeamHaul.CAPACITY) open.start(open.host(), now);
                    tellCrew(open);
                    return;
                }
            }
            notice(p, "stale");
            return;
        }
        if (haul.expired(now)) {
            end(haul, "timeout");
            return;
        }
        List<Player> team = members(haul, null);
        if (team.isEmpty()) {
            end(haul, "ended");
            return;
        }
        if (args.length == 0 || args[0].isBlank()) {
            show(p, haul, now, null);
            return;
        }
        if (args[0].equals("취소") && matches(haul, args, 1)) {
            leave(id);
            return;
        }
        if (args[0].equals("시작") && matches(haul, args, 1)) {
            if (haul.start(id, now)) tellCrew(haul);
            else show(p, haul, now, "need_two");
            return;
        }
        if (args[0].equals("행동")
                && args.length == 4
                && args[2].equals(Integer.toString(haul.stage()))) {
            int choice =
                    switch (args[3]) {
                        case "0" -> 0;
                        case "1" -> 1;
                        default -> -1;
                    };
            switch (haul.move(id, args[1], haul.stage(), choice, now)) {
                case STALE -> notice(p, "stale");
                case WAIT -> show(p, haul, now, "wait");
                case RETRY -> show(p, haul, now, "retry");
                case READY -> p.sendActionBar(msg("ready"));
                case NEXT -> tellCrew(haul);
                case LANDED -> landed(haul, team);
            }
            return;
        }
        notice(p, "stale");
    }
}
