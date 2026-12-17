package wiki.creeper.harbor.world.housing;

import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.world.WorldKit;

/**
 * A player's building items travel in the same inventory snapshot as the empty slots they leave
 * behind. No credit or debit of the palette is involved. Main thread only.
 */
final class DecorCarry {
    private final WorldKit kit;
    private final DecorManager decor;
    private final NamespacedKey key;

    DecorCarry(WorldKit kit, DecorManager decor) {
        this.kit = kit;
        this.decor = decor;
        key = kit.key("decor_carry");
    }

    private static boolean[] present(ItemStack[] stacks) {
        boolean[] result = new boolean[stacks.length];
        for (int i = 0; i < stacks.length; i++) {
            result[i] = stacks[i] != null && !stacks[i].isEmpty();
        }
        return result;
    }

    private static boolean any(boolean[] flags) {
        for (boolean f : flags) if (f) return true;
        return false;
    }

    /** Move only recognized decor. Unclaimed stacks remain packed until space is available. */
    void transfer(Player player, boolean unpack) {
        var data = player.getPersistentDataContainer();
        byte[] bytes = data.get(key, PersistentDataType.BYTE_ARRAY);
        if (unpack && bytes == null) return;
        var inventory = player.getInventory();
        ItemStack[] live = inventory.getContents();
        ItemStack[] packed;
        try {
            packed =
                    bytes == null
                            ? new ItemStack[live.length]
                            : ItemStack.deserializeItemsFromBytes(bytes);
        } catch (RuntimeException e) {
            kit.log().error("부두 장식 복원 실패: {}", player.getUniqueId(), e);
            return;
        }
        if (packed.length != live.length) return;
        ItemStack[] from = unpack ? packed : live;
        ItemStack[] to = unpack ? live : packed;
        boolean[] move = present(from);
        for (int i = 0; i < move.length; i++) {
            if (move[i] && !decor.isDecor(from[i])) move[i] = false;
        }
        if (!any(move)) return;
        int[] slots = DecorSlots.plan(move, present(to), inventory.getStorageContents().length);
        boolean changed = false;
        for (int i = 0; i < slots.length; i++) {
            if (slots[i] < 0) continue;
            to[slots[i]] = from[i];
            from[i] = null;
            changed = true;
        }
        boolean pending = any(present(packed));
        if (changed) {
            if (pending) {
                data.set(
                        key,
                        PersistentDataType.BYTE_ARRAY,
                        ItemStack.serializeItemsAsBytes(packed));
            } else {
                data.remove(key);
            }
            for (int i = 0; i < slots.length; i++) {
                if (slots[i] < 0) continue;
                int slot = unpack ? slots[i] : i;
                inventory.setItem(slot, live[slot]);
            }
            kit.api().players().saveSoon(player.getUniqueId());
        }
        if (unpack) {
            kit.actionBar(player, pending ? "world.decor.resume_full" : "world.decor.resumed");
        }
    }
}
