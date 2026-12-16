package wiki.creeper.harbor.boss.logic;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/** Server-owned raft encounter. Actions are discrete and never require simultaneous inputs. */
public final class RaftHunt {
    public enum Step {
        SWIM,
        WARN,
        ATTACK,
        LURE,
        TRAPPED,
        NET,
        CLOSING
    }

    public enum Move {
        MUD,
        SWEEP,
        BREACH,
        RAM,
        FEINT,
        DOUBLE
    }

    public enum Use {
        TAKEN,
        CARRYING,
        NEED_BAIT,
        SET,
        READY,
        HAUL,
        FASTEN,
        CLOSED,
        WAIT
    }

    private final Set<UUID> carriers = new HashSet<>();
    private final RandomGenerator random;
    private final int trapTicks;
    private final int warnTicks;
    private Step step = Step.SWIM;
    private Move move = Move.MUD;
    private long start;
    private long swimStart;
    private int duration = 80;
    private int armed;
    private int side = 1;
    private int stage;
    private int waves;
    private int sequence;
    private int needed = 1;
    private int impacts;
    private boolean hauled;

    public RaftHunt(RandomGenerator random, int trapTicks, int warnTicks) {
        this.random = random;
        this.trapTicks = Math.max(140, trapTicks);
        this.warnTicks = Math.max(50, warnTicks);
    }

    private void enter(Step next, long now, int ticks) {
        step = next;
        start = now;
        duration = ticks;
        impacts = 0;
    }

    public void begin(long now) {
        swimStart = now;
        enter(Step.SWIM, now, 80);
    }

    public void net(long now) {
        armed = 0;
        carriers.clear();
        enter(Step.NET, now, Integer.MAX_VALUE);
    }

    public int stage() {
        return stage;
    }

    public int side() {
        return side;
    }

    public Step step() {
        return step;
    }

    public Move move() {
        return move;
    }

    public long left(long now) {
        return start + duration - now;
    }

    public double progress(long now) {
        return Math.clamp((double) (now - start) / duration, 0, 1);
    }

    public boolean carrying(UUID id) {
        return carriers.contains(id);
    }

    public boolean set(int index) {
        return (armed & index) != 0;
    }

    public boolean ready() {
        return Integer.bitCount(armed) >= needed;
    }

    public boolean hitNow(long now) {
        if (step != Step.ATTACK && step != Step.LURE) return false;
        boolean twice = step == Step.ATTACK && move == Move.DOUBLE;
        if (impacts >= (twice ? 2 : 1)) return false;
        double moment = twice ? .25 + .50 * impacts : step == Step.LURE ? .92 : .5;
        if (progress(now) < moment) return false;
        impacts++;
        return true;
    }

    /** Index 0 is the bait barrel, 1 and 2 are the left and right winches. */
    public Use use(UUID id, int index, long now) {
        if (index < 0 || index > 2) return Use.WAIT;
        if (step == Step.NET) {
            if (index == 0 || set(index)) return Use.WAIT;
            armed |= index;
            if (armed == 3) {
                enter(Step.CLOSING, now, 82);
                return Use.CLOSED;
            }
            return Use.FASTEN;
        }
        if (step == Step.TRAPPED) {
            if (hauled || left(now) <= 0 || index != (side < 0 ? 1 : 2)) return Use.WAIT;
            hauled = true;
            return Use.HAUL;
        }
        if (step == Step.CLOSING || step == Step.LURE || ready()) return Use.WAIT;
        if (index == 0) return carriers.add(id) ? Use.TAKEN : Use.CARRYING;
        if (set(index)) return Use.WAIT;
        if (!carriers.remove(id)) return Use.NEED_BAIT;
        armed |= index;
        if (step == Step.SWIM) side = index == 1 ? -1 : 1;
        return ready() ? Use.READY : Use.SET;
    }

    /** Returns true once per transition. A missed haul resets only the current lure. */
    public boolean tick(long now, double hp, boolean slow) {
        if (left(now) > 0 || step == Step.NET || step == Step.CLOSING) return false;
        switch (step) {
            case SWIM -> {
                if (ready() && waves >= 2) {
                    if (armed != 3) side = armed == 1 ? -1 : 1;
                    enter(Step.LURE, now, 90 + (slow ? 10 : 0));
                } else {
                    side = armed == 1 ? -1 : armed == 2 ? 1 : random.nextBoolean() ? 1 : -1;
                    move =
                            switch (stage) {
                                case 0 -> sequence % 2 == 0 ? Move.MUD : Move.SWEEP;
                                case 1 ->
                                        switch (sequence % 4) {
                                            case 0 -> Move.RAM;
                                            case 1 -> Move.FEINT;
                                            case 2 -> Move.BREACH;
                                            default -> Move.MUD;
                                        };
                                default ->
                                        switch (sequence % 4) {
                                            case 0 -> Move.DOUBLE;
                                            case 1 -> Move.RAM;
                                            case 2 -> Move.FEINT;
                                            default -> Move.BREACH;
                                        };
                            };
                    sequence++;
                    enter(Step.WARN, now, warnTicks + (slow ? 10 : 0));
                }
            }
            case WARN -> enter(Step.ATTACK, now, move == Move.DOUBLE ? 60 : 36);
            case ATTACK -> {
                waves++;
                enter(Step.SWIM, now, ready() && waves >= 2 ? 26 : 60 - stage * 10);
            }
            case LURE -> {
                hauled = false;
                enter(Step.TRAPPED, now, trapTicks);
            }
            case TRAPPED -> {
                armed = 0;
                waves = hauled ? 0 : 1;
                int next = hp <= .35 ? 2 : hp <= .70 ? 1 : 0;
                if (stage != next) sequence = 0;
                stage = next;
                needed = stage == 2 ? 2 : 1;
                enter(Step.SWIM, now, 80);
            }
            default -> throw new IllegalStateException();
        }
        return true;
    }

    public boolean hauled() {
        return hauled;
    }

    /** Signed lateral distance from the deck centre and the locked mud target. */
    public boolean unsafe(double x, double z, double targetX, double targetZ) {
        if (step == Step.LURE) return side * x > .65;
        return switch (move) {
            case MUD -> Math.hypot(x - targetX, z - targetZ) <= 2.7;
            case SWEEP, RAM -> x * side > 0;
            case BREACH, DOUBLE -> Math.abs(z + 1.5) < 1.8;
            case FEINT -> Math.abs(x) > 2.4;
        };
    }

    public record Pose(double x, double y, double z) {}

    /** Relative to deck height. A second breach reverses the same safe corridor. */
    public Pose target(long now) {
        double u = progress(now);
        double a = .25 + (now - swimStart) * (.022 + stage * .006);
        double x = 12 * Math.sin(a);
        double z = -12 * Math.cos(a);
        double bob = .45 * Math.sin(4 * a);
        return switch (step) {
            case SWIM -> new Pose(x, .25 + bob, z);
            case WARN ->
                    switch (move) {
                        case MUD -> new Pose(x, 1, z);
                        case FEINT ->
                                new Pose(
                                        side * 10 * Math.cos(Math.PI * u),
                                        -3 * Math.sin(Math.PI * u),
                                        -9);
                        case SWEEP, RAM -> new Pose(side * (12 - 2 * u), .25 + bob, -1);
                        case BREACH, DOUBLE -> new Pose(-side * 11, -2 * u, -1.5);
                    };
            case ATTACK ->
                    switch (move) {
                        case MUD -> new Pose(x, .25 + bob, z);
                        case FEINT -> new Pose(-side * 8, 4 * Math.sin(Math.PI * u), -8);
                        case SWEEP, RAM ->
                                new Pose(
                                        side * (10 - 3 * Math.sin(Math.PI * u)),
                                        1.6 * Math.sin(Math.PI * u),
                                        -1);
                        case BREACH, DOUBLE -> {
                            double v = move == Move.DOUBLE ? 1 - Math.abs(2 * u - 1) : u;
                            yield new Pose(side * (22 * v - 11), -1 + 10 * 4 * v * (1 - v), -1.5);
                        }
                    };
            case LURE ->
                    new Pose(
                            side * (13 - 6.5 * u * u * u),
                            1 - 1.5 * Math.sin(Math.PI * u),
                            -2 - 5 * (1 - u));
            case TRAPPED -> new Pose(side * 6.5, 1.1 + .35 * Math.sin(10 * Math.PI * u), -2);
            case NET -> new Pose(3, .8 + bob, -11);
            case CLOSING -> new Pose(3, 1 + 3 * Math.sin(Math.PI * u), -11);
        };
    }
}
