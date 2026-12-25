package wiki.creeper.harbor.npc.dialog.present;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class DialogueTurnTest {
    @Test
    void startsAtCurrentViewAndEasesToFace() {
        var turn = DialogueTurn.begin(65, 30, -25, -10, 12);
        int end = 12 + turn.duration();
        assertEquals(65f, turn.yawAt(-25, 12));
        assertEquals(30f, turn.pitchAt(-10, 12));
        for (int tick = 13; tick <= end; tick++) {
            assertTrue(turn.yawAt(-25, tick) < turn.yawAt(-25, tick - 1));
            assertTrue(turn.pitchAt(-10, tick) < turn.pitchAt(-10, tick - 1));
        }
        assertTrue(turn.progress(13) < 1f / turn.duration());
        assertTrue(1 - turn.progress(end - 1) < 1f / turn.duration());
        assertEquals(-25f, turn.yawAt(-25, end));
        assertEquals(-10f, turn.pitchAt(-10, end + 1));
    }

    @Test
    void crossesYawBoundaryByTheShortArc() {
        var turn = DialogueTurn.begin(179, 5, -179, 5, 0);
        assertEquals(181f, turn.yawAt(-179, turn.duration()));
        assertEquals(-2f, DialogueTurn.shortest(358));
        assertEquals(2f, DialogueTurn.shortest(-358));
    }
}
