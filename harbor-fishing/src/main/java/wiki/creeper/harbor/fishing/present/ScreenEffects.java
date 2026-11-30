package wiki.creeper.harbor.fishing.present;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.Equippable;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.scheduler.BukkitTask;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.fishing.content.FishingPresets;

/**
 * Personal camera overlay of a stage ("4. Fishing presentation" 1.3) shown through a client-only
 * head item (sendEquipmentChange of an item whose equippable component has camera_overlay; the real
 * helmet is untouched and re-sent afterwards). Screen color and distortion (the legendary bite
 * look) are drawn by the shared shader layer ({@link FishingFx}), not by an extra post effect: a
 * second post effect would hide the shared bus. Main thread only.
 */
final class ScreenEffects {

    private record Active(BukkitTask end) {}

    private final Tasks tasks;
    private final Map<UUID, Active> active = new HashMap<>();

    ScreenEffects(Tasks tasks) {
        this.tasks = tasks;
    }

    void play(Player player, FishingPresets.Stage stage) {
        String overlay = stage.cameraOverlay();
        if (overlay == null) {
            return;
        }
        clear(player);
        ItemStack mask = ItemStack.of(Material.PAPER);
        mask.setData(
                DataComponentTypes.EQUIPPABLE,
                Equippable.equippable(EquipmentSlot.HEAD).cameraOverlay(Key.key(overlay)).build());
        player.sendEquipmentChange(player, EquipmentSlot.HEAD, mask);
        BukkitTask end = tasks.later(stage.effectTicks(), () -> clear(player));
        active.put(player.getUniqueId(), new Active(end));
    }

    /** Removes this presentation's overlay (quit, next bite). */
    void clear(Player player) {
        Active current = active.remove(player.getUniqueId());
        if (current == null) {
            return;
        }
        current.end().cancel();
        if (player.isOnline()) {
            ItemStack helmet = player.getInventory().getHelmet();
            player.sendEquipmentChange(
                    player, EquipmentSlot.HEAD, helmet == null ? ItemStack.empty() : helmet);
        }
    }
}
