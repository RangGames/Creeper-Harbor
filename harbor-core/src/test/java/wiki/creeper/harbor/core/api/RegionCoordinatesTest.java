package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

class RegionCoordinatesTest {
    @Test
    void checksEachDestinationSeparately() {
        String text = "(-44, 29, -38) · (960, 29, -934)";
        assertEquals(
                "(-44, 29, -38) · ???",
                RegionCoordinates.filter(text, (x, z) -> x == -44 && z == -38));
        assertEquals(text, RegionCoordinates.filter(text, (x, z) -> true));
    }

    @Test
    void hidesCoordinatesBeforePageWrapping() {
        for (String text :
                new String[] {
                    "X 970 Z -720",
                    "X 9 / Z 2006",
                    "X -3150, Z 450",
                    "X 24.5, Y 63, Z 60.5",
                    "(973,48,-898)"
                }) assertEquals("???", RegionCoordinates.filter(text, (x, z) -> false));
    }

    @Test
    void preservesPricesProgressAndDistances() {
        String text = "15,000 · 3/10 · 48m (1, 2)";
        assertEquals(text, RegionCoordinates.filter(text, (x, z) -> false));
    }
}
