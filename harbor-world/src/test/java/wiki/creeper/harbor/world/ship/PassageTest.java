package wiki.creeper.harbor.world.ship;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PassageTest {
    @Test
    void quarteringWindChangesByHull() {
        var sea = new SeaConditions(0, 0);
        assertEquals(0.14, sea.effect("rowboat", 0, 0.12, 0.08), 1e-8);
        assertEquals(0.20, sea.effect("harbor_trawler", 0, 0.12, 0.08), 1e-8);
        assertEquals(0.29, sea.effect("ocean_explorer", 0, 0.12, 0.08), 1e-8);
        assertEquals(0, sea.effect("icebreaker", 180, 0.12, 0.08), 1e-8);
        assertTrue(sea.effect("harbor_trawler", 180, 0.12, 0.08) < 0);
    }

    @Test
    void steeringHandlesYawWrap() {
        assertEquals("↑", SeaConditions.arrow(0, 360));
        assertEquals("←", SeaConditions.arrow(0, 90));
        assertTrue(SeaConditions.steered(-145, 170, false));
        assertFalse(SeaConditions.steered(-145, 170, true));
        assertTrue(SeaConditions.steered(145, -170, true));
        assertFalse(SeaConditions.steered(-175, 170, false));
    }

    @Test
    void currentsAreLocalButWindIsShared() {
        var a = SeaConditions.at(0, 0, 500, 240);
        var b = SeaConditions.at(300, -50, 500, 240);
        assertEquals(a.wind(), b.wind());
        assertNotEquals(a.current(), b.current());
        assertNotEquals(a.wind(), SeaConditions.at(0, 0, 740, 240).wind());
    }

    @Test
    void contractHasOneReferencePerRouteAndDispatchDay() {
        var c = new Consignment(1, 12345, 1, "palm_island", false);
        assertEquals(c, Consignment.decode(c.encode(), 1));
        assertEquals(c.exchange(), Consignment.decode(c.exchange().encode(), 1));
        assertNull(Consignment.decode(c.encode(), 2));
        assertNull(Consignment.decode("1:bad:1:x:false", 1));
        assertEquals(c.reference(), c.exchange().reference());
        assertEquals(c.reference(), new Consignment(1, 12345, 2, "palm_island", false).reference());
        assertNotEquals(
                c.reference(), new Consignment(1, 12346, 1, "palm_island", false).reference());
        assertFalse(c.enough(0, 2100, 48));
        assertTrue(c.enough(2010, 2100, 48));
    }

    @Test
    void tradeRateIsBoundedAndBonusAppliesOnce() {
        for (int i = 0; i < 40; i++) {
            long price = Consignment.price(i, "seal_rock", 100, 0);
            assertTrue(price >= 90 && price <= 110);
            assertEquals(Math.round(price * 1.15), Consignment.price(i, "seal_rock", 100, 0.15));
        }
    }
}
