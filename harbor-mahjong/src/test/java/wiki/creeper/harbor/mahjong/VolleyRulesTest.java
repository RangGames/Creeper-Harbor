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
        var r = new VolleyRules(1, 0, 3, 21);
        for (int i = 0; i < 3; i++) assertEquals(Fault.NONE, r.touch(0, Stroke.PASS, 102));
        assertEquals(Fault.FOUR, r.touch(0, Stroke.SMASH, 103));
    }

    @Test
    void pairs() {
        var r = new VolleyRules(2, 1, 3, 21);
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
        var r = new VolleyRules(2, 0, 3, 21);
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
        var r = new VolleyRules(1, 0, 3, 21);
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
        assertEquals(21, r.goal());
        for (int i = 1; i <= 20; i++) assertEquals(i % 5 == 0, r.score(1, 0).swapped());
        assertTrue(r.score(1, 0).finished());
    }

    @Test
    void clearance() {
        for (double h : new double[] {103.001, 104, 104.28125, 104.28126}) {
            var r = new VolleyRules(1, 0, 3, 21);
            r.touch(0, Stroke.SERVE, 102);
            Ball b = new Ball(-48, h, NET + .2);
            b.vz = -.4;
            b.vy = GRAVITY / 2;
            assertEquals(h > 104.28125 ? Fault.NONE : Fault.NET, b.step(r));
        }
    }

    @Test
    void playableServe() {
        var r = new VolleyRules(1, 0, 3, 21);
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
        for (boolean atNet : new boolean[] {false, true}) {
            assertEquals(Stroke.SMASH, stroke(true, false, atNet));
            assertEquals(Stroke.SHOT, stroke(false, false, atNet));
            assertEquals(Stroke.PASS, stroke(false, true, atNet));
        }
        assertEquals(Stroke.BLOCK, stroke(true, true, true));
        assertEquals(Stroke.PASS, stroke(true, true, false));
        Ball b = new Ball(-48, 102, -15);
        b.hit(Stroke.SMASH, 35, -30);
        assertEquals(SPEED * .75, b.vy, 1e-8);
        assertEquals(35, Math.toDegrees(Math.atan2(-b.vx, b.vz)), 1e-8);
        assertEquals(SPEED * 1.5, Math.sqrt(b.vx * b.vx + b.vy * b.vy + b.vz * b.vz), 1e-8);
    }

    @Test
    void cannotAttackHighServeDirectly() {
        var r = new VolleyRules(2, 0, 3, 21);
        r.touch(0, Stroke.SERVE, 102);
        r.touch(1, Stroke.SHOT, 105);
        Ball b = new Ball(-48, 105, NET - .25);
        b.vz = .5;
        assertEquals(Fault.SERVICE_ATTACK, b.step(r));
        r.touch(3, Stroke.SHOT, 104);
        assertFalse(r.attackOnServe);
    }

    @Test
    void netCanBeRecoveredBeforeThirdContact() {
        var r = new VolleyRules(1, 0, 3, 21);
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
        var r = new VolleyRules(1, 0, 3, 21);
        Ball b = new Ball(-58.2, 105, NET - .2);
        b.vz = .4;
        assertEquals(Fault.OUT, b.step(r));
    }

    @Test
    void everyRoundIsPlayedEvenAfterTwoWins() {
        for (int rounds = 1; rounds <= 3; rounds++)
            for (int target : new int[] {11, 21}) {
                var r = new VolleyRules(2, 0, rounds, target);
                for (int i = 1; i <= rounds; i++) {
                    assertEquals(i, r.set());
                    assertEquals(target, r.goal());
                    int winner = i == 3 ? 1 : 0;
                    for (int j = 1; j < target; j++) assertFalse(r.score(winner, 0).setDone());
                    Point point = r.score(winner, 0);
                    assertTrue(point.setDone());
                    assertEquals(i == rounds, point.finished());
                }
                assertEquals(0, r.matchWinner());
            }
    }

    @Test
    void twoRoundsMayDrawAfterDeuce() {
        var r = new VolleyRules(1, 0, 2, 11);
        for (int i = 0; i < 11; i++) r.score(1, 0);
        for (int i = 0; i < 10; i++) {
            r.score(0, 0);
            r.score(1, 0);
        }
        assertFalse(r.score(0, 0).finished());
        assertTrue(r.score(0, 0).finished());
        assertEquals(-1, r.matchWinner());
    }

    @Test
    void higherArcsStayPlayable() {
        var r = new VolleyRules(1, 0, 1, 11);
        for (var stroke : new Stroke[] {Stroke.SHOT, Stroke.SERVE, Stroke.PASS}) {
            Ball b = new Ball(-48, 102, -15);
            b.hit(stroke, 180, 0);
            double peak = b.y;
            for (int i = 0; i < 60; i++) {
                if (b.step(r) != Fault.NONE) break;
                peak = Math.max(peak, b.y);
            }
            assertTrue(peak > 106.7);
        }
    }

    @Test
    void fastSmashCannotTunnelThroughNetInEitherDirection() {
        for (int sign : new int[] {-1, 1}) {
            var r = new VolleyRules(1, 0, 1, 11);
            r.touch(r.team(NET + sign), Stroke.SMASH, 103.8);
            Ball b = new Ball(-48, 103.8, NET + sign * .5);
            b.vz = -sign * 1.07;
            assertEquals(Fault.NONE, b.step(r));
            assertTrue((b.z - NET) * sign > RADIUS);
            assertTrue(b.vz * sign > 0);
        }
    }

    @Test
    void frontAndBackCornersMustBothClearMesh() {
        for (int sign : new int[] {-1, 1}) {
            var r = new VolleyRules(1, 0, 1, 11);
            r.touch(0, Stroke.SERVE, 102);
            Ball b = new Ball(-48, 104.32 - sign * .2, NET + .5);
            b.vz = -1;
            b.vy = sign * .4 + GRAVITY / 2;
            assertEquals(Fault.NET, b.step(r));
        }
    }

    @Test
    void smashStaysFlatAndCanBeAimedDown() {
        var r = new VolleyRules(1, 0, 1, 11);
        Ball b = new Ball(-48, 105, NET + 3);
        b.hit(Stroke.SMASH, 180, 0);
        assertEquals(0, b.vy, 1e-8);
        for (int i = 0; i < 12; i++) {
            assertEquals(Fault.NONE, b.step(r));
        }
        assertEquals(105 - .288, b.y, 1e-8);
        assertTrue(b.z < NET);
        b.hit(Stroke.SMASH, 0, 60);
        assertEquals(-1.5 * SPEED * Math.sin(Math.toRadians(60)), b.vy, 1e-8);
        assertEquals(1.5 * SPEED, Math.hypot(b.vy, b.vz), 1e-8);
    }

    @Test
    void predictionFollowsRealFlightWithoutMovingTheBall() {
        for (int sign : new int[] {-1, 1})
            for (Stroke stroke : Stroke.values()) {
                var r = new VolleyRules(1, 0, 1, 11);
                r.touch(r.team(NET + sign), stroke, 105);
                Ball b = new Ball(-48, 105, NET + sign * 6);
                b.hit(stroke, sign > 0 ? 180 : 0, 0);
                var mark = b.predict(r).orElseThrow();
                assertEquals(105, b.y);
                assertEquals(NET + sign * 6, b.z);
                for (int i = 1; i < mark.ticks(); i++) assertEquals(Fault.NONE, b.step(r));
                assertEquals(mark.inBounds() ? Fault.GROUND : Fault.OUT, b.step(r));
                assertEquals(mark.x(), b.x);
                assertEquals(mark.z(), b.z);
            }
    }

    @Test
    void predictionChangesWithNextHitAndDistinguishesNetFaults() {
        var r = new VolleyRules(1, 0, 1, 11);
        Ball b = new Ball(-48, 103, NET + 1);
        r.touch(0, Stroke.SERVE, 103);
        b.vz = -.9;
        assertTrue(b.predict(r).isEmpty());
        r.resetRally();
        r.touch(0, Stroke.PASS, 103);
        var rebound = b.predict(r).orElseThrow();
        assertTrue(rebound.z() > NET);
        b.hit(Stroke.SHOT, 90, 0);
        var wide = b.predict(r).orElseThrow();
        assertFalse(wide.inBounds());
        assertTrue(wide.x() < -58);
    }

    @Test
    void swappedCourtRejectsOldSideWithoutAwardingAnotherPoint() {
        for (int size : new int[] {1, 2}) {
            var r = new VolleyRules(size, 0, 1, 11);
            for (int i = 0; i < 8; i++) r.score(0, 1);
            for (int i = 0; i < 5; i++) r.score(1, 1);
            int previous = r.side(0);
            assertTrue(r.score(0, 1).swapped());
            assertEquals(-previous, r.side(0));
            for (int i = 0; i < size * 2; i++) {
                assertTrue(r.positioned(i, -48, r.startZ(i)));
                assertFalse(r.positioned(i, -48, 2 * NET - r.startZ(i)));
            }
            assertFalse(r.positioned(r.server(), -48, NET + 7 * r.side(0)));
            assertArrayEquals(new int[] {9, 5}, r.points);
        }
    }
}
