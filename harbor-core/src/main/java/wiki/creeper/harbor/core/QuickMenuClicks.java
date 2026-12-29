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
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.ProxyBridge;

/**
 * Runs the quick menu (G key) buttons on the server. The buttons send a custom click instead of a
 * run_command click, because the client asks to "confirm command execution" for commands it cannot
 * check itself (plugin and proxy commands). The proxy's own player commands (/로비, /출항) do not exist
 * on this server, so they go through the {@link ProxyBridge} like the proxy would run them.
 *
 * <p>The first click also sets the permanent player flag {@link #USED_FLAG} (proposed), so a quest
 * can teach the G key with a flag objective: opening the menu sends nothing to the server, so a
 * button press is the first thing it can see.
 */
final class QuickMenuClicks implements Listener {

    /** Player flag set once the player has pressed a quick menu button (proposed). */
    public static final String USED_FLAG = "tutorial/quick_menu";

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

    private final wiki.creeper.harbor.core.relay.CommandRelay relay;
    private final ProxyBridge proxy;
    private final FlagService flags;

    QuickMenuClicks(
            Plugin plugin,
            ProxyBridge proxy,
            FlagService flags,
            wiki.creeper.harbor.core.relay.CommandRelay relay) {
        this.relay = relay;
        this.plugin = plugin;
        this.proxy = proxy;
        this.flags = flags;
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
                            if (!player.isOnline()
                                    || wiki.creeper.harbor.core.api.Harbor.api()
                                            .players()
                                            .frozen(player.getUniqueId())) {
                                return;
                            }
                            if (!flags.hasPlayer(player.getUniqueId(), USED_FLAG)) {
                                var _ =
                                        flags.setPlayer(
                                                player.getUniqueId(),
                                                FlagService.Scope.PERM,
                                                USED_FLAG);
                            }
                            if (relay.fromLobbyToDock(player, command)) return;
                            var viaProxy = proxyCommands.get(command);
                            if (viaProxy != null) {
                                viaProxy.accept(proxy, player);
                            } else {
                                player.performCommand(command);
                            }
                        });
    }
}
