package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class ShipPennantsTest {
    @Test
    void preservesAllPixelsAndCloth() {
        int[] rgb =
                ShipPennants.colors(
                        "FFFFFF" + "------".repeat(7) + "000000" + "------".repeat(54) + "03acFF",
                        0x123456);
        assertEquals(65, rgb.length);
        assertEquals(0xffffff, rgb[0]);
        assertEquals(0x123456, rgb[7]);
        assertEquals(0, rgb[8]);
        assertEquals(0x03acff, rgb[63]);
        assertEquals(0x123456, rgb[64]);
    }

    @Test
    void restoresDefaultForMissingEmptyOrBadBadge() {
        for (String grid :
                new String[] {
                    null, "", "------".repeat(64), "FFFFFF".repeat(63), "00000G".repeat(64)
                }) assertEquals(0, ShipPennants.colors(grid, 0).length);
    }
}
