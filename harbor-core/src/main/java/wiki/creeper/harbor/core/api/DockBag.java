package wiki.creeper.harbor.core.api;

import java.util.*;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataContainer;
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

    private static ItemStack[] read(PersistentDataContainer data, NamespacedKey key, int size) {
        byte[] raw = data.get(key, PersistentDataType.BYTE_ARRAY);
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
            if (other == null)
                other = read(p.getPersistentDataContainer(), destination, live.length);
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

    // Enqueue before closing a full inventory, where vanilla may drop cursor and crafting items.
    public static void protectWindow(Player p) {
        var top = p.getOpenInventory().getTopInventory();
        boolean crafting = top.getType() == org.bukkit.event.inventory.InventoryType.CRAFTING;
        List<ItemStack> items = new ArrayList<>();
        ItemStack cursor = p.getItemOnCursor();
        if (!cursor.isEmpty()) items.add(cursor.clone());
        if (crafting) {
            for (int i = 1; i < Math.min(5, top.getSize()); i++) {
                var stack = top.getItem(i);
                if (stack != null && !stack.isEmpty()) items.add(stack.clone());
            }
        }
        if (items.isEmpty()) return;
        long free =
                Arrays.stream(p.getInventory().getStorageContents()).filter(DockBag::empty).count();
        if (free >= items.size()) return;
        defer(p.getPersistentDataContainer(), items);
        if (!cursor.isEmpty()) p.setItemOnCursor(null);
        if (crafting) for (int i = 1; i < Math.min(5, top.getSize()); i++) top.setItem(i, null);
    }

    public static void defer(PersistentDataContainer data, List<ItemStack> items) {
        Map<NamespacedKey, byte[]> encoded = new HashMap<>();
        for (boolean building : new boolean[] {false, true}) {
            List<ItemStack> pending = new ArrayList<>();
            for (var item : items)
                if (!empty(item) && building(item) == building) pending.add(item);
            if (pending.isEmpty()) continue;
            NamespacedKey key = building ? EXTRA_DOCK : EXTRA_PLAY;
            var bytes = data.get(key, PersistentDataType.BYTE_ARRAY);
            if (bytes != null)
                pending.addAll(Arrays.asList(ItemStack.deserializeItemsFromBytes(bytes)));
            encoded.put(key, ItemStack.serializeItemsAsBytes(pending));
        }
        encoded.forEach((key, bytes) -> data.set(key, PersistentDataType.BYTE_ARRAY, bytes));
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

    /** Check capacity without mutating either inventory, including while the dock bag is packed. */
    public static boolean fits(Player p, ItemStack item) {
        return insertDock(p, item, false);
    }

    /** Insert a complete stack into the dock inventory or leave both inventories untouched. */
    public static boolean deliver(Player p, ItemStack item) {
        return insertDock(p, item, true);
    }

    private static boolean insertDock(Player p, ItemStack item, boolean commit) {
        if (empty(item) || !building(item)) return false;
        var inv = p.getInventory();
        boolean live = active(p);
        var data = p.getPersistentDataContainer();
        ItemStack[] slots =
                live ? inv.getStorageContents() : read(data, DOCK, inv.getContents().length);
        int storage = inv.getStorageContents().length;
        if (!pack(slots, storage, item)) return false;
        if (commit) {
            if (live) inv.setStorageContents(slots);
            else
                data.set(
                        DOCK,
                        PersistentDataType.BYTE_ARRAY,
                        ItemStack.serializeItemsAsBytes(slots));
        }
        return true;
    }

    /** Work on a copy so even a preflight check cannot mutate a live stack. */
    public static boolean pack(ItemStack[] slots, int storage, ItemStack item) {
        int left = item.getAmount();
        int max = item.getMaxStackSize();
        var next = slots.clone();
        for (int i = 0; i < storage && left > 0; i++) {
            var old = next[i];
            if (empty(old) || !old.isSimilar(item) || old.getAmount() >= max) continue;
            int add = Math.min(left, max - old.getAmount());
            next[i] = old.asQuantity(old.getAmount() + add);
            left -= add;
        }
        for (int i = 0; i < storage && left > 0; i++) {
            if (!empty(next[i])) continue;
            int add = Math.min(left, max);
            next[i] = item.asQuantity(add);
            left -= add;
        }
        if (left > 0) return false;
        System.arraycopy(next, 0, slots, 0, storage);
        return true;
    }

    public static void switchTo(Player p, boolean dock) {
        if (dock == active(p)) return;
        var inv = p.getInventory();
        Exchange e =
                exchange(
                        p.getPersistentDataContainer(),
                        inv.getContents(),
                        inv.getHeldItemSlot(),
                        dock);
        inv.setContents(e.items());
        inv.setHeldItemSlot(e.slot());
        sort(p);
    }

    public static final class Exchange {
        private final ItemStack[] items;
        private final int slot;

        public Exchange(ItemStack[] items, int slot) {
            this.items = items;
            this.slot = slot;
        }

        public ItemStack[] items() {
            return items;
        }

        public int slot() {
            return slot;
        }
    }

    public static Exchange exchange(
            PersistentDataContainer data, ItemStack[] current, int held, boolean dock) {
        if (data.has(PLAY, PersistentDataType.BYTE_ARRAY) == dock)
            throw new IllegalStateException("Bag already active");
        NamespacedKey from = dock ? PLAY : DOCK, to = dock ? DOCK : PLAY;
        NamespacedKey sourceSlot = dock ? PLAY_SLOT : DOCK_SLOT,
                targetSlot = dock ? DOCK_SLOT : PLAY_SLOT;
        ItemStack[] next = read(data, to, current.length);
        int selected =
                Math.clamp(data.getOrDefault(targetSlot, PersistentDataType.INTEGER, 0), 0, 8);
        byte[] encoded = ItemStack.serializeItemsAsBytes(current);
        data.set(from, PersistentDataType.BYTE_ARRAY, encoded);
        data.set(sourceSlot, PersistentDataType.INTEGER, held);
        data.remove(to);
        data.remove(targetSlot);
        return new Exchange(next, selected);
    }
}
