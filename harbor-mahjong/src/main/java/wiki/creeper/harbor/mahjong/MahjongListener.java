package wiki.creeper.harbor.mahjong;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.plugin.Plugin;

/** Screen clicks, joins and quits, and keeping a seated player in place. */
final class MahjongListener implements Listener {

    private final Plugin plugin;
    private final Tables tables;
    private final Seating seating;

    MahjongListener(Plugin plugin, Tables tables, Seating seating) {
        this.plugin = plugin;
        this.tables = tables;
        this.seating = seating;
    }

    @EventHandler
    public void onClick(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!id.namespace().equals(MahjongDialog.NAMESPACE)
                || !(event.getCommonConnection() instanceof PlayerGameConnection game)) {
            return;
        }
        Player player = game.getPlayer();
        int ev;
        if (id.equals(MahjongDialog.EXIT)) {
            ev = -1;
        } else if (id.value().startsWith(MahjongDialog.EVENT_PREFIX)) {
            try {
                ev = Integer.parseInt(id.value().substring(MahjongDialog.EVENT_PREFIX.length()));
            } catch (NumberFormatException e) {
                return;
            }
        } else {
            return;
        }
        // The event may come from the network thread
        Bukkit.getScheduler()
                .runTask(
                        plugin,
                        () -> {
                            if (!player.isOnline()) {
                                return;
                            }
                            if (ev < 0) {
                                tables.exitPressed(player);
                            } else {
                                tables.click(player, ev);
                            }
                        });
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        if (seating.pending(p)) {
            seating.restore(p, true);
        }
        for (Session s : tables.sessions()) {
            Player seated = Bukkit.getPlayer(s.id);
            if (seated != null && !seated.getUniqueId().equals(p.getUniqueId())) {
                seating.hideFrom(p, seated);
            }
        }
        var _ = tables.rejoin(p);
    }

    /**
     * Seated players do not get chat (it would show through the table screen); a seated player's
     * own line goes over their table instead.
     */
    @EventHandler(ignoreCancelled = true, priority = EventPriority.HIGH)
    public void onChat(io.papermc.paper.event.player.AsyncChatEvent event) {
        event.viewers().removeIf(a -> a instanceof Player p && tables.seated(p.getUniqueId()));
        Player from = event.getPlayer();
        int table = tables.chatTable(from.getUniqueId());
        if (table != 0) {
            event.setCancelled(true);
            net.kyori.adventure.text.Component message = event.message();
            plugin.getServer()
                    .getScheduler()
                    .runTask(plugin, () -> tables.tableChat(from, table, message));
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onQuit(PlayerQuitEvent event) {
        tables.ranked().remove(event.getPlayer().getUniqueId());
        tables.dropped(event.getPlayer());
    }

    @EventHandler(ignoreCancelled = true)
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        Session s = tables.session(event.getPlayer().getUniqueId());
        if (s != null && !s.leaving) {
            event.setCancelled(true);
        }
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void onTeleport(PlayerTeleportEvent event) {
        Session s = tables.session(event.getPlayer().getUniqueId());
        if (s == null || s.leaving) {
            return;
        }
        if (event.getCause() == PlayerTeleportEvent.TeleportCause.SPECTATE) {
            event.setCancelled(true);
            return;
        }
        if (!event.getTo().getWorld().getName().equals(Board.WORLD)) {
            // something else (a /spawn command…) takes the player away: let it, and leave
            tables.leave(event.getPlayer(), false);
        }
    }
}
