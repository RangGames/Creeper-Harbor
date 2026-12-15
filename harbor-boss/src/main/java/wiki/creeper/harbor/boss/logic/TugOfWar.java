package wiki.creeper.harbor.boss.logic;

import java.util.EnumSet;
import java.util.Set;
import java.util.SplittableRandom;

/**
 * The final tug-of-war (proposed, replaces the key sequence QTE). A rope marker runs from the boss
 * (−1) to the boat (+1). The boss alternates between pulling and resting, with a short tell before
 * each switch, and every role has a duty:
 *
 * <ul>
 *   <li>anchors reel (Shift) while it rests; reeling while it pulls strains the line until it snaps
 *   <li>the captain steers against the side it pulls to (A/D) to cut the drift
 *   <li>harpooners jump (stab) when it thrashes, and land the final blow when it leaps
 *   <li>the mechanic ties a fraying line (Shift) before it gives
 *   <li>the quartermaster cheers (jump) to boost everyone for a while
 * </ul>
 *
 * Reaching the boat makes the boss leap out of the water: a stab in that window catches it, a miss
 * drops the marker back. Reaching the boss end lets it escape. Pure logic with a seeded random, so
 * tests drive it tick by tick.
 */
public final class TugOfWar {

    public enum Mood {
        PULL,
        REST,
        LEAP
    }

    /** What happened on a tick (the runtime turns these into prompts, sounds and camera cuts). */
    public enum Event {
        /** The boss is about to switch mood (the next one is {@link #nextMood()}). */
        TELL,
        MOOD,
        SNAP,
        FRAY,
        FRAY_FIXED,
        FRAY_MISSED,
        THRASH,
        THRASH_HIT,
        CHEER,
        LEAP,
        LEAP_MISSED,
        CAUGHT,
        ESCAPED
    }

    /**
     * @param reelPerTick marker gain per tick with every anchor reeling during a rest
     * @param driftPerTick marker loss per tick while the boss pulls
     * @param strainPerTick line strain per tick with every anchor reeling during a pull
     * @param strainRelief strain shed per tick otherwise
     * @param snapLoss marker loss when the line snaps
     * @param captainCut drift cut when the captain steers against the pull
     * @param captainWrong extra drift when the captain steers with the pull
     * @param thrashChance chance per rest tick that the boss thrashes
     * @param thrashWindow ticks a thrash can be stabbed
     * @param thrashGain marker gain per stabbed thrash
     * @param frayChance chance per pull tick that the line frays
     * @param frayWindow ticks to tie a fraying line
     * @param frayLoss marker loss when a fray is missed
     * @param cheerCooldown ticks between cheers
     * @param cheerTicks how long a cheer lasts
     * @param cheerMult gain multiplier during a cheer
     * @param leapWindow ticks to stab the leaping boss
     * @param leapFallback marker position after a missed leap
     */
    public record Rules(
            int pullMin,
            int pullMax,
            int restMin,
            int restMax,
            int tellTicks,
            double reelPerTick,
            double driftPerTick,
            double strainPerTick,
            double strainRelief,
            double snapLoss,
            double captainCut,
            double captainWrong,
            double thrashChance,
            int thrashWindow,
            double thrashGain,
            double frayChance,
            int frayWindow,
            double frayLoss,
            int cheerCooldown,
            int cheerTicks,
            double cheerMult,
            int leapWindow,
            double leapFallback) {

        /** Proposed values: one tug lasts roughly 25–40 seconds. */
        public static final Rules DEFAULT =
                new Rules(
                        40, 60, 35, 55, 12, 0.012, 0.007, 0.03, 0.03, 0.25, 0.5, 0.3, 0.02, 14,
                        0.06, 0.012, 30, 0.15, 160, 80, 1.25, 16, 0.6);
    }

    /**
     * Inputs of one tick, gathered by the runtime from the roles.
     *
     * @param reeling anchors holding Shift
     * @param anchors anchors taking part (0: the tug still works, reeling counts from anyone)
     * @param steer captain's held side: −1 left, +1 right, 0 none
     * @param captain whether a captain takes part (no drift cut or penalty without one)
     * @param stab a harpooner (or anyone, without harpooners) pressed jump this tick
     * @param tie the mechanic (or anyone, without a mechanic) pressed Shift this tick
     * @param mechanic whether a mechanic takes part (no frays without one)
     * @param cheer the quartermaster pressed jump this tick
     */
    public record Inputs(
            int reeling,
            int anchors,
            int steer,
            boolean captain,
            boolean stab,
            boolean tie,
            boolean mechanic,
            boolean cheer) {
        public static final Inputs IDLE = new Inputs(0, 0, 0, false, false, false, false, false);
    }

    private final Rules r;
    private final SplittableRandom random;
    private double marker;
    private double strain;
    private Mood mood = Mood.REST;
    private Mood next = Mood.PULL;
    private long moodUntil;
    private boolean told;
    private int side;
    private int nextSide;
    private long thrashUntil = -1;
    private long frayUntil = -1;
    private long cheerUntil = -1;
    private long cheerReady;
    private long leapUntil = -1;
    private boolean over;

    public TugOfWar(Rules r, SplittableRandom random, long now) {
        this.r = r;
        this.random = random;
        this.moodUntil = now + span(Mood.REST);
        this.nextSide = random.nextBoolean() ? 1 : -1;
    }

    public Set<Event> tick(long now, Inputs in) {
        Set<Event> out = EnumSet.noneOf(Event.class);
        if (over) {
            return out;
        }
        if (mood == Mood.LEAP) {
            if (in.stab()) {
                over = true;
                out.add(Event.CAUGHT);
            } else if (now >= leapUntil) {
                marker = r.leapFallback();
                switchTo(Mood.REST, now);
                out.add(Event.LEAP_MISSED);
            }
            return out;
        }
        double mult = now < cheerUntil ? r.cheerMult() : 1.0;
        if (in.cheer() && now >= cheerReady) {
            cheerUntil = now + r.cheerTicks();
            cheerReady = now + r.cheerCooldown();
            out.add(Event.CHEER);
        }
        double share = in.anchors() > 0 ? Math.min(1.0, (double) in.reeling() / in.anchors()) : 0;
        if (in.anchors() == 0 && in.reeling() > 0) {
            share = 1.0;
        }
        if (mood == Mood.PULL) {
            double drift = r.driftPerTick();
            if (in.captain() && in.steer() != 0) {
                drift *= in.steer() == -side ? 1 - r.captainCut() : 1 + r.captainWrong();
            }
            marker -= drift;
            if (share > 0) {
                strain += r.strainPerTick() * share;
            } else {
                strain = Math.max(0, strain - r.strainRelief());
            }
            if (strain >= 1.0) {
                strain = 0;
                marker -= r.snapLoss();
                out.add(Event.SNAP);
            }
            if (frayUntil < 0 && in.mechanic() && random.nextDouble() < r.frayChance()) {
                frayUntil = now + r.frayWindow();
                out.add(Event.FRAY);
            }
        } else {
            marker += r.reelPerTick() * share * mult;
            strain = Math.max(0, strain - r.strainRelief());
            if (thrashUntil < 0 && random.nextDouble() < r.thrashChance()) {
                thrashUntil = now + r.thrashWindow();
                out.add(Event.THRASH);
            }
        }
        if (frayUntil >= 0) {
            if (in.tie()) {
                frayUntil = -1;
                out.add(Event.FRAY_FIXED);
            } else if (now >= frayUntil) {
                frayUntil = -1;
                marker -= r.frayLoss();
                out.add(Event.FRAY_MISSED);
            }
        }
        if (thrashUntil >= 0) {
            if (in.stab()) {
                thrashUntil = -1;
                marker += r.thrashGain() * mult;
                out.add(Event.THRASH_HIT);
            } else if (now >= thrashUntil) {
                thrashUntil = -1;
            }
        }
        if (marker >= 1.0) {
            marker = 1.0;
            mood = Mood.LEAP;
            leapUntil = now + r.leapWindow();
            thrashUntil = -1;
            frayUntil = -1;
            out.add(Event.LEAP);
            return out;
        }
        if (marker <= -1.0) {
            marker = -1.0;
            over = true;
            out.add(Event.ESCAPED);
            return out;
        }
        if (!told && now >= moodUntil - r.tellTicks()) {
            told = true;
            out.add(Event.TELL);
        }
        if (now >= moodUntil) {
            switchTo(next, now);
            out.add(Event.MOOD);
        }
        return out;
    }

    private void switchTo(Mood m, long now) {
        mood = m;
        if (m == Mood.PULL) {
            side = nextSide;
            nextSide = random.nextBoolean() ? 1 : -1;
        }
        next = m == Mood.PULL ? Mood.REST : Mood.PULL;
        moodUntil = now + span(m == Mood.LEAP ? Mood.REST : m);
        told = false;
        thrashUntil = -1;
    }

    private int span(Mood m) {
        return m == Mood.PULL
                ? r.pullMin() + random.nextInt(Math.max(1, r.pullMax() - r.pullMin() + 1))
                : r.restMin() + random.nextInt(Math.max(1, r.restMax() - r.restMin() + 1));
    }

    // ------------------------------------------------------------------ Lookup

    /** Rope marker: −1 boss end … +1 boat end. */
    public double marker() {
        return marker;
    }

    /** Marker as 0 (boss) … 1 (boat), for gauges. */
    public double progress() {
        return (marker + 1) / 2;
    }

    public double strain() {
        return strain;
    }

    public Mood mood() {
        return mood;
    }

    public Mood nextMood() {
        return next;
    }

    /** Side the boss pulls to now (−1 left, +1 right; only meaningful while pulling). */
    public int side() {
        return side;
    }

    /** Side of the coming pull (shown with the tell). */
    public int nextSide() {
        return nextSide;
    }

    public boolean thrashing() {
        return thrashUntil >= 0;
    }

    public boolean fraying() {
        return frayUntil >= 0;
    }

    public boolean cheering(long now) {
        return now < cheerUntil;
    }

    public boolean cheerReady(long now) {
        return now >= cheerReady;
    }

    public boolean over() {
        return over;
    }

    /** Test hook: puts the marker somewhere. */
    void setMarker(double value) {
        marker = value;
    }
}
