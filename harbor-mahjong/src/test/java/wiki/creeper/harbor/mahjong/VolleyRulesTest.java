package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.mahjong.VolleyRules.*;

import org.junit.jupiter.api.Test;

class VolleyRulesTest {
    @Test
    void seats() {
        var s = perimeter();
        assertEquals(98, s.size());
        assertEquals(98, s.stream().distinct().count());
        assertEquals(new Place(-59, -23), s.getFirst());
        assertEquals(new Place(-38, -23), s.get(1));
        for (var p : s) assertFalse(inside(p.x() + .5, p.z() + .5));
    }

    @Test
    void solo() {
        var r = new VolleyRules(1, 0);
        for (int i = 0; i < 3; i++) assertEquals(Fault.NONE, r.touch(0, Stroke.PASS, 102));
        assertEquals(Fault.FOUR, r.touch(0, Stroke.SMASH, 103));
    }

    @Test
    void pairs() {
        var r = new VolleyRules(2, 1);
        r.touch(1, Stroke.SERVE, 102);
        assertEquals(Fault.SERVICE_BLOCK, r.touch(0, Stroke.BLOCK, 104));
        r.touch(0, Stroke.PASS, 102);
        assertEquals(Fault.DOUBLE, r.touch(0, Stroke.SHOT, 102));
        r.touch(2, Stroke.SHOT, 103);
        assertEquals(Fault.NONE, r.touch(1, Stroke.BLOCK, 104));
        assertEquals(Fault.NONE, r.touch(1, Stroke.PASS, 102));
        assertEquals(Fault.NONE, r.touch(3, Stroke.PASS, 102));
        assertEquals(Fault.FOUR, r.touch(1, Stroke.SHOT, 102));
    }

    @Test
    void serviceAndRotation() {
        var r = new VolleyRules(2, 0);
        assertEquals(0, r.server());
        r.score(1, 0);
        assertEquals(3, r.server());
        r.score(1, 0);
        assertEquals(3, r.server());
        r.score(0, 0);
        assertEquals(2, r.server());
        for (int i = 0; i < 3; i++) r.score(0, 0);
        assertTrue(r.score(0, 0).swapped());
        assertEquals(-1, r.side(0));
        assertTrue(serveZone(-48, -36.5, r.side(0)));
        assertTrue(serveZone(-48, -8.5, r.side(1)));
        assertFalse(serveZone(-48, -35.5, r.side(0)));
    }

    @Test
    void deuceAndDecider() {
        var r = new VolleyRules(1, 0);
        for (int i = 0; i < 20; i++) {
            assertEquals(i == 10, r.score(0, 1).technical());
            r.score(1, 1);
        }
        assertFalse(r.score(0, 1).setDone());
        assertTrue(r.score(0, 1).setDone());
        assertEquals(1, r.server());
        assertEquals(2, r.set());
        for (int i = 0; i < 21; i++) r.score(1, 1);
        assertEquals(3, r.set());
        assertEquals(15, r.goal());
        for (int i = 1; i <= 14; i++) assertEquals(i % 5 == 0, r.score(1, 0).swapped());
        assertTrue(r.score(1, 0).finished());
    }

    @Test
    void clearance() {
        for (double h : new double[] {103, 103.001}) {
            var r = new VolleyRules(1, 0);
            r.touch(0, Stroke.SERVE, 102);
            Ball b = new Ball(-48, h, NET + .2);
            b.vz = -.4;
            b.vy = GRAVITY / 2;
            assertEquals(h > 103 ? Fault.NONE : Fault.NET, b.step(r));
        }
    }

    @Test
    void playableServe() {
        var r = new VolleyRules(1, 0);
        for (int sign : new int[] {1, -1}) {
            Ball b = new Ball(-48, 101.97, NET + sign * 13.25);
            b.hit(Stroke.SERVE, sign > 0 ? 180 : 0, 0);
            Fault f = Fault.NONE;
            for (int i = 0; i < 100 && f == Fault.NONE; i++) f = b.step(r);
            assertEquals(Fault.GROUND, f);
            assertTrue((b.z - NET) * sign < 0);
        }
    }

    @Test
    void strokes() {
        assertEquals(Stroke.PASS, stroke(true, true, .2));
        assertEquals(Stroke.BLOCK, stroke(false, true, .2));
        assertEquals(Stroke.SMASH, stroke(false, false, .2));
        assertEquals(Stroke.SHOT, stroke(false, false, -.2));
        Ball b = new Ball(-48, 102, -15);
        b.hit(Stroke.SMASH, 35, -30);
        assertEquals(SPEED * 1.5, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz), 1e-8);
    }

    @Test
    void cannotAttackHighServeDirectly() {
        var r = new VolleyRules(2, 0);
        r.touch(0, Stroke.SERVE, 102);
        r.touch(1, Stroke.SHOT, 104);
        Ball b = new Ball(-48, 104, NET - .25);
        b.vz = .5;
        assertEquals(Fault.SERVICE_ATTACK, b.step(r));
        r.touch(3, Stroke.SHOT, 104);
        assertFalse(r.attackOnServe);
    }

    @Test
    void netCanBeRecoveredBeforeThirdContact() {
        var r = new VolleyRules(1, 0);
        r.touch(0, Stroke.PASS, 102);
        Ball b = new Ball(-48, 102.8, NET + .1);
        b.vz = -.4;
        assertEquals(Fault.NONE, b.step(r));
        assertTrue(b.vz > 0 && b.z > NET);
        r.touch(0, Stroke.PASS, 102);
        r.touch(0, Stroke.SHOT, 102);
        b.vz = -.4;
        assertEquals(Fault.NET, b.step(r));
    }

    @Test
    void serveLinesAndOut() {
        assertTrue(inside(-57.99, -35.99));
        assertFalse(inside(-38, -23));
        assertFalse(inside(-48, -9));
        assertTrue(inside(-48, -9.01));
        var r = new VolleyRules(1, 0);
        Ball b = new Ball(-58.2, 105, NET - .2);
        b.vz = .4;
        assertEquals(Fault.OUT, b.step(r));
    }
}
