package wiki.creeper.harbor.core.gui;

import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.plugin.java.JavaPlugin;
import wiki.creeper.harbor.core.api.ContentGuides;

/**
 * While a Harbor GUI is open, blocks all item movement and handles only button clicks. Closing a
 * menu that was opened from another menu shows that menu again.
 */
public final class MenuListener implements Listener {
    private final ContentGuides guides;

    public MenuListener(ContentGuides guides) {
        this.guides = guides;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void opened(InventoryOpenEvent event) {
        if (event.getPlayer() instanceof Player player
                && event.getInventory().getHolder(false) instanceof Menu menu) {
            var topic = menu.guideTopic();
            if (topic != null) guides.used(player, topic);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu menu) {
            event.setCancelled(true);
            if (event.getRawSlot() >= 0
                    && event.getRawSlot() < event.getView().getTopInventory().getSize()) {
                menu.handleClick(event);
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof Menu menu
                && event.getPlayer() instanceof Player player) {
            menu.handleClose(player);
            // Esc on a menu opened from another menu goes back one step. Only when the player
            // closed it: a plugin close or another screen opening is not "back"
            if (event.getReason() == InventoryCloseEvent.Reason.PLAYER) {
                Bukkit.getScheduler()
                        .runTask(
                                JavaPlugin.getProvidingPlugin(MenuListener.class),
                                () -> {
                                    if (player.isOnline()
                                            && player.getOpenInventory().getTopInventory().getType()
                                                    == InventoryType.CRAFTING) {
                                        menu.back(player);
                                    }
                                });
            }
        }
    }
}
