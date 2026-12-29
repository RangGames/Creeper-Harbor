package wiki.creeper.harbor.core.fleet;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.group.GroupCommand;
import wiki.creeper.harbor.core.group.GroupQueue;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * The flag remembers a destination, never grants membership. Capture the route on the chat thread,
 * including a pending switch, so a later toggle cannot make an earlier line public.
 */
final class FleetChannel {
    static final String FLAG = wiki.creeper.harbor.core.api.FleetService.CHAT_FLAG;
    static final List<String> MODES = List.of("켜기", "끄기", "상태");
    private final HarborApi api;
    private final Tasks tasks;
    private final GroupQueue queue;
    private final Fleet fleet;
    private final Map<UUID, Selection> selected = new ConcurrentHashMap<>();

    record Selection(@Nullable UUID fleet, boolean pending) {
        static Selection saved(String value) {
            try {
                return new Selection(UUID.fromString(value), false);
            } catch (IllegalArgumentException ignored) {
                // An invalid private destination must not restore public chat.
                return new Selection(null, false);
            }
        }
    }

    record Line(String body, @Nullable Selection selection) {}

    FleetChannel(HarborApi api, Tasks tasks, GroupQueue queue, Fleet fleet) {
        this.api = api;
        this.tasks = tasks;
        this.queue = queue;
        this.fleet = fleet;
    }

    void register(io.papermc.paper.command.brigadier.Commands commands) {
        new GroupCommand("선단채팅", "harbor.social", "선단 전용 채팅", List.of("선단챗", "fc"))
                .register(
                        commands,
                        this::command,
                        (id, input) ->
                                CompletableFuture.completedFuture(
                                        input.contains(" ") ? List.of() : MODES));
    }

    void join(Player player) {
        UUID id = player.getUniqueId();
        selected.remove(id);
        api.flags()
                .playerValue(id, FLAG)
                .ifPresent(value -> selected.put(id, Selection.saved(value)));
    }

    void restored(Player p, @Nullable UUID current) {
        Selection mode = selected.get(p.getUniqueId());
        if (mode == null || mode.pending()) return;
        p.sendMessage(FleetText.line(status(mode, current)));
    }

    static String status(Selection mode, @Nullable UUID current) {
        return current != null && current.equals(mode.fleet())
                ? "channel_restored"
                : "channel_changed";
    }

    private void showStatus(Player player, Selection mode) {
        UUID id = player.getUniqueId();
        var _ =
                api.database()
                        .async(
                                c -> {
                                    var crew = FleetStore.get(c, id, false);
                                    return status(mode, crew == null ? null : crew.id());
                                })
                        .whenCompleteAsync(
                                (key, error) -> {
                                    if (!player.isOnline() || !mode.equals(selected.get(id)))
                                        return;
                                    if (error != null) fleet.error(player, error);
                                    else player.sendMessage(FleetText.line(key));
                                },
                                tasks.main());
    }

    void quit(UUID id) {
        selected.remove(id);
    }

    static @Nullable Line route(@Nullable Selection mode, String raw) {
        if (raw.startsWith("!")) return null;
        if (raw.startsWith("@")) return new Line(raw.substring(1).strip(), mode);
        return mode == null ? null : new Line(raw.strip(), mode);
    }

    /** Cancel on the chat thread before any scheduling, even for malformed or denied lines. */
    void intercept(io.papermc.paper.event.player.AsyncChatEvent event, String raw) {
        Player player = event.getPlayer();
        Line line = route(selected.get(player.getUniqueId()), raw);
        if (line == null) return;
        event.setCancelled(true);
        tasks.main().execute(() -> send(player, line));
    }

    private void send(Player p, Line line) {
        if (!p.isOnline()) return;
        var mode = line.selection();
        if (mode != null && (mode.pending() || mode.fleet() == null)) {
            p.sendMessage(FleetText.line(mode.pending() ? "channel_busy" : "channel_changed"));
            return;
        }
        String body = line.body();
        if (body.isBlank()
                || body.length() > 100
                || body.chars().anyMatch(Character::isISOControl)) {
            p.sendMessage(FleetText.line("chat_length"));
            return;
        }
        queue.run(
                p,
                () -> {
                    if (!p.hasPermission("harbor.social")) {
                        p.sendMessage(FleetText.line("channel_denied"));
                        return CompletableFuture.completedFuture(null);
                    }
                    return fleet.execute(p, "채팅", body, "", mode == null ? null : mode.fleet())
                            .handleAsync(
                                    (ignored, error) -> {
                                        if (error != null) fleet.error(p, error);
                                        return null;
                                    },
                                    tasks.main());
                });
    }

    void message(Player player, String body) {
        send(player, new Line(body.strip(), selected.get(player.getUniqueId())));
    }

    int command(Player p, String input) {
        UUID id = p.getUniqueId();
        String arg = input.strip();
        Selection old = selected.get(id);
        if (old != null && old.pending()) {
            p.sendMessage(FleetText.line("channel_busy"));
            return 0;
        }
        if (arg.equals("상태")) {
            if (old == null) p.sendMessage(FleetText.line("channel_off"));
            else showStatus(p, old);
            return 1;
        }
        if (!arg.isEmpty() && !MODES.contains(arg)) {
            message(p, arg);
            return 1;
        }
        if (api.players().frozen(id)) {
            p.sendMessage(FleetText.line("frozen"));
            return 0;
        }
        boolean enable = arg.isEmpty() ? old == null : arg.equals("켜기");
        Selection pending = new Selection(null, true);
        selected.put(id, pending);
        CompletableFuture<FleetStore.@Nullable Crew> change;
        if (enable) {
            change =
                    api.database()
                            .async(
                                    c -> {
                                        var crew = FleetStore.get(c, id, false);
                                        if (crew == null)
                                            throw new FleetStore.Denied(
                                                    FleetText.text("not_member"));
                                        return crew;
                                    })
                            .thenComposeAsync(
                                    crew -> {
                                        if (!p.isOnline()
                                                || !pending.equals(selected.get(id))
                                                || api.players().frozen(id)
                                                || !p.hasPermission("harbor.social"))
                                            throw new FleetStore.Denied(
                                                    FleetText.text("channel_denied"));
                                        return api.flags()
                                                .setPlayer(
                                                        id,
                                                        FlagService.Scope.PERM,
                                                        FLAG,
                                                        crew.id().toString())
                                                .thenApply(ignored -> crew);
                                    },
                                    tasks.main());
        } else {
            change = api.flags().unsetPlayer(id, FLAG).thenApply(ignored -> null);
        }
        api.players().holdSession(id, change);
        var _ =
                change.whenCompleteAsync(
                        (crew, error) -> {
                            if (!p.isOnline() || !pending.equals(selected.get(id))) return;
                            if (error != null) {
                                if (old == null) selected.remove(id);
                                else selected.put(id, old);
                                fleet.error(p, error);
                                return;
                            }
                            if (crew == null) {
                                selected.remove(id);
                                p.sendMessage(FleetText.line("channel_off"));
                            } else {
                                selected.put(id, new Selection(crew.id(), false));
                                new wiki.creeper.harbor.core.api.event.FleetChatEnabledEvent(p)
                                        .callEvent();
                                p.sendMessage(FleetText.line("channel_on", crew.name()));
                            }
                        },
                        tasks.main());
        return 1;
    }
}
