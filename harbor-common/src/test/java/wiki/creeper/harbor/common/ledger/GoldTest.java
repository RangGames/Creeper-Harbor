package wiki.creeper.harbor.common.ledger;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class GoldTest {
    @Test
    void exactCarryAndBorrow() {
        for (int before = 0; before < 100; before++)
            for (int change = -99; change < 100; change++) {
                var result = Gold.change(3, change, before);
                assertEquals(300 + before + change, 100 * result.delta() + result.after());
                assertEquals(300 + change, 100 * result.delta() + result.adjustment());
                assertEquals(Math.floorMod(before + change, 100), result.after());
            }
        assertEquals("1,000.01", Gold.format(1000, 1));
        assertEquals("0.05", Gold.price(5));
        assertEquals("500", Gold.price(50000));
    }
}
