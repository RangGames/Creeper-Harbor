package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BoutiqueFrameTest {
    @Test
    void mouseRowsMatchFloorAndToolbar() {
        for (int k = 9; k < 45; k++) {
            int start = 10 + 3 * ((k - 9) / 9);
            for (int i = 0; i < 3; i++)
                assertEquals(k, BoutiqueMouse.action(start + i, k % 9, true));
            int line = 7 + 2 * ((k - 9) / 9);
            assertEquals(k, BoutiqueMouse.action(line, k % 9, false));
            assertEquals(k, BoutiqueMouse.action(line + 1, k % 9, false));
        }
        assertEquals(0, BoutiqueMouse.action(15, 4, false));
        assertArrayEquals(new int[] {63, 46, 47, 89}, BoutiqueMouse.toolbar(Phase.FIT));
        assertArrayEquals(new int[] {45, 50, 51, 89}, BoutiqueMouse.toolbar(Phase.OPEN));
        assertArrayEquals(new int[] {45, 46, 47, 52}, BoutiqueMouse.toolbar(Phase.REST));
        assertEquals(294, BoutiqueMouse.edge(9));
        assertEquals(12, BoutiqueMouse.edge(0));
    }

    @Test
    void sharedScaleAndMeasuredDialog() {
        assertEquals(0, BoutiqueMouse.sharedScale("0"));
        assertEquals(2, BoutiqueMouse.sharedScale("2"));
        assertEquals(0, BoutiqueMouse.sharedScale("9"));
        assertEquals(0, BoutiqueMouse.sharedScale(""));
        // The observed 1410x781 client dialog occupied [390,1018) x [126,466).
        int unit = (1018 - 390) / 314;
        assertEquals(2, unit);
        assertEquals(170 * unit, 466 - 126);
        for (int k = 9; k < 45; k++) {
            int x =
                    390
                            + 4 * unit
                            + (BoutiqueMouse.edge(k % 9) + BoutiqueMouse.edge(k % 9 + 1))
                                    * unit
                                    / 2;
            int line = 8 + 2 * ((k - 9) / 9);
            int y = 126 + 4 * unit + 9 * line * unit;
            assertTrue(x >= 398 && x < 1010);
            assertEquals(k, BoutiqueMouse.action((y - 134) / 18, k % 9, false));
        }
    }

    @Test
    void automaticScaleUsesTheSameEstimateForMenusAndShop() {
        var frame = new BoutiqueFrame();
        frame.panel =
                BoutiqueMenus.build(new BoutiqueControls.View(new UUID(0, 1)), java.util.Map.of());
        for (boolean wide : new boolean[] {false, true}) {
            for (int choice = 0; choice <= 9; choice++) {
                int scale = BoutiqueMouse.frameScale(choice, wide);
                int expected = choice == 9 ? 0 : choice;
                UUID id = new UUID(0, 1);
                var menu = frame.encode(null, id, scale, true);
                assertEquals(expected, menu[18]);
                assertEquals(0, menu[19]);
                assertEquals(expected + (wide ? 16 : 0), frame.encode(null, id, scale, false)[2]);
            }
        }
    }

    @Test
    void menuGeometryIsSeparateFromShopScale() {
        var frame = new BoutiqueFrame();
        UUID id = new UUID(0, 1);
        frame.panel = new BoutiquePanel(true, 11, 92, false);
        frame.panel.add(408, 3, 51, 8, 1, 12, 17, "가판대", "");
        var menu = frame.encode(null, id, 18, true);
        assertEquals(255, menu[2] & 255);
        assertEquals(2, menu[18]);
        assertEquals(1, menu[19]);
        assertEquals(25, menu[20]);
        assertEquals(408, (menu[24] & 255) + 256 * (menu[26] / 32));
        assertEquals(17, menu[26] % 32);
        assertEquals(13, menu[29]);
        var shop = frame.encode(null, id, 18, false);
        assertEquals(18, shop[2]);
        assertEquals(0, shop[18] | shop[19] | shop[20]);
    }

    @Test
    void wireFormatAndAnimation() {
        var id = new UUID(0, 1);
        BakeryGame game = new BakeryGame(new Random(42));
        game.add(id, "매장");
        Shop s = game.shops.get(id);
        s.build(0, Build.SHELF);
        s.register(0, 0, 1);
        s.racks.get(0).trays.get(0).stock = 499;
        var frame = new BoutiqueFrame();
        var v = new Visitor("여성", 1500, 2);
        s.visitors.add(v);
        game.phase = Phase.OPEN;
        var a = frame.encode(game, id, 2, false);
        assertEquals(340, a.length);
        assertEquals(82, a[0]);
        assertEquals(2, a[2]);
        assertEquals(5, a[3]);
        assertEquals(1, a[24]);
        assertEquals(2, a[25]);
        assertEquals(499, (a[26] & 255) + 256 * a[27]);
        assertEquals(1, a[17]);
        assertEquals(2, a[170]);
        v.cell = 22;
        var b = frame.encode(game, id, 2, false);
        assertNotEquals(a[1], b[1]);
        assertEquals(DOOR, b[168]);
        assertEquals(22, b[169]);
        assertArrayEquals(b, frame.encode(game, id, 2, false));
        int sum = 0;
        for (int j = 0; j < 338; j++) sum += b[j] & 255;
        assertEquals(sum, (b[338] & 255) + 256 * (b[339] & 255));
        s.visitors.clear();
        var c = frame.encode(game, id, 2, true);
        assertEquals(255, c[2] & 255);
        assertEquals(0, c[17]);
    }
}
