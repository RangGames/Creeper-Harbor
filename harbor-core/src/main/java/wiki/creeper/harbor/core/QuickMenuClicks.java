package wiki.creeper.harbor.core;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.util.List;
import java.util.Map;
import java.util.function.BiConsumer;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.common.content.type.QuickMenu;
import wiki.creeper.harbor.core.api.ProxyBridge;

/**
 * Runs the quick menu (G key) buttons on the server. The buttons send a custom click instead of a
 * run_command click, because the client asks to "confirm command execution" for commands it cannot
 * check itself (plugin and proxy commands). The proxy's own player commands (/로비, /출항) do not exist
 * on this server, so they go through the {@link ProxyBridge} like the proxy would run them.
 */
final class QuickMenuClicks implements Listener {

    private final Plugin plugin;

    /** Proxy commands a button may name, done through the bridge. */
    private final Map<String, BiConsumer<ProxyBridge, Player>> proxyCommands =
            Map.of(
                    "로비",
                    (bridge, p) -> {
                        var _ = bridge.requestLobby(p.getUniqueId(), "quick_menu");
                    },
                    "출항",
                    (bridge, p) -> bridge.requestDepart(p.getUniqueId()));

    private final ProxyBridge proxy;

    QuickMenuClicks(Plugin plugin, ProxyBridge proxy) {
        this.plugin = plugin;
        this.proxy = proxy;
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!id.namespace().equals("harbor")
                || !id.value().startsWith(HarborCoreBootstrap.QUICK_CLICK_PREFIX)
                || !(event.getCommonConnection() instanceof PlayerGameConnection game)) {
            return;
        }
        QuickMenu menu = HarborCoreBootstrap.registeredMenu();
        int index;
        try {
            index =
                    Integer.parseInt(
                            id.value().substring(HarborCoreBootstrap.QUICK_CLICK_PREFIX.length()));
        } catch (NumberFormatException e) {
            return;
        }
        List<QuickMenu.Button> buttons = menu == null ? List.of() : menu.buttons();
        if (index < 0 || index >= buttons.size()) {
            return;
        }
        String command = buttons.get(index).command();
        Player player = game.getPlayer();
        // The event may come from the network thread
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (!player.isOnline()) {
                                return;
                            }
                            var viaProxy = proxyCommands.get(command);
                            if (viaProxy != null) {
                                viaProxy.accept(proxy, player);
                            } else {
                                player.performCommand(command);
                            }
                        });
    }
}
