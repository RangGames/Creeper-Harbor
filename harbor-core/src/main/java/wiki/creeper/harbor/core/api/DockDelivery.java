package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.HarborId;

/** Main-thread settlement for paid purchases. Never write into an expired player session. */
public final class DockDelivery {
    private DockDelivery() {}

    public static void give(HarborApi api, Player player, ItemStack stack) {
        if (!DockBag.deliver(player, stack)) {
            DockBag.defer(player.getPersistentDataContainer(), java.util.List.of(stack));
            api.messages().send(player, "world.decor.inventory_full");
        }
        api.players().saveSoon(player.getUniqueId());
    }

    /** The old balance is used only to recover a purchase interrupted by quit or handoff. */
    public static CompletableFuture<Void> paid(
            HarborApi api, Player player, HarborId id, ItemStack stack) {
        UUID uuid = player.getUniqueId();
        if (player.isOnline() && !player.isDead() && !api.players().frozen(uuid)) {
            give(api, player, stack);
            return CompletableFuture.completedFuture(null);
        }
        int amount = stack.getAmount();
        return api.database()
                .asyncVoid(
                        c -> {
                            try (var ps =
                                    c.prepareStatement(
                                            "INSERT INTO housing_decor_owned (uuid, decor_id, count) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE count = count + VALUES(count)")) {
                                ps.setObject(1, uuid);
                                ps.setString(2, id.toString());
                                ps.setInt(3, amount);
                                ps.executeUpdate();
                            }
                        });
    }
}
