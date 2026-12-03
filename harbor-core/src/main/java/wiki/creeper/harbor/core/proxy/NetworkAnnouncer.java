package wiki.creeper.harbor.core.proxy;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.event.NetworkJoinEvent;
import wiki.creeper.harbor.core.api.event.NetworkQuitEvent;

/**
 * Join and quit messages for the whole network (proposed): a backend's own join/quit message is
 * hidden (it also fires on every server move), and each backend shows the proxy's network join/quit
 * to its own players instead, so every player on the network sees each one once.
 */
public final class NetworkAnnouncer implements Listener {

    private final MessageService messages;

    public NetworkAnnouncer(MessageService messages) {
        this.messages = messages;
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onJoin(PlayerJoinEvent event) {
        event.joinMessage(null);
    }

    @EventHandler(priority = EventPriority.HIGHEST)
    public void onQuit(PlayerQuitEvent event) {
        event.quitMessage(null);
    }

    @EventHandler
    public void onNetworkJoin(NetworkJoinEvent event) {
        messages.send(
                Bukkit.getServer(), "network.join", Placeholder.unparsed("player", event.name()));
    }

    @EventHandler
    public void onNetworkQuit(NetworkQuitEvent event) {
        messages.send(
                Bukkit.getServer(), "network.quit", Placeholder.unparsed("player", event.name()));
    }
}
