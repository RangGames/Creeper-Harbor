package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DecorSlotsTest {
    @Test
    void preservesMatchingSlotsBeforeFillingGaps() {
        assertArrayEquals(
                new int[] {2, 1, -1, 3},
                DecorSlots.plan(
                        new boolean[] {true, true, false, true},
                        new boolean[] {true, false, false, false},
                        3));
    }

    @Test
    void keepsExcessPendingAndNeverUsesEquipmentAsFallback() {
        assertArrayEquals(
                new int[] {-1, -1, -1},
                DecorSlots.plan(
                        new boolean[] {true, false, false}, new boolean[] {true, true, false}, 2));
    }

    @Test
    void exhaustiveSmallInventoriesConserveStacks() {
        for (int mask = 0; mask < 1024; mask++) {
            boolean[] items = new boolean[5], busy = new boolean[5];
            for (int i = 0; i < 5; i++) {
                items[i] = (mask & (1 << i)) != 0;
                busy[i] = (mask & (32 << i)) != 0;
            }
            int[] targets = DecorSlots.plan(items, busy, 4);
            boolean[] filled = busy.clone();
            for (int i = 0; i < 5; i++) {
                if (items[i] && !busy[i]) assertEquals(i, targets[i]);
                if (targets[i] < 0) continue;
                assertTrue(items[i]);
                assertFalse(filled[targets[i]]);
                assertTrue(targets[i] == i || targets[i] < 4);
                filled[targets[i]] = true;
            }
            for (int i = 0; i < 5; i++)
                if (items[i] && targets[i] < 0) for (int j = 0; j < 4; j++) assertTrue(filled[j]);
        }
    }
}
