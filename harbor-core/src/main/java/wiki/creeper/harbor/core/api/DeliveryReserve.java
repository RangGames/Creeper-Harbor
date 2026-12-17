package wiki.creeper.harbor.core.api;

import java.util.Map;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Main-thread preview of items needed by active quest deliveries, by supplied slot. */
public interface DeliveryReserve {
    Map<Integer, Integer> required(
            Player owner, @org.jspecify.annotations.Nullable ItemStack[] contents);
}
