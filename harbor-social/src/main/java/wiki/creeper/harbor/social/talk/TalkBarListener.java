package wiki.creeper.harbor.social.talk;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * The parts of the chat room screen that Core's menus do not cover: clicks on the button bar in the
 * hotbar row (Core's menu listener only serves the chest slots), giving the player's items back to
 * the client when the room closes, and chat lines in chat box mode.
 */
public final class TalkBarListener implements Listener {

    private final TalkService talk;
    private final Tasks tasks;

    public TalkBarListener(TalkService talk, Tasks tasks) {
        this.talk = talk;
        this.tasks = tasks;
    }

    @EventHandler(priority = EventPriority.NORMAL)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof TalkScreen screen)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        int raw = event.getRawSlot();
        if (raw >= TalkScreen.BAR && raw < TalkPackets.SLOTS) {
            player.playSound(player, Menu.CLICK_SOUND, 1f, 1f);
            screen.barClick(raw, event);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof TalkScreen screen)
                || !(event.getPlayer() instanceof Player player)) {
            return;
        }
        TalkPackets.unlisten(player, screen);
        // The close event fires while the room is still the open menu, so an update now would go
        // out under its container id, which the client drops. Resend once the next screen is up.
        var _ =
                tasks.later(
                        1,
                        () -> {
                            if (player.isOnline()
                                    && !(player.getOpenInventory()
                                                    .getTopInventory()
                                                    .getHolder(false)
                                            instanceof TalkScreen)) {
                                player.updateInventory();
                            }
                        });
    }

    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (talk.chatLine(event.getPlayer(), text)) {
            event.setCancelled(true);
        }
    }
}
