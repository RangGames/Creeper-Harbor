package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.SellBar;

class SellMenuTest {
    @Test
    void allNineSlotsMatchTheVisibleControls() {
        assertEquals(45, SellMenu.DEPOSIT);
        assertSpan(SellBar.FILL, 45, 45);
        assertSpan(SellBar.INFO, 46, 46);
        assertSpan(SellBar.KEEP, 47, 48);
        assertSpan(SellBar.SELL, 49, 50);
        assertSpan(SellBar.RETURN_PROTECTED, 51, 52);
        assertSpan(SellBar.CLOSE, 53, 53);
    }

    private static void assertSpan(SellBar control, int first, int last) {
        assertEquals(first, control.first());
        assertEquals(last, control.last());
        for (int raw = first; raw <= last; raw++) {
            assertEquals(control, SellBar.at(raw), "slot " + raw);
        }
    }

    @Test
    void bothHalvesDispatchTheSameActionAndDisabledReturnsNeverSell() {
        for (boolean delivery : List.of(false, true)) {
            for (boolean precious : List.of(false, true)) {
                assertEquals(SellBar.FILL, SellMenu.action(45, delivery, precious));
                assertNull(SellMenu.action(46, delivery, precious));
                for (int raw : List.of(47, 48)) {
                    assertEquals(
                            delivery ? SellBar.KEEP : null,
                            SellMenu.action(raw, delivery, precious),
                            "delivery slot " + raw);
                }
                for (int raw : List.of(49, 50)) {
                    assertEquals(SellBar.SELL, SellMenu.action(raw, delivery, precious));
                }
                for (int raw : List.of(51, 52)) {
                    assertEquals(
                            precious ? SellBar.RETURN_PROTECTED : null,
                            SellMenu.action(raw, delivery, precious),
                            "protected slot " + raw);
                }
                assertEquals(SellBar.CLOSE, SellMenu.action(53, delivery, precious));
            }
        }
    }

    @Test
    void depositPlayerInventoryAndOutsideClicksNeverTriggerControls() {
        assertNull(SellMenu.action(-999, true, true));
        assertNull(SellMenu.action(-1, true, true));
        for (int raw = 0; raw < 90; raw++) {
            if (raw < 45 || raw >= 54) {
                assertNull(SellMenu.action(raw, true, true), "slot " + raw);
            }
        }
    }
}
