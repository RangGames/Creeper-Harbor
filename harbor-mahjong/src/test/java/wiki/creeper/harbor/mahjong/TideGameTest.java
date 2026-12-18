package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import java.util.Arrays;
import java.util.Random;
import org.junit.jupiter.api.Test;

class TideGameTest {
    private static TideGame board(int... values) {
        var state = new int[38];
        state[0] = 1;
        System.arraycopy(values, 0, state, 6, values.length);
        return new TideGame(new Random(15), state);
    }

    @Test
    void mergesOnceAndRestores() {
        var game = board(1, 1, 2, 2);
        assertTrue(game.move(TideGame.Direction.LEFT));
        assertEquals(12, game.score());
        byte[] b = game.frame(1);
        assertEquals(2, b[16]);
        assertEquals(3, b[17]);
        assertEquals(1, b[64]);
        assertEquals(1, b[65]);
        game = new TideGame(new Random(1), game.save());
        assertTrue(game.undo());
        assertEquals(0, game.score());
        assertEquals(12, game.save()[2]);
        assertArrayEquals(new int[] {1, 1, 2, 2}, Arrays.copyOfRange(game.save(), 6, 10));
        assertTrue(game.move(TideGame.Direction.RIGHT));
        assertFalse(game.undo());
        game.reset();
        assertEquals(12, game.save()[2]);
        assertEquals(2, Arrays.stream(game.save(), 6, 22).filter(v -> v > 0).count());
    }

    @Test
    void keyboardQueuesOnlyNewPressesAndClearsOnMenu() {
        TideKeys keys = new TideKeys();
        keys.reset(TideKeys.UP);
        assertFalse(keys.press(TideKeys.UP));
        assertNull(keys.poll());
        keys.press(0);
        keys.press(TideKeys.UP);
        keys.press(TideKeys.UP | TideKeys.RIGHT);
        keys.press(TideKeys.RIGHT);
        keys.press(0);
        keys.press(TideKeys.DOWN);
        keys.press(TideKeys.LEFT);
        assertEquals("up", keys.poll());
        assertEquals("right", keys.poll());
        assertEquals("down", keys.poll());
        assertEquals("left", keys.poll());
        assertNull(keys.poll());
        keys.press(0);
        keys.press(TideKeys.RIGHT);
        assertTrue(keys.press(TideKeys.MENU));
        assertNull(keys.poll());
        assertFalse(keys.press(TideKeys.MENU));
        keys.press(0);
        keys.press(TideKeys.LEFT | TideKeys.RIGHT);
        assertNull(keys.poll());
    }

    @Test
    void lostCameraReattachesEvenWhenServerStillHasTarget() {
        TideCamera link = new TideCamera();
        assertEquals(TideCamera.Step.WAIT, link.step(false, false));
        assertEquals(TideCamera.Step.ATTACH, link.step(true, false));
        assertEquals(TideCamera.Step.READY, link.step(true, true));
        assertEquals(TideCamera.Step.WAIT, link.step(false, true));
        for (int i = 0; i < 4; i++) link.step(false, true);
        assertEquals(TideCamera.Step.ATTACH, link.step(true, true));
        for (int i = 0; i < 6; i++) assertEquals(TideCamera.Step.READY, link.step(true, true));
        link.refresh();
        assertEquals(TideCamera.Step.ATTACH, link.step(true, true));
        assertEquals(TideCamera.Step.READY, link.step(true, true));
        for (int i = 0; i < 99; i++) assertEquals(TideCamera.Step.WAIT, link.step(false, true));
        assertEquals(TideCamera.Step.EXIT, link.step(false, true));
    }

    @Test
    void settlingKeepsBoardSaveAndUndoBeyond255Moves() {
        int[] state = board(1, 1, 2, 2).save();
        state[3] = 255;
        var game = new TideGame(new Random(1), state);
        assertTrue(game.move(TideGame.Direction.LEFT));
        int[] saved = game.save();
        byte[] frame = game.frame(3);
        assertTrue(frame[2] > 0);
        assertTrue(game.settle());
        assertFalse(game.settle());
        byte[] stable = game.frame(1);
        assertEquals(0, stable[2]);
        assertArrayEquals(Arrays.copyOfRange(frame, 4, 32), Arrays.copyOfRange(stable, 4, 32));
        assertArrayEquals(saved, game.save());
        assertTrue(game.undo());
        assertEquals(255, game.save()[3]);
    }

    @Test
    void blockedAndVictory() {
        var game = board(10, 1, 0, 0, 10);
        assertFalse(game.move(TideGame.Direction.LEFT));
        assertFalse(game.undo());
        assertTrue(game.move(TideGame.Direction.UP));
        assertTrue(game.won());
        assertEquals(2048, game.score());
        assertTrue(game.move(TideGame.Direction.DOWN));
        assertEquals(11, game.frame(1)[28]);
        assertTrue(board(1, 2, 1, 2, 2, 1, 2, 1, 1, 2, 1, 2, 2, 1, 2, 1).over());
        assertFalse(board(1, 2, 1, 2, 2, 1, 2, 1, 1, 2, 1, 2, 1, 1, 2, 1).over());
    }

    @Test
    void allDirectionsPreserveMassAndChecksum() {
        var random = new Random(27);
        for (int n = 0; n < 200; n++) {
            var game = new TideGame(random, null);
            for (int i = 0; i < 300 && !game.over(); i++) {
                int[] prev = game.save();
                if (!game.move(
                        java.util.List.of(TideGame.Direction.values()).get(random.nextInt(4)))) {
                    assertArrayEquals(prev, game.save());
                    continue;
                }
                byte[] b = game.frame(1);
                int sum = 0;
                for (int k = 0; k < 338; k++) sum += b[k] & 255;
                assertEquals(sum, (b[338] & 255) + 256 * (b[339] & 255));
                int delta = 0;
                for (int k = 0; k < 16; k++) {
                    if (b[16 + k] > 0) delta += 1 << b[16 + k];
                    if (b[32 + k] > 0) delta -= 1 << b[32 + k];
                }
                assertTrue(delta == 2 || delta == 4);
                assertEquals(delta, 1 << b[15 + b[2]]);
            }
        }
    }
}
