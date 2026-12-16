package wiki.creeper.harbor.fishing.rpg;

import wiki.creeper.harbor.common.content.type.Balance;

/** One attacker's history. Repeated swings never restart the blocked timer. */
final class CrabGuard {
    enum State {
        NORMAL,
        GUARDED,
        RETURNING
    }

    record Rules(int protect, int reset, int pressure, double burst) {
        static Rules read(Balance b) {
            int protect = Math.clamp(b.integer("rpg.crab_protect_ticks", 60), 2, 600);
            return new Rules(
                    protect,
                    Math.clamp(b.integer("rpg.crab_reset_ticks", 100), protect + 2, 1200),
                    Math.clamp(b.integer("rpg.crab_pressure_hits", 3), 2, 20),
                    Math.clamp(b.number("rpg.crab_burst_speed", 5.8), 1, 7));
        }
    }

    private int blocked;
    private int hits;
    private int misses;
    private int sinceHit;
    private boolean unreachable;

    boolean pressure(Rules rules) {
        return hits >= rules.pressure() || (hits >= 2 && misses >= 2);
    }

    boolean boost(Rules rules) {
        return !unreachable && hits >= 2 && sinceHit < rules.protect();
    }

    boolean guarded(Rules rules) {
        return blocked >= rules.protect();
    }

    boolean expired(Rules rules) {
        return blocked >= rules.reset();
    }

    boolean blocked() {
        return blocked > 0;
    }

    int age() {
        return sinceHit;
    }

    void advance(boolean route, boolean melee, Rules rules) {
        sinceHit += CrabMotion.PERIOD;
        unreachable = !route;
        if (unreachable || (pressure(rules) && (!melee || misses >= 2 || blocked > 0))) {
            blocked += CrabMotion.PERIOD;
        } else {
            blocked = 0;
        }
    }

    int damage(int hp, int requested, boolean route, boolean melee, Rules rules) {
        if (guarded(rules)) return 0;
        hits++;
        sinceHit = 0;
        // A fully upgraded rod can kill before the grace period would have elapsed.
        boolean preventKill =
                !route
                        || (hits >= 2 && !melee && (misses == 0 || pressure(rules)))
                        || ((misses >= 2 || blocked > 0) && pressure(rules));
        return preventKill ? Math.min(requested, hp - 1) : requested;
    }

    void strike(boolean connected) {
        if (connected) {
            hits = 0;
            misses = 0;
            blocked = 0;
        } else misses++;
    }
}
