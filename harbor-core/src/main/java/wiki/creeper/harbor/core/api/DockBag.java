package wiki.creeper.harbor.core.api;

import java.util.*;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * One active inventory, one inactive bag, both inside the same inventory snapshot. PLAY is present
 * exactly while building. A server without World can resume a crash snapshot.
 */
public final class DockBag {
    private DockBag() {}

    private static NamespacedKey key(String path) {
        return new NamespacedKey("harbor-world", path);
    }

    private static final NamespacedKey PLAY = key("play_bag"),
            DOCK = key("dock_bag"),
            EXTRA_PLAY = key("pending_play"),
            EXTRA_DOCK = key("pending_dock"),
            PLAY_SLOT = key("play_slot"),
            DOCK_SLOT = key("dock_slot"),
            DECOR = key("decor"),
            CRAFTED = key("decor_crafted");

    public static boolean active(Player p) {
        return p.getPersistentDataContainer().has(PLAY, PersistentDataType.BYTE_ARRAY);
    }

    private static boolean building(ItemStack stack) {
        var data = stack.getPersistentDataContainer();
        return data.has(DECOR, PersistentDataType.STRING)
                || data.has(CRAFTED, PersistentDataType.STRING);
    }

    private static boolean empty(ItemStack stack) {
        return stack == null || stack.isEmpty();
    }

    private static ItemStack[] read(Player p, NamespacedKey key, int size) {
        byte[] raw = p.getPersistentDataContainer().get(key, PersistentDataType.BYTE_ARRAY);
        ItemStack[] slots =
                raw == null ? new ItemStack[size] : ItemStack.deserializeItemsFromBytes(raw);
        if (slots.length != size) throw new IllegalStateException("Unexpected bag size");
        return slots;
    }

    /** Move misplaced grants or legacy decor only into free slots. Never discard overflow. */
    public static void sort(Player p) {
        boolean dock = active(p);
        var inv = p.getInventory();
        ItemStack[] live = inv.getContents();
        NamespacedKey destination = dock ? PLAY : DOCK;
        ItemStack[] other = null;
        int storage = inv.getStorageContents().length;
        List<ItemStack> overflow = new ArrayList<>();
        for (int i = 0; i < live.length; i++) {
            if (empty(live[i]) || building(live[i]) == dock) continue;
            if (other == null) other = read(p, destination, live.length);
            int slot = i < storage && empty(other[i]) ? i : 0;
            while (slot < storage && !empty(other[slot])) slot++;
            if (slot == storage) overflow.add(live[i]);
            else other[slot] = live[i];
            live[i] = null;
        }
        if (other == null) return;
        byte[] bytes = ItemStack.serializeItemsAsBytes(other);
        var data = p.getPersistentDataContainer();
        if (!overflow.isEmpty()) {
            NamespacedKey key = dock ? EXTRA_PLAY : EXTRA_DOCK;
            byte[] raw = data.get(key, PersistentDataType.BYTE_ARRAY);
            if (raw != null)
                overflow.addAll(Arrays.asList(ItemStack.deserializeItemsFromBytes(raw)));
            data.set(key, PersistentDataType.BYTE_ARRAY, ItemStack.serializeItemsAsBytes(overflow));
            p.sendMessage(dock ? "일반 가방에 빈칸이 생기면 보류된 물품이 돌아옵니다." : "부두 가방에 빈칸이 생기면 보류된 장식이 돌아옵니다.");
        }
        data.set(destination, PersistentDataType.BYTE_ARRAY, bytes);
        inv.setContents(live);
    }

    public static boolean restorePending(Player p) {
        var data = p.getPersistentDataContainer();
        NamespacedKey key = active(p) ? EXTRA_DOCK : EXTRA_PLAY;
        if (!data.has(key, PersistentDataType.BYTE_ARRAY)) return false;
        var inv = p.getInventory();
        if (inv.firstEmpty() < 0) return false;
        byte[] raw = data.get(key, PersistentDataType.BYTE_ARRAY);
        if (raw == null) return false;
        ItemStack[] pending = ItemStack.deserializeItemsFromBytes(raw);
        ItemStack[] storage = inv.getStorageContents();
        int n = 0;
        for (int i = 0; i < storage.length && n < pending.length; i++) {
            if (empty(storage[i])) storage[i] = pending[n++];
        }
        if (n == 0) return false;
        if (n == pending.length) data.remove(key);
        else
            data.set(
                    key,
                    PersistentDataType.BYTE_ARRAY,
                    ItemStack.serializeItemsAsBytes(
                            Arrays.copyOfRange(pending, n, pending.length)));
        inv.setStorageContents(storage);
        return true;
    }

    public static void switchTo(Player p, boolean dock) {
        if (dock == active(p)) return;
        var inv = p.getInventory();
        var data = p.getPersistentDataContainer();
        NamespacedKey from = dock ? PLAY : DOCK, to = dock ? DOCK : PLAY;
        NamespacedKey sourceSlot = dock ? PLAY_SLOT : DOCK_SLOT,
                targetSlot = dock ? DOCK_SLOT : PLAY_SLOT;
        ItemStack[] current = inv.getContents();
        ItemStack[] next = read(p, to, current.length);
        int selected =
                Math.clamp(data.getOrDefault(targetSlot, PersistentDataType.INTEGER, 0), 0, 8);
        byte[] encoded = ItemStack.serializeItemsAsBytes(current);
        data.set(from, PersistentDataType.BYTE_ARRAY, encoded);
        data.set(sourceSlot, PersistentDataType.INTEGER, inv.getHeldItemSlot());
        data.remove(to);
        data.remove(targetSlot);
        inv.setContents(next);
        inv.setHeldItemSlot(selected);
        sort(p);
    }
}
