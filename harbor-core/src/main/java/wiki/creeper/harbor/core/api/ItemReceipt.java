package wiki.creeper.harbor.core.api;

import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;

/** Reports actual delivery quantities. Call on the main thread, after committing the reward. */
public final class ItemReceipt {
    private ItemReceipt() {}

    public static void show(
            MessageService messages, Player player, String key, Component name, int amount) {
        if (amount > 0 && player.isOnline()) {
            if ("receipt.inventory".equals(key) && ActivityFeed.item(player, name, amount)) return;
            messages.send(
                    player,
                    key,
                    Placeholder.component("name", name),
                    Placeholder.unparsed("amount", Integer.toString(amount)));
        }
    }

    /** Bukkit may mutate the input stack. Capture the name and amount before inserting. */
    public static Map<Integer, ItemStack> insert(
            MessageService messages, Player player, ItemStack stack) {
        int count = stack.getAmount();
        Component name = stack.effectiveName();
        var left = player.getInventory().addItem(stack);
        int remaining = left.values().stream().mapToInt(ItemStack::getAmount).sum();
        show(messages, player, "receipt.inventory", name, count - remaining);
        return left;
    }

    /** For callers that drop the entire remainder at the player's feet. */
    public static Map<Integer, ItemStack> withDrop(
            MessageService messages, Player player, ItemStack stack) {
        var left = insert(messages, player, stack);
        for (ItemStack rest : left.values()) {
            show(messages, player, "receipt.ground", rest.effectiveName(), rest.getAmount());
        }
        return left;
    }
}
