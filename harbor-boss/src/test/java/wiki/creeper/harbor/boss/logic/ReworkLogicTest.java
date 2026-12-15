package wiki.creeper.harbor.boss.logic;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.EnumSet;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/** Boss rework pure logic: posture, tug-of-war, deck motion, clear rank, weekly affix. */
class ReworkLogicTest {

    @Test
    void postureFillsStaggersAndDrains() {
        Posture p = new Posture();
        Posture.Rules r = new Posture.Rules(0.01, 10, 0.8);
        assertFalse(p.add(0.5, 0));
        p.tick(5, r);
        assertEquals(0.5, p.value(), 1e-9);
        p.tick(10, r);
        assertEquals(0.49, p.value(), 1e-9);
        assertFalse(p.add(0.35, 11));
        assertTrue(p.crossedStagger(r));
        assertFalse(p.crossedStagger(r));
        assertTrue(p.staggering(r));
        assertTrue(p.add(0.2, 12));
        p.reset();
        assertEquals(0, p.value(), 1e-9);
        assertFalse(p.staggering(r));
    }

    @Test
    void tugIsWonByReelingOnRestsOnly() {
        TugOfWar.Rules r = TugOfWar.Rules.DEFAULT;
        TugOfWar tug = new TugOfWar(r, new SplittableRandom(7), 0);
        Set<TugOfWar.Event> seen = EnumSet.noneOf(TugOfWar.Event.class);
        long now = 0;
        // Good crew: reel only while the boss rests, stab whenever asked
        while (!tug.over() && now < 20 * 120) {
            now++;
            boolean rest = tug.mood() != TugOfWar.Mood.PULL;
            boolean stab = tug.thrashing() || tug.mood() == TugOfWar.Mood.LEAP;
            seen.addAll(
                    tug.tick(
                            now,
                            new TugOfWar.Inputs(
                                    rest ? 2 : 0,
                                    2,
                                    -tug.side(),
                                    true,
                                    stab,
                                    tug.fraying(),
                                    true,
                                    false)));
        }
        assertTrue(seen.contains(TugOfWar.Event.CAUGHT), seen::toString);
        assertFalse(seen.contains(TugOfWar.Event.SNAP));
    }

    @Test
    void tugIsLostByIdlingAndSnapsOnGreed() {
        TugOfWar idle = new TugOfWar(TugOfWar.Rules.DEFAULT, new SplittableRandom(3), 0);
        Set<TugOfWar.Event> seen = EnumSet.noneOf(TugOfWar.Event.class);
        for (long now = 1; now < 20 * 400 && !idle.over(); now++) {
            seen.addAll(idle.tick(now, TugOfWar.Inputs.IDLE));
        }
        assertTrue(seen.contains(TugOfWar.Event.ESCAPED), seen::toString);

        TugOfWar greedy = new TugOfWar(TugOfWar.Rules.DEFAULT, new SplittableRandom(3), 0);
        Set<TugOfWar.Event> g = EnumSet.noneOf(TugOfWar.Event.class);
        for (long now = 1; now < 20 * 60 && !greedy.over(); now++) {
            g.addAll(
                    greedy.tick(
                            now, new TugOfWar.Inputs(2, 2, 0, false, false, false, false, false)));
        }
        assertTrue(g.contains(TugOfWar.Event.SNAP), g::toString);
    }

    @Test
    void deckPoseRoundTripsAndTiltLowersTheSide() {
        DeckMotion.Pose pose = new DeckMotion.Pose(0.3, 8, 3, 25);
        double[] w = pose.toWorld(2, 1, -4);
        double[] back = pose.toLocal(w[0], w[1], w[2]);
        assertEquals(2, back[0], 1e-9);
        assertEquals(1, back[1], 1e-9);
        assertEquals(-4, back[2], 1e-9);
        double[] right = new DeckMotion.Pose(0, 10, 0, 0).toWorld(3, 0, 0);
        assertTrue(right[1] < 0, "roll+ lowers +x");
        // Quaternion matches toWorld
        float[] q = pose.quaternion();
        org.joml.Vector3f v =
                new org.joml.Quaternionf(q[0], q[1], q[2], q[3])
                        .transform(new org.joml.Vector3f(2, 1, -4));
        assertEquals(w[0], v.x, 1e-4);
        assertEquals(w[1] - 0.3, v.y, 1e-4);
        assertEquals(w[2], v.z, 1e-4);
    }

    @Test
    void deckTiltEasesAndTheCaptainTakesSomeOut() {
        DeckMotion m = new DeckMotion(new DeckMotion.Rules(0, 0, 120, 1.0));
        m.tilt(10, 40, 0);
        for (long t = 1; t <= 20; t++) {
            m.tick(t);
        }
        assertEquals(10, m.tiltRoll(), 1e-9);
        assertTrue(m.tilting());
        m.counterTilt(0.6);
        for (long t = 21; t <= 30; t++) {
            m.tick(t);
        }
        assertEquals(4, m.tiltRoll(), 1e-9);
        for (long t = 31; t <= 60; t++) {
            m.tick(t);
        }
        assertEquals(0, m.tiltRoll(), 1e-9);
        m.spin(90, 10, 60);
        for (long t = 61; t <= 80; t++) {
            m.tick(t);
        }
        assertEquals(90, m.yaw(), 1e-9);
    }

    @Test
    void clearRankRewardsCleanFastFights() {
        int best = ClearRank.score(new ClearRank.Input(1.0, 5, 0, 0.2, 4));
        assertEquals(ClearRank.Rank.S, ClearRank.rank(best));
        int messy = ClearRank.score(new ClearRank.Input(0.2, 0, 12, 0.95, 3));
        assertEquals(ClearRank.Rank.D, ClearRank.rank(messy));
        assertTrue(best <= 100 && messy >= 0);
    }

    @Test
    void weeklyAffixIsStableWithinAWeek() {
        LocalDate mon = LocalDate.of(2026, 12, 14);
        WeeklyAffix a = WeeklyAffix.of(mon);
        assertEquals(a, WeeklyAffix.of(mon.plusDays(6)));
        assertEquals("rough_seas", WeeklyAffix.ROUGH_SEAS.key());
        assertEquals(1.5, WeeklyAffix.ROUGH_SEAS.knockbackMult(), 1e-9);
    }
}
