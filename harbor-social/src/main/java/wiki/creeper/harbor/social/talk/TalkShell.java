package wiki.creeper.harbor.social.talk;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.core.api.MessageService;

/**
 * The Sora Talk shell (proposed): a nautilus shell item marked {@code harbor:talk_shell}. Using it
 * (right click) opens the Sora Talk menu, where the player changes the room or switches it off.
 */
public final class TalkShell {

    static final NamespacedKey KEY = new NamespacedKey("harbor", "talk_shell");

    private TalkShell() {}

    static ItemStack create(MessageService msg) {
        ItemStack stack = ItemStack.of(Material.NAUTILUS_SHELL);
        stack.setData(DataComponentTypes.ITEM_NAME, msg.get("social.talk.shell_name"));
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        List.of(
                                plain(msg.get("social.talk.shell_lore_1")),
                                plain(msg.get("social.talk.shell_lore_2")),
                                plain(msg.get("social.talk.shell_lore_3")))));
        stack.setData(DataComponentTypes.MAX_STACK_SIZE, 1);
        stack.editPersistentDataContainer(pdc -> pdc.set(KEY, PersistentDataType.BYTE, (byte) 1));
        return stack;
    }

    public static boolean is(ItemStack stack) {
        return stack.getType() == Material.NAUTILUS_SHELL
                && stack.getPersistentDataContainer().has(KEY, PersistentDataType.BYTE);
    }

    static boolean has(Player player) {
        for (ItemStack s : player.getInventory().getContents()) {
            if (s != null && is(s)) {
                return true;
            }
        }
        return false;
    }

    private static Component plain(Component c) {
        return c.decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }
}
