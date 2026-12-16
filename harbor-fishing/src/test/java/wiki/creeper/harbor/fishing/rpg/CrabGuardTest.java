package wiki.creeper.harbor.fishing.rpg;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CrabGuardTest {
    private final CrabGuard guard = new CrabGuard();
    private final CrabGuard.Rules rules = new CrabGuard.Rules(60, 100, 3, 5.8);

    private void ticks(int ticks, boolean route, boolean melee) {
        for (int i = 0; i < ticks; i += CrabMotion.PERIOD) guard.advance(route, melee, rules);
    }

    @Test
    void inaccessibleHitsNeverKillOrDelayReturn() {
        assertEquals(9, guard.damage(10, 20, false, false, rules));
        for (int i = 0; i < 5; i++) {
            ticks(10, false, false);
            assertEquals(0, guard.damage(1, 2, false, false, rules));
        }
        ticks(8, false, false);
        assertFalse(guard.guarded(rules));
        ticks(2, false, false);
        assertTrue(guard.guarded(rules));
        assertEquals(0, guard.damage(10, 2, false, false, rules));
        ticks(38, false, false);
        assertFalse(guard.expired(rules));
        ticks(2, false, false);
        assertTrue(guard.expired(rules));
    }

    @Test
    void openingAPathEndsTerrainProtection() {
        guard.damage(10, 2, false, false, rules);
        ticks(60, false, false);
        ticks(2, true, false);
        assertFalse(guard.blocked());
    }

    @Test
    void runningOnOpenGroundAndDippingIntoRangeCannotResetPressure() {
        guard.damage(10, 2, true, false, rules);
        assertFalse(guard.boost(rules));
        assertEquals(1, guard.damage(2, 2, true, false, rules));
        assertTrue(guard.boost(rules));
        guard.damage(1, 2, true, false, rules);
        ticks(40, true, false);
        ticks(2, true, true);
        assertEquals(0, guard.damage(1, 2, true, true, rules));
        ticks(18, true, false);
        assertTrue(guard.guarded(rules));
        ticks(40, true, false);
        assertTrue(guard.expired(rules));
    }

    @Test
    void aSingleDodgeAllowsCombatButRepeatedMissesTriggerProtection() {
        guard.damage(10, 2, true, true, rules);
        guard.strike(false);
        assertEquals(2, guard.damage(2, 2, true, true, rules));
        ticks(20, true, false);
        assertFalse(guard.blocked());
        guard.strike(false);
        assertEquals(1, guard.damage(2, 2, true, true, rules));
        ticks(60, true, true);
        assertTrue(guard.guarded(rules));
        guard.strike(true);
        assertFalse(guard.blocked());
        assertFalse(guard.boost(rules));
        assertEquals(2, guard.damage(2, 2, true, true, rules));
    }
}
