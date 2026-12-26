package wiki.creeper.harbor.core.relay;

import io.lettuce.core.SetArgs;
import java.time.Duration;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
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
import wiki.creeper.harbor.common.redis.Redis;
import wiki.creeper.harbor.common.util.Json;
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
    record Pending(String role, String line, long at) {}

    private final InfraConfig infra;
    private final Redis redis;
    private final ProxyBridge proxy;
    private final MessageService messages;
    private final Supplier<Balance> balance;
    private final Tasks tasks;
    private final CommandDirectory directory;
    private boolean published;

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
        this.directory = new CommandDirectory(redis, infra.serverId(), log);
    }

    /** Periodic refresh of the other servers' labels (and republishing our own). */
    public void start() {
        long period = Math.max(30, balance.get().integer("command_relay.refresh_s", 300)) * 20L;
        var _ = tasks.async(directory::refresh);
        var _ =
                tasks.timer(
                        period,
                        period,
                        () -> {
                            if (published) {
                                publish();
                            }
                            var _ = tasks.async(directory::refresh);
                        });
    }

    /** After every plugin enabled and registered its commands. */
    @EventHandler
    public void onServerLoad(ServerLoadEvent event) {
        published = true;
        publish();
    }

    /** Main thread: snapshot the command map and write it on a virtual thread. */
    private void publish() {
        Set<String> labels =
                CommandDirectory.plainLabels(Bukkit.getCommandMap().getKnownCommands().keySet());
        var _ = tasks.async(() -> directory.publish(infra.role(), labels));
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
        if (target == ServerRole.MAIN && (line.equals("부두") || line.equals("부두 이동"))) {
            event.message(null);
            fromLobbyToDock(player);
            return;
        }
        if (!directory.knows(label, target, balance.get())) {
            if (target == ServerRole.MAIN && event.message() != null) {
                event.message(messages.get("relay.unknown"));
            }
            return;
        }
        event.message(null);
        String command = line;
        if (auto(label)) {
            // No button: typing the command is the request to move (e.g. /부두 from the lobby)
            go(player, target, label, command);
            return;
        }
        String prefix = target == ServerRole.MAIN ? "relay.to_main." : "relay.to_lobby.";
        Component button =
                messages.get(prefix + "button")
                        .clickEvent(
                                ClickEvent.callback(
                                        audience -> {
                                            if (audience instanceof Player clicker
                                                    && clicker.getUniqueId()
                                                            .equals(player.getUniqueId())) {
                                                tasks.main()
                                                        .execute(
                                                                () ->
                                                                        go(
                                                                                clicker, target,
                                                                                label, command));
                                            }
                                        },
                                        ClickCallback.Options.builder()
                                                .uses(1)
                                                .lifetime(Duration.ofMinutes(5))
                                                .build()));
        messages.send(
                player,
                prefix + "offer",
                Placeholder.unparsed("command", "/" + label),
                Placeholder.component("button", button));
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

    /** Main thread: remember the command, then move the player. */
    public boolean fromLobbyToDock(Player player) {
        if (infra.role() != ServerRole.LOBBY) return false;
        if (balance.get().bool("command_relay.enabled", true))
            go(player, ServerRole.MAIN, "부두", "부두 이동");
        else messages.send(player, "relay.unknown");
        return true;
    }

    static boolean fleetTravel(String line) {
        return line.equals("선단 부두") || line.matches("선단 방문 [가-힣a-zA-Z0-9_]{2,10}");
    }

    public void fromLobbyToFleet(Player player, String line) {
        if (infra.role() != ServerRole.LOBBY
                || !player.hasPermission("harbor.social")
                || !fleetTravel(line)
                || line.length() > MAX_LINE
                || line.chars().anyMatch(Character::isISOControl)
                || !balance.get().bool("command_relay.enabled", true)) {
            messages.send(player, "relay.unknown");
            return;
        }
        go(player, ServerRole.MAIN, "선단", line);
    }

    private void go(Player player, ServerRole target, String label, String line) {
        if (!player.isOnline()) {
            return;
        }
        if (!(target == ServerRole.MAIN && (line.equals("부두 이동") || fleetTravel(line)))
                && !directory.knows(label, target, balance.get())) {
            messages.send(player, "relay.unknown");
            return;
        }
        UUID uuid = player.getUniqueId();
        long ttl = Math.max(10, balance.get().integer("command_relay.pending_s", 180));
        String value =
                Json.GSON.toJson(new Pending(target.key(), line, System.currentTimeMillis()));
        var _ =
                tasks.async(
                                () ->
                                        redis.sync()
                                                .set(
                                                        PENDING_PREFIX + uuid,
                                                        value,
                                                        SetArgs.Builder.ex(ttl)))
                        .whenComplete(
                                (ok, error) ->
                                        tasks.main()
                                                .execute(
                                                        () -> {
                                                            if (!player.isOnline()) {
                                                                return;
                                                            }
                                                            if (error != null) {
                                                                messages.send(
                                                                        player, "relay.unknown");
                                                                return;
                                                            }
                                                            if (target == ServerRole.MAIN) {
                                                                messages.send(
                                                                        player,
                                                                        "relay.to_main.queued");
                                                                proxy.requestDepart(uuid);
                                                            } else {
                                                                messages.send(
                                                                        player,
                                                                        "relay.to_lobby.moving");
                                                                var _ =
                                                                        proxy.requestLobby(
                                                                                uuid, "command");
                                                            }
                                                        }));
    }

    // ------------------------------------------------------------------ run on arrival

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        UUID uuid = player.getUniqueId();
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
        redis.sync().del(PENDING_PREFIX + uuid);
        return Optional.ofNullable(pending);
    }

    private void arrived(Player player, Pending pending) {
        if (pending.line() == null || pending.line().length() > MAX_LINE) {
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
                                else
                                    player.sendMessage(
                                            messages.get(
                                                            "fleet.resume",
                                                            Placeholder.unparsed(
                                                                    "arg0", "/" + line))
                                                    .clickEvent(
                                                            ClickEvent.suggestCommand("/" + line)));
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
