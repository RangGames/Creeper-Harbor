package wiki.creeper.harbor.core.api;

import java.time.Duration;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.plugin.java.JavaPlugin;

/** Trusted server buttons. Paper sends an opaque callback ID to the client. */
public final class CommandClicks {
    private CommandClicks() {}

    private static final ClickCallback.Options OPTIONS =
            ClickCallback.Options.builder()
                    .uses(ClickCallback.UNLIMITED_USES)
                    .lifetime(Duration.ofMinutes(15))
                    .build();

    /** Only use commands constructed by the server. Never dispatch client-supplied payloads. */
    public static ClickEvent<?> run(String command) {
        String line = command.startsWith("/") ? command.substring(1) : command;
        if (line.isBlank() || line.chars().anyMatch(Character::isISOControl)) {
            throw new IllegalArgumentException("Invalid button command");
        }
        return ClickEvent.callback(
                audience -> {
                    if (!(audience instanceof Player player)) return;
                    var plugin = JavaPlugin.getProvidingPlugin(CommandClicks.class);
                    var _ =
                            Bukkit.getScheduler()
                                    .runTask(
                                            plugin,
                                            () -> {
                                                if (!player.isOnline()) return;
                                                var api = Harbor.api();
                                                var id = player.getUniqueId();
                                                if (api.players().frozen(id)) return;
                                                switch (line) {
                                                    case "출항" -> api.proxy().requestDepart(id);
                                                    case "로비" -> {
                                                        var _ =
                                                                api.proxy()
                                                                        .requestLobby(id, "chat");
                                                    }
                                                    default -> player.performCommand(line);
                                                }
                                            });
                },
                OPTIONS);
    }
}
