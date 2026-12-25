package wiki.creeper.harbor.social.fortune;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.event.FurnitureInteractEvent;

/**
 * The fortune shell: right-clicking the shell furniture (or, for testing, the stand-in block) on
 * the shell server opens the tarot. Also loads and drops each player's fortune on join and quit.
 */
public final class ShellListener implements Listener {

    /** Clicks closer than this are one click (milliseconds). */
    private static final long DEBOUNCE = 500;

    private final FortuneService fortunes;
    private final FortuneMenu menu;
    private final Map<UUID, Long> last = new HashMap<>();

    ShellListener(FortuneService fortunes, FortuneMenu menu) {
        this.fortunes = fortunes;
        this.menu = menu;
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        if (event.getHand() != EquipmentSlot.HAND
                || event.getAction() != Action.RIGHT_CLICK_BLOCK) {
            return;
        }
        Block block = event.getClickedBlock();
        Material shell = Material.matchMaterial(fortunes.bal().shellBlock());
        if (block == null || shell == null || block.getType() != shell) {
            return;
        }
        if (!fortunes.shellServer()) {
            return;
        }
        event.setCancelled(true);
        open(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFurniture(FurnitureInteractEvent event) {
        if (event.pickup() || !fortunes.shellServer()) {
            return;
        }
        if (HarborId.tryParse(fortunes.bal().shellFurniture())
                .filter(id -> id.equals(event.furniture()))
                .isEmpty()) {
            return;
        }
        event.setCancelled(true);
        open(event.player());
    }

    private void open(Player player) {
        long now = System.currentTimeMillis();
        Long before = last.put(player.getUniqueId(), now);
        if (before != null && now - before < DEBOUNCE) {
            return;
        }
        menu.open(player);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        fortunes.load(event.getPlayer());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        last.remove(event.getPlayer().getUniqueId());
        fortunes.quit(event.getPlayer().getUniqueId());
    }
}
