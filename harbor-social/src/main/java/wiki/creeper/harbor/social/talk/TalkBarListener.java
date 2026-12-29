package wiki.creeper.harbor.social.talk;

import io.papermc.paper.event.player.AsyncChatEvent;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * The parts of Sora Talk that come through events: clicks on the room screen's button bar in the
 * hotbar row (Core's menu listener only serves the chest slots), giving the player's items back to
 * the client when the room closes, chat lines while a room is on, F (swap hands, without Shift: the
 * emote wheel has Shift+F) to switch Sora Talk on and off, and using the Sora Talk shell.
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

    @EventHandler
    public void onFleetChannel(wiki.creeper.harbor.core.api.event.FleetChatEnabledEvent event) {
        talk.yieldToFleet(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        var player = event.getPlayer();
        Long room = talk.chatRoom(player.getUniqueId());
        if (room == null) return;
        String text = PlainTextComponentSerializer.plainText().serialize(event.message());
        if (text.startsWith("#")) {
            // Change only this event. Resubmitting via Player.chat could capture a different
            // private message, or interpret a leading slash as a command.
            String rest = text.substring(1).strip();
            if (rest.isEmpty()) event.setCancelled(true);
            else event.message(net.kyori.adventure.text.Component.text(rest));
            return;
        }
        event.setCancelled(true);
        talk.chatLine(player, room, text);
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        Player player = event.getPlayer();
        if (player.isSneaking()) {
            return;
        }
        event.setCancelled(true);
        talk.toggle(player);
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onUse(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        ItemStack item = event.getItem();
        if (event.getHand() != EquipmentSlot.HAND
                || !event.getAction().isRightClick()
                || item == null
                || !TalkShell.is(item)) {
            return;
        }
        event.setUseItemInHand(org.bukkit.event.Event.Result.DENY);
        event.setUseInteractedBlock(org.bukkit.event.Event.Result.DENY);
        talk.openMenu(event.getPlayer());
    }
}
