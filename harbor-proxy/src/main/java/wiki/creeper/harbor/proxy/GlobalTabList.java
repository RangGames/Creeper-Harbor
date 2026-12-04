package wiki.creeper.harbor.proxy;

import com.velocitypowered.api.event.Subscribe;
import com.velocitypowered.api.event.connection.DisconnectEvent;
import com.velocitypowered.api.event.player.ServerPostConnectEvent;
import com.velocitypowered.api.proxy.Player;
import com.velocitypowered.api.proxy.ProxyServer;
import com.velocitypowered.api.proxy.ServerConnection;
import com.velocitypowered.api.proxy.player.TabList;
import com.velocitypowered.api.proxy.player.TabListEntry;
import java.util.Collection;
import java.util.Optional;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;

/**
 * Network-wide tab list (proposed): every player sees everyone connected to the proxy, not only the
 * players on their own backend. Players on the viewer's own server are left to that backend (CMI
 * names and formats them); the proxy adds the players on other servers with their profile (skin
 * head) and ping. Synced on every server move and quit, and every 2 seconds, which also puts back
 * an entry the old backend removed after a move.
 *
 * <p>The header is the CreeperLand logo (pack font {@code harbor:tab}, glyph U+E000, 40 px tall
 * from the top of the first line) followed by empty lines that make room for it; the footer is
 * empty. Backends must not send a header or footer of their own (CMI TabList addTabListHeader /
 * addTabListFooter off). Resent on every sync, since Velocity clears it on a server move.
 */
final class GlobalTabList {

    private static final long PERIOD_MILLIS = 2000;

    private static final Component HEADER =
            Component.text()
                    .append(Component.text("\uE000").font(Key.key("harbor", "tab")))
                    .append(Component.text("\n\n\n\n"))
                    .build();

    private final Object plugin;
    private final ProxyServer proxy;

    GlobalTabList(Object plugin, ProxyServer proxy) {
        this.plugin = plugin;
        this.proxy = proxy;
    }

    void start() {
        var _ =
                proxy.getScheduler()
                        .buildTask(plugin, this::syncAll)
                        .delay(PERIOD_MILLIS, TimeUnit.MILLISECONDS)
                        .repeat(PERIOD_MILLIS, TimeUnit.MILLISECONDS)
                        .schedule();
    }

    @Subscribe
    public void onServerPostConnect(ServerPostConnectEvent event) {
        // The new backend sends its own list first and the old one removes the mover from its
        // players' lists: sync once that has settled.
        var _ =
                proxy.getScheduler()
                        .buildTask(plugin, this::syncAll)
                        .delay(500, TimeUnit.MILLISECONDS)
                        .schedule();
    }

    @Subscribe
    public void onDisconnect(DisconnectEvent event) {
        Player leaver = event.getPlayer();
        String server = server(leaver);
        for (Player viewer : proxy.getAllPlayers()) {
            if (!viewer.getUniqueId().equals(leaver.getUniqueId())
                    && !server.equals(server(viewer))) {
                viewer.getTabList().removeEntry(leaver.getUniqueId());
            }
        }
    }

    private void syncAll() {
        Collection<Player> players = proxy.getAllPlayers();
        for (Player viewer : players) {
            sync(viewer, players);
        }
    }

    /** Adds (or refreshes the ping of) every player on another server to the viewer's list. */
    private void sync(Player viewer, Collection<Player> players) {
        String here = server(viewer);
        if (here.isEmpty()) {
            return;
        }
        TabList tab = viewer.getTabList();
        viewer.sendPlayerListHeaderAndFooter(HEADER, Component.empty());
        for (Player other : players) {
            String there = server(other);
            if (other.getUniqueId().equals(viewer.getUniqueId())
                    || there.isEmpty()
                    || there.equals(here)
                    || !other.isActive()) {
                continue;
            }
            int latency = (int) Math.max(0, other.getPing());
            Optional<TabListEntry> entry = tab.getEntry(other.getUniqueId());
            if (entry.isPresent()) {
                if (entry.get().getLatency() != latency) {
                    entry.get().setLatency(latency);
                }
                continue;
            }
            tab.addEntry(
                    TabListEntry.builder()
                            .tabList(tab)
                            .profile(other.getGameProfile())
                            .displayName(Component.text(other.getUsername()))
                            .latency(latency)
                            .gameMode(0)
                            .listed(true)
                            .build());
        }
    }

    private static String server(Player player) {
        return player.getCurrentServer()
                .map(ServerConnection::getServerInfo)
                .map(i -> i.getName())
                .orElse("");
    }
}
