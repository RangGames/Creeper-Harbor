package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.Random;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.RaftHunt.Move;
import wiki.creeper.harbor.boss.logic.RaftHunt.Step;
import wiki.creeper.harbor.boss.logic.RaftHunt.Use;

class RaftHuntTest {
    private static final UUID A = new UUID(0, 1);
    private static final UUID B = new UUID(0, 2);

    @Test
    void raftRollsBothWaysWithoutLosingAlignmentWithTheSolidFloor() {
        for (int side : new int[] {-1, 1}) {
            var motion = new DeckMotion(new DeckMotion.Rules(0, 0, 120, .6));
            motion.tilt(side * 8, 46, 0);
            motion.jolt(.43);
            for (int tick = 0; tick < 100; tick++) {
                motion.tick(tick);
                var pose = motion.raftPose(tick);
                for (double x = -5.5; x <= 5.5; x += .5)
                    assertTrue(Math.abs(pose.toWorld(x, 0, 0)[1]) < .45);
                if (tick == 25) assertEquals(side * 3.5, pose.roll());
            }
            assertEquals(DeckMotion.Pose.REST, motion.raftPose(100));
        }
    }

    @Test
    void openingFacesTheCrewAndStaysAboveTheWaterAtAnyServerUptime() {
        for (long start : new long[] {0, 314159, 999999}) {
            var hunt = new RaftHunt(new Random(1), 160, 60);
            hunt.begin(start);
            assertEquals(3, hunt.target(start).x(), .1);
            assertTrue(hunt.target(start).z() < -11);
            for (int i = 0; i < 80; i++) {
                var pose = hunt.target(start + i);
                assertTrue(pose.y() >= -.21);
                assertEquals(12, Math.hypot(pose.x(), pose.z()), .001);
            }
            hunt.net(start + 80);
            assertTrue(hunt.target(start + 81).y() > 0);
        }
    }

    @Test
    void soloAndDuoCanFinishWithoutHooksOrTimedKeyPresses() {
        for (boolean slow : new boolean[] {false, true})
            for (UUID partner : new UUID[] {A, B}) {
                var hunt = new RaftHunt(new Random(51), 160, 60);
                var fight =
                        new Fight(
                                new Fight.Rules(0, 20, -1, .3, .01, 0, 2, 2, .2, 7200, 100),
                                2000,
                                100);
                fight.begin(0);
                fight.allReady();
                fight.tick(20, Fight.Inputs.IDLE);
                assertEquals(EncounterState.COUNTER, fight.state());
                hunt.begin(20);
                var seen = EnumSet.noneOf(Move.class);
                int hauls = 0;
                int doubleHits = 0;
                int last = 0;
                for (int now = 21; now < 7200; now++) {
                    fight.tick(now, Fight.Inputs.IDLE);
                    hunt.tick(now, fight.hpRatio(), slow);
                    if (hunt.step() == Step.WARN) seen.add(hunt.move());
                    if (hunt.step() == Step.SWIM && !hunt.ready()) {
                        assertEquals(Use.TAKEN, hunt.use(A, 0, now));
                        if (hunt.stage() == 2) {
                            assertEquals(Use.SET, hunt.use(A, 1, now));
                            assertEquals(Use.TAKEN, hunt.use(partner, 0, now));
                            assertEquals(Use.READY, hunt.use(partner, 2, now));
                        } else assertEquals(Use.READY, hunt.use(A, 1, now));
                    }
                    if (hunt.hitNow(now)
                            && hunt.step() == Step.ATTACK
                            && hunt.move() == Move.DOUBLE) doubleHits++;
                    var pos = hunt.target(now);
                    assertTrue(Math.hypot(pos.x(), pos.z()) < 16);
                    if (hunt.step() == Step.TRAPPED && hunt.left(now) == 12) {
                        int side = hunt.side() < 0 ? 1 : 2;
                        assertEquals(Use.HAUL, hunt.use(partner, side, now));
                        assertEquals(Use.WAIT, hunt.use(A, side, now));
                        fight.damage(286, new ArrayList<>());
                        hauls++;
                        if (fight.state() == EncounterState.FINAL_TUG) {
                            assertEquals(0.0, fight.hp());
                            hunt.net(now);
                            assertEquals(Use.FASTEN, hunt.use(A, 1, now + 10));
                            assertEquals(Use.WAIT, hunt.use(A, 1, now + 40));
                            assertEquals(Use.CLOSED, hunt.use(partner, 2, now + 120));
                            assertEquals(Step.CLOSING, hunt.step());
                            last = now + 202;
                            break;
                        }
                    }
                }
                assertEquals(7, hauls);
                assertEquals(EnumSet.allOf(Move.class), seen);
                assertEquals(2, doubleHits);
                assertTrue(last > 3600 && last < 6000, "ticks=" + last);
            }
    }

    @Test
    void warningsStayLockedAndMissedHaulsCanRetry() {
        RaftHunt h = new RaftHunt(new Random(1), 160, 60);
        h.begin(0);
        assertEquals(Use.NEED_BAIT, h.use(A, 1, 0));
        h.tick(80, 1, true);
        int side = h.side();
        assertEquals(70, h.left(80));
        assertEquals(Use.TAKEN, h.use(A, 0, 81));
        assertEquals(Use.READY, h.use(A, side < 0 ? 2 : 1, 91));
        assertEquals(side, h.side());
        boolean missed = false;
        for (int i = 92; i < 1800; i++) {
            h.tick(i, 1, true);
            if (h.step() == Step.TRAPPED) {
                if (missed) {
                    assertEquals(Use.HAUL, h.use(B, h.side() < 0 ? 1 : 2, i));
                    return;
                }
                assertEquals(-side, h.side());
                if (h.left(i) == 1) {
                    h.tick(i + 1, 1, true);
                    missed = true;
                    assertFalse(h.ready());
                    h.use(A, 0, i + 1);
                    h.use(A, 1, i + 1);
                }
            }
        }
        fail("No retry opportunity");
    }

    @Test
    void noBaitCannotAutoClear() {
        RaftHunt h = new RaftHunt(new Random(0), 160, 60);
        h.begin(0);
        for (int i = 0; i < 7200; i++) {
            h.tick(i, 1, false);
            assertFalse(h.step() == Step.TRAPPED || h.step() == Step.NET);
        }
    }
}
