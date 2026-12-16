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
    void crewCanFinishWithDelayedInput() {
        for (int crew : new int[] {1, 2})
            for (boolean slow : new boolean[] {false, true})
                for (boolean hard : new boolean[] {false, true}) {
                    var h = new RaftHunt(new Random(39), hard);
                    var f =
                            new Fight(
                                    new Fight.Rules(0, 20, -1, .3, .01, .2, 2, 2, .2, 7200, 100),
                                    2000,
                                    100);
                    f.begin(0);
                    f.allReady();
                    f.tick(20, Fight.Inputs.IDLE);
                    h.begin(20);
                    var moves = EnumSet.noneOf(Move.class);
                    int strikes = 0;
                    int reels = 0;
                    for (int t = 21; t < 7200; t++) {
                        f.tick(t, Fight.Inputs.IDLE);
                        boolean change = h.tick(t, f.hpRatio(), slow, crew);
                        if (h.step() == Step.WARN) {
                            moves.add(h.move());
                            assertFalse(h.unsafe(h.ringX(), h.ringZ()));
                            if (h.left(t) < 45 && t % 2 == 0) h.hold(A, h.ringX(), h.ringZ());
                        }
                        if (change && h.step() == Step.OPEN) {
                            assertTrue(h.braced());
                            f.damage(60, new ArrayList<>());
                        }
                        if (h.step() == Step.OPEN && h.left(t) == 3) {
                            int score = h.strike(A, t);
                            assertEquals(0, h.strike(A, t));
                            if (crew == 2) score += h.strike(B, t);
                            assertEquals(7, score);
                            f.damage(score * 20, new ArrayList<>());
                            strikes++;
                            if (f.state() == EncounterState.FINAL_TUG) h.tug(t);
                        }
                        if (h.step() == Step.REEL && h.left(t) == 5) {
                            assertTrue(h.reel(t));
                            reels++;
                            assertFalse(h.reel(t));
                        }
                        if (h.closing() && h.left(t) == 0) break;
                    }
                    assertEquals(8, strikes);
                    assertEquals(3, reels);
                    assertEquals(EnumSet.allOf(Move.class), moves);
                    assertTrue(h.closing());
                    assertEquals(0, h.metres());
                }
    }

    @Test
    void missingRingOrWinchDoesNotResetTheLine() {
        var h = new RaftHunt(new Random(3), false);
        h.tug(0);
        h.tick(60, .2, false, 1);
        h.tick(140, .2, false, 1);
        h.tick(176, .2, false, 1);
        assertEquals(18, h.metres());
        assertEquals(Step.SWIM, h.step());
        h.tick(224, .2, false, 1);
        for (int i = 0; i < 16; i++) h.hold(A, h.ringX(), h.ringZ());
        h.tick(304, .2, false, 1);
        h.tick(340, .2, false, 1);
        assertFalse(h.reel(460));
        h.tick(460, .2, false, 1);
        assertTrue(h.radius() > 1.8);
        assertEquals(18, h.metres());
    }

    @Test
    void lureDoesNotChangePublishedSideOrPermitDuplicateStrikes() {
        var h = new RaftHunt(new Random(3), false);
        h.begin(0);
        assertFalse(h.lure(1));
        h.tick(110, .7, false, 2);
        assertTrue(h.lure(1));
        assertFalse(h.lure(-1));
        assertEquals(-1, h.side());
        h.tick(190, .7, false, 2);
        h.tick(226, .7, false, 2);
        assertEquals(3, h.strike(A, 230));
        assertEquals(0, h.strike(B, 231));
        h.tick(292, .7, false, 2);
        h.tick(402, .7, false, 2);
        h.tick(482, .7, false, 2);
        h.tick(506, .7, false, 2);
        assertEquals(1, h.side());
        assertEquals(1, h.lures());
    }

    @Test
    void finalMissCanSinkTheBoatOnlyDuringTheTug() {
        var f = new Fight(new Fight.Rules(0, 20, -1, .3, .01, .2, 2, 2, .2, 7200, 100), 2000, 5);
        f.begin(0);
        f.allReady();
        f.tick(20, Fight.Inputs.IDLE);
        assertEquals(0, f.tugHullDamage(5, new ArrayList<>()));
        f.damage(1600, new ArrayList<>());
        assertEquals(5, f.tugHullDamage(5, new ArrayList<>()));
        assertEquals(EncounterState.FAILED, f.state());
    }

    @Test
    void stanceAccumulatesThroughExitsAndIsLockedUntilImpact() {
        var h = new RaftHunt(new Random(1), false);
        h.begin(10000);
        assertEquals(3, h.target(10000).x(), .1);
        h.tick(10110, 1, true, 1);
        assertEquals(90, h.left(10110));
        assertEquals(-1, h.side());
        for (int i = 0; i < 15; i++) {
            assertFalse(h.hold(A, h.ringX(), 0));
            assertFalse(h.hold(A, -4, 0));
        }
        assertFalse(h.braced());
        assertTrue(h.hold(A, h.ringX(), 0));
        assertFalse(h.hold(A, -4, 0));
        assertTrue(h.braced());
        h.tick(10200, 1, false, 1);
        assertTrue(h.braced());
        assertEquals(Step.IMPACT, h.step());
        assertFalse(h.hold(B, h.ringX(), 0));
    }

    @Test
    void aMissAfterOneHaulKeepsTheShorterLine() {
        var h = new RaftHunt(new Random(1), false);
        h.tug(0);
        h.tick(60, .2, false, 1);
        for (int i = 0; i < 16; i++) h.hold(A, h.ringX(), h.ringZ());
        h.tick(140, .2, false, 1);
        h.tick(176, .2, false, 1);
        assertTrue(h.reel(180));
        h.tick(230, .2, false, 1);
        h.tick(310, .2, false, 1);
        h.tick(346, .2, false, 1);
        assertEquals(12, h.metres());
        assertEquals(Step.SWIM, h.step());
    }
}
