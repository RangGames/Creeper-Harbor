package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.mahjong.BakeryGame.*;

import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class BoutiqueFrameTest {
    @Test
    void cursorStaysOnFloorOrToolbar() {
        for (int i = 0; i < 45; i++) {
            assertEquals(i, BoutiqueFrame.move(BoutiqueFrame.move(i, "left"), "right"));
            assertEquals(i, BoutiqueFrame.move(BoutiqueFrame.move(i, "up"), "down"));
        }
        assertEquals(36, BoutiqueFrame.move(27, "down"));
        assertEquals(44, BoutiqueFrame.move(36, "left"));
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
        var a = frame.encode(game, id, 10, false);
        assertEquals(340, a.length);
        assertEquals(82, a[0]);
        assertEquals(10, a[2]);
        assertEquals(5, a[3]);
        assertEquals(1, a[24]);
        assertEquals(2, a[25]);
        assertEquals(499, (a[26] & 255) + 256 * a[27]);
        assertEquals(1, a[17]);
        assertEquals(2, a[170]);
        v.cell = 22;
        var b = frame.encode(game, id, 10, false);
        assertNotEquals(a[1], b[1]);
        assertEquals(DOOR, b[168]);
        assertEquals(22, b[169]);
        assertArrayEquals(b, frame.encode(game, id, 10, false));
        int sum = 0;
        for (int j = 0; j < 338; j++) sum += b[j] & 255;
        assertEquals(sum, (b[338] & 255) + 256 * (b[339] & 255));
        s.visitors.clear();
        var c = frame.encode(game, id, 10, true);
        assertEquals(255, c[2] & 255);
        assertEquals(0, c[17]);
    }
}
