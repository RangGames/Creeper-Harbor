package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BoutiqueFrameTest {
    @Test
    void mouseRowsMatchFloorAndToolbar() {
        for (int k = 9; k <= 53; k++) {
            int line = k >= 45 ? 16 : 7 + 2 * ((k - 9) / 9);
            assertEquals(k, BoutiqueMouse.action(line, k % 9));
            assertEquals(k, BoutiqueMouse.action(line + 1, k % 9));
        }
        assertEquals(0, BoutiqueMouse.action(15, 4));
        assertEquals(306, BoutiqueMouse.edge(9, false));
        assertEquals(294, BoutiqueMouse.edge(9, true));
        assertEquals(12, BoutiqueMouse.edge(0, true));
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
