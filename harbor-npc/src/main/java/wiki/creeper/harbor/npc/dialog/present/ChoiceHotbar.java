package wiki.creeper.harbor.npc.dialog.present;

import org.bukkit.inventory.PlayerInventory;

/**
 * The client does not send a packet for the currently held slot. Park on 8 only while choices are
 * visible. Both wheel neighbours (7 and 9) are outside the six numbered rows.
 */
final class ChoiceHotbar {
    private static final int REST = 7;
    private int original = -1;

    boolean active() {
        return original >= 0;
    }

    void update(PlayerInventory inventory, boolean numbered) {
        if (numbered == active()) return;
        int current = inventory.getHeldItemSlot();
        int target = select(current, numbered);
        if (current != target) inventory.setHeldItemSlot(target);
    }

    int select(int held, boolean numbered) {
        if (numbered == active()) return held;
        if (numbered) {
            original = held;
            return REST;
        }
        int restored = held == REST ? original : held;
        original = -1;
        return restored;
    }
}
