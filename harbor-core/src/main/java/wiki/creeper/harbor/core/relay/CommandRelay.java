package wiki.creeper.harbor.core.relay;

import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.SetArgs;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.command.UnknownCommandEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.server.ServerLoadEvent;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.config.InfraConfig;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.proxy.ProxyMessages;
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.ProxyBridge;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Commands of another server (proposed). Typing a main-server command such as /부두 in the lobby used
 * to answer "unknown command". Now every backend publishes its command labels ({@link
 * CommandDirectory}); when Paper's UnknownCommandEvent fires for a label this server does not have
 * but the main server does, the player gets a notice with a button instead (labels in
 * command_relay.auto skip the button and move at once). The button remembers the command line in
 * Redis harbor:relay:&lt;uuid&gt; for command_relay.pending_s seconds and puts the player in the
 * departure queue; the main server runs it as the player shortly after they arrive (performCommand:
 * the player's own permissions apply, nothing runs with more rights). The reverse (a lobby-only
 * command typed on the main server) offers /로비 the same way.
 *
 * <p>UnknownCommandEvent also fires for syntax errors of known commands (Paper Commands
 * finishParsing), so labels this server knows are ignored.
 */
public final class CommandRelay implements Listener {

    static final String PENDING_PREFIX = "harbor:relay:";

    /** Longest command line remembered. */
    private static final int MAX_LINE = 256;

    /** A remembered command: run it on a server of this role. */
    record Pending(String role, String line, long at, UUID request) {}

    private static final String CLEAR_IF_CURRENT =
            """
            if redis.call('GET', KEYS[1]) == ARGV[1] then
                return redis.call('DEL', KEYS[1])
            end
            return 0
            """;

    private final InfraConfig infra;
    private final Redis redis;
    private final ProxyBridge proxy;
    private final MessageService messages;
    private final Supplier<Balance> balance;
    private final Tasks tasks;
    private final CommandDirectory directory;
    private final DirectorySchedule schedule = new DirectorySchedule();
    private boolean loaded;
    private boolean publishing;
    private long retryPublishAt;

    private final wiki.creeper.harbor.core.proxy.TransferWindow window;

    public CommandRelay(
            wiki.creeper.harbor.core.proxy.TransferWindow window,
            InfraConfig infra,
            Redis redis,
            ProxyBridge proxy,
            MessageService messages,
            Supplier<Balance> balance,
            Tasks tasks,
            Logger log) {
        this.window = window;
        this.infra = infra;
        this.redis = redis;
        this.proxy = proxy;
        this.messages = messages;
        this.balance = balance;
        this.tasks = tasks;
        this.directory = new CommandDirectory(redis, infra.serverId(), infra.lobbyServer(), log);
    }

    /** The bus only updates memory. Bukkit snapshots and scheduling belong to the game thread. */
    private void trackServers() {
        Harbor.api()
                .bus()
                .subscribe(
                        ProxyMessages.HEARTBEATS,
                        envelope -> {
                            if (directory.heartbeat(
                                    envelope.server(),
                                    envelope.payload(),
                                    System.currentTimeMillis())) {
                                tasks.main().execute(schedule::request);
                            }
                        });
    }

    public void start() {
        trackServers();
        var _ = tasks.timer(1L, 20L, this::maintain);
    }

    private void maintain() {
        long now = System.currentTimeMillis();
        long interval = CommandDirectory.intervalMillis(balance.get());
        if (loaded && !publishing && now >= retryPublishAt && schedule.publishDue(now, interval)) {
            publish();
        }
        if (schedule.begin(now, interval)) {
            var _ =
                    tasks.supplyAsync(directory::refresh)
                            .whenCompleteAsync(
                                    (ok, error) ->
                                            schedule.finish(
                                                    System.currentTimeMillis(),
                                                    error == null && Boolean.TRUE.equals(ok)),
                                    tasks.main());
        }
    }

    /** After every plugin enabled and registered its commands. */
    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        loaded = true;
        schedule.request();
        if (!publishing) publish();
    }

    /** Main thread: snapshot the command map and write it on a virtual thread. */
    private void publish() {
        Set<String> labels =
                CommandDirectory.plainLabels(Bukkit.getCommandMap().getKnownCommands().keySet());
        publishing = true;
        retryPublishAt = System.currentTimeMillis() + DirectorySchedule.RETRY_MS;
        var _ =
                tasks.async(() -> directory.publish(infra.role(), labels))
                        .whenCompleteAsync(
                                (_, error) -> {
                                    publishing = false;
                                    if (error == null)
                                        schedule.published(System.currentTimeMillis());
                                },
                                tasks.main());
    }

    // ------------------------------------------------------------------ offer

    @EventHandler(priority = EventPriority.HIGH)
    public void onUnknown(UnknownCommandEvent event) {
        if (!(event.getSender() instanceof Player player)
                || !balance.get().bool("command_relay.enabled", true)) {
            return;
        }
        String line = event.getCommandLine().strip();
        if (line.startsWith("/")) {
            line = line.substring(1);
        }
        if (line.isEmpty() || line.length() > MAX_LINE) {
            return;
        }
        int space = line.indexOf(' ');
        String label = space < 0 ? line : line.substring(0, space);
        if (Bukkit.getCommandMap().getCommand(label) != null) {
            return; // a known command with bad arguments
        }
        ServerRole target = infra.role() == ServerRole.LOBBY ? ServerRole.MAIN : ServerRole.LOBBY;
        if (fromLobbyToDock(player, line)) {
            event.message(null);
            return;
        }
        if (!directory.knows(label, target, balance.get())) {
            schedule.request();
            if (directory.listed(label, target, balance.get())) {
                event.message(messages.get("relay.unavailable"));
            } else if (target == ServerRole.MAIN && event.message() != null) {
                event.message(messages.get("relay.unknown"));
            }
            return;
        }
        event.message(null);
        offer(player, target, label, line);
    }

    public void registerLobby(
            io.papermc.paper.command.brigadier.Commands commands, java.nio.file.Path root) {
        if (infra.role() != ServerRole.LOBBY || !balance.get().bool("command_relay.enabled", true))
            return;
        RouteNames names = RouteNames.load(root);
        for (String label : LobbyRoutes.LABELS) {
            var tree =
                    new LobbyRoutes<io.papermc.paper.command.brigadier.CommandSourceStack>(
                            ctx -> {
                                if (!(ctx.getSource().getSender() instanceof Player player))
                                    return 0;
                                String[] parts = ctx.getInput().strip().split(" +", 2);
                                String line = parts.length == 1 ? label : label + " " + parts[1];
                                if (line.length() > MAX_LINE
                                        || line.chars().anyMatch(Character::isISOControl)
                                        || !balance.get().bool("command_relay.enabled", true)) {
                                    messages.send(player, "relay.unknown");
                                    return 0;
                                }
                                if (fromLobbyToDock(player, line)) return 1;
                                if (!directory.knows(label, ServerRole.MAIN, balance.get())) {
                                    schedule.request();
                                    messages.send(player, "relay.unavailable");
                                    return 0;
                                }
                                offer(player, ServerRole.MAIN, label, line);
                                return 1;
                            },
                            names);
            commands.register(
                    tree.root(label).requires(s -> s.getSender() instanceof Player).build(),
                    label,
                    List.of());
        }
    }

    private void offer(Player player, ServerRole target, String label, String command) {
        if (auto(label)) {
            // No button: typing the command is the request to move
            go(player, target, label, command);
            return;
        }
        String prefix = target == ServerRole.MAIN ? "relay.to_main." : "relay.to_lobby.";
        var api = Harbor.api();
        api.dialogs()
                .afterRegistration()
                .confirm(
                        player,
                        messages.get("relay.title"),
                        List.of(
                                messages.get(
                                        prefix + "offer",
                                        Placeholder.unparsed("command", "/" + label),
                                        Placeholder.component("button", Component.empty())),
                                messages.get(
                                        "relay.review",
                                        Placeholder.unparsed("command", "/" + command))),
                        messages.get(prefix + "continue"),
                        messages.get("dialog_menu.cancel"),
                        accepted -> {
                            if (accepted) go(player, target, label, command);
                        });
    }

    /**
     * Labels that move the player at once instead of offering a button: balance.yml
     * command_relay.auto, a comma-separated list (proposed value "부두").
     */
    private boolean auto(String label) {
        for (String name : balance.get().string("command_relay.auto").orElse("부두").split(",", -1)) {
            if (name.strip().equalsIgnoreCase(label)) {
                return true;
            }
        }
        return false;
    }

    public boolean fromLobbyToDock(Player player) {
        return fromLobbyToDock(player, "부두 이동");
    }

    /** Handle all dock aliases here, including invalid arguments. Never queue a dock typo. */
    public boolean fromLobbyToDock(Player player, String line) {
        if (infra.role() != ServerRole.LOBBY) return false;
        var parsed = DockCommand.parse(line);
        if (parsed.isEmpty()) return false;
        var command = parsed.orElseThrow();
        if (command.args().equals("나가기")) {
            messages.send(player, "world.housing.not_in_plot");
        } else if (!balance.get().bool("command_relay.enabled", true) || line.length() > MAX_LINE) {
            messages.send(player, "relay.unknown");
        } else {
            command.arrival()
                    .ifPresentOrElse(
                            arrival -> routeDock(player, arrival),
                            () -> messages.send(player, "relay.unknown"));
        }
        return true;
    }

    private void routeDock(Player player, DockArrival arrival) {
        Balance config = balance.get();
        String server = config.string("world.housing.server").orElse("").strip();
        if (server.isEmpty() || CommandDirectory.mainDestination(server, config)) {
            messages.send(player, "relay.unavailable");
            return;
        }
        window.travel(player, () -> directDock(player, server, arrival));
    }

    private void directDock(Player player, String server, DockArrival arrival) {
        if (!directory.knowsDock(server, balance.get(), arrival.label())) {
            schedule.request();
            messages.send(player, "relay.unavailable");
            return;
        }
        UUID uuid = player.getUniqueId();
        String key = DockArrival.PREFIX + uuid;
        String ticket = arrival.ticket(server);
        var _ =
                tasks.supplyAsync(() -> redis.sync().set(key, ticket, SetArgs.Builder.nx().ex(60)))
                        .whenCompleteAsync(
                                (saved, error) -> {
                                    if (error != null
                                            || !"OK".equals(saved)
                                            || !player.isOnline()
                                            || Harbor.api().players().frozen(uuid)
                                            || !balance.get().bool("command_relay.enabled", true)
                                            || !directory.knowsDock(
                                                    server, balance.get(), arrival.label())) {
                                        cancelDock(player, key, ticket);
                                        return;
                                    }
                                    var _ =
                                            proxy.requestMove(uuid, server, "housing")
                                                    .whenCompleteAsync(
                                                            (result, failure) -> {
                                                                if (failure != null
                                                                        || result == null
                                                                        || !result.ok())
                                                                    cancelDock(player, key, ticket);
                                                            },
                                                            tasks.main());
                                },
                                tasks.main());
    }

    private void cancelDock(Player player, String key, String ticket) {
        var _ = tasks.async(() -> clearIfCurrent(key, ticket));
        if (player.isOnline()) messages.send(player, "relay.unavailable");
    }

    static boolean fleetTravel(String line) {
        return DockArrival.fleet(line).isPresent();
    }

    public void fromLobbyToFleet(Player player, String line) {
        var destination = DockArrival.fleet(line);
        if (infra.role() != ServerRole.LOBBY
                || !player.hasPermission("harbor.social")
                || destination.isEmpty()
                || line.length() > MAX_LINE
                || line.chars().anyMatch(Character::isISOControl)
                || !balance.get().bool("command_relay.enabled", true)) {
            messages.send(player, "relay.unknown");
            return;
        }
        routeDock(player, destination.orElseThrow());
    }

    private void go(Player player, ServerRole target, String label, String line) {
        if (!player.isOnline() || Harbor.api().players().frozen(player.getUniqueId())) return;
        if (!balance.get().bool("command_relay.enabled", true)
                || line.chars().anyMatch(Character::isISOControl)
                || !directory.knows(label, target, balance.get())) {
            schedule.request();
            messages.send(player, "relay.unavailable");
            return;
        }
        UUID uuid = player.getUniqueId();
        long ttl = Math.max(10, balance.get().integer("command_relay.pending_s", 180));
        String value =
                Json.GSON.toJson(
                        new Pending(
                                target.key(), line, System.currentTimeMillis(), UUID.randomUUID()));
        var _ =
                tasks.async(
                                () ->
                                        redis.sync()
                                                .set(
                                                        PENDING_PREFIX + uuid,
                                                        value,
                                                        SetArgs.Builder.ex(ttl)))
                        .whenCompleteAsync(
                                (_, error) -> {
                                    if (error != null
                                            || !player.isOnline()
                                            || Harbor.api().players().frozen(uuid)
                                            || !balance.get().bool("command_relay.enabled", true)
                                            || !directory.knows(label, target, balance.get())) {
                                        discard(uuid, value);
                                        if (player.isOnline())
                                            messages.send(player, "relay.unavailable");
                                        return;
                                    }
                                    if (target == ServerRole.MAIN) {
                                        messages.send(player, "relay.to_main.queued");
                                        proxy.requestDepart(uuid);
                                        return;
                                    }
                                    messages.send(player, "relay.to_lobby.moving");
                                    var _ =
                                            proxy.requestLobby(uuid, "command")
                                                    .whenCompleteAsync(
                                                            (result, failure) -> {
                                                                if (failure == null
                                                                        && result != null
                                                                        && result.ok()) return;
                                                                discard(uuid, value);
                                                                if (player.isOnline()
                                                                        && (result == null
                                                                                || !"blocked"
                                                                                        .equals(
                                                                                                result
                                                                                                        .reason()))) {
                                                                    messages.send(
                                                                            player,
                                                                            "relay.unavailable");
                                                                }
                                                            },
                                                            tasks.main());
                                },
                                tasks.main());
    }

    private void discard(UUID uuid, String value) {
        var _ = tasks.async(() -> clearIfCurrent(uuid, value));
    }

    /** A denial of an earlier transfer must never clear the player's newer request. Blocking. */
    private boolean clearIfCurrent(UUID uuid, String value) {
        return clearIfCurrent(PENDING_PREFIX + uuid, value);
    }

    private boolean clearIfCurrent(String key, String value) {
        Long removed =
                redis.sync()
                        .eval(
                                CLEAR_IF_CURRENT,
                                ScriptOutputType.INTEGER,
                                new String[] {key},
                                value);
        return Long.valueOf(1L).equals(removed);
    }

    // ------------------------------------------------------------------ run on arrival

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
        if (infra.role() == ServerRole.MAIN) {
            if (!CommandDirectory.mainDestination(infra.serverId(), balance.get())) return;
        } else if (infra.role() != ServerRole.LOBBY
                || !infra.lobbyServer().equals(infra.serverId())) {
            return;
        }
        var _ =
                tasks.supplyAsync(() -> take(uuid))
                        .thenAcceptAsync(
                                pending -> pending.ifPresent(p -> arrived(player, p)), tasks.main())
                        .exceptionally(e -> null);
    }

    /**
     * Blocking: the remembered command for this server's role, removed once read. A command meant
     * for another role is left in place (the player may still be on the way).
     */
    private Optional<Pending> take(UUID uuid) {
        String raw = redis.sync().get(PENDING_PREFIX + uuid);
        if (raw == null) {
            return Optional.empty();
        }
        Pending pending;
        try {
            pending = Json.GSON.fromJson(raw, Pending.class);
        } catch (RuntimeException e) {
            pending = null;
        }
        if (pending != null && !infra.role().key().equals(pending.role())) {
            return Optional.empty();
        }
        return clearIfCurrent(uuid, raw) ? Optional.ofNullable(pending) : Optional.empty();
    }

    private void arrived(Player player, Pending pending) {
        if (pending.line() == null
                || pending.line().length() > MAX_LINE
                || pending.line().chars().anyMatch(Character::isISOControl)) {
            return;
        }
        String line = pending.line();
        // Fleet travel waits for actual client readiness via TransferWindow below.
        long delay =
                fleetTravel(line)
                        ? 1
                        : Math.max(1, balance.get().integer("command_relay.run_delay_ticks", 40));
        var _ =
                tasks.later(
                        delay,
                        () -> {
                            if (!player.isOnline()) {
                                return;
                            }
                            int space = line.indexOf(' ');
                            String label = space < 0 ? line : line.substring(0, space);
                            if (Bukkit.getCommandMap().getCommand(label) == null) {
                                return;
                            }
                            if (infra.role() == ServerRole.MAIN && label.equals("선단")) {
                                if (fleetTravel(line))
                                    window.travel(player, () -> player.performCommand(line));
                                else {
                                    // Membership and prices may have changed during travel. Do
                                    // not replay any mutating command from a prior backend.
                                    Harbor.api()
                                            .dialogs()
                                            .afterRegistration()
                                            .confirm(
                                                    player,
                                                    messages.get("relay.fleet_title"),
                                                    List.of(
                                                            messages.get(
                                                                    "relay.fleet_resume",
                                                                    Placeholder.unparsed(
                                                                            "command",
                                                                            "/" + line))),
                                                    messages.get("relay.fleet_open"),
                                                    messages.get("dialog_menu.cancel"),
                                                    yes -> {
                                                        if (yes
                                                                && player.hasPermission(
                                                                        "harbor.social"))
                                                            player.performCommand("선단");
                                                    });
                                }
                                return;
                            }
                            // An automatic move was already announced when the command was typed
                            if (!auto(label)) {
                                messages.send(
                                        player,
                                        "relay.running",
                                        Placeholder.unparsed("command", "/" + line));
                            }
                            // As the player: their own permissions decide what runs
                            if (line.equals("부두 이동") && infra.role() == ServerRole.MAIN) {
                                window.travel(player, () -> player.performCommand(line));
                            } else player.performCommand(line);
                        });
    }
}
