package wiki.creeper.harbor.npc.dialog.present;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class ChoiceHotbarTest {
    @Test
    void everyNumberCanBeSentRegardlessOfTheOriginalHeldItem() {
        for (int slot = 0; slot < 9; slot++) {
            var keys = new ChoiceHotbar();
            assertEquals(slot, keys.select(slot, false));
            int rest = keys.select(slot, true);
            assertTrue(rest - 1 >= DialogueLayout.VISIBLE && rest + 1 < 9);
            assertEquals(rest, keys.select(rest, true));
            assertTrue(keys.active());
            assertEquals(slot, keys.select(rest, false));
            assertFalse(keys.active());
            assertEquals(slot, keys.select(slot, false));
        }
    }

    @Test
    void anotherPluginsSlotChangeIsNotUndone() {
        var keys = new ChoiceHotbar();
        keys.select(1, true);
        assertEquals(4, keys.select(4, false));
        int rest = keys.select(4, true);
        assertEquals(4, keys.select(rest, false));
    }
}
