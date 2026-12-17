package wiki.creeper.harbor.boss.logic;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.random.RandomGenerator;

/** Fixed server windows. A late packet cannot retarget an announced attack. */
public final class RaftHunt {
    public enum Step {
        SWIM,
        MUD,
        DIVE,
        WARN,
        IMPACT,
        OPEN,
        REEL,
        CLOSING
    }

    public enum Move {
        RAM,
        SWEEP,
        BREACH,
        SURGE
    }

    // The HUD reads actual player health. A lethal encounter hit leaves the player rescuable.
    public record Wound(double remaining, boolean down) {
        public static Wound resolve(double hp, double damage) {
            return new Wound(Math.max(Math.min(hp, 1), hp - Math.max(0, damage)), damage >= hp);
        }
    }

    public static double recovery(double hp, double max, boolean rescued) {
        return Math.max(hp, max * (rescued ? .6 : .3));
    }

    public record Pose(double x, double y, double z) {}

    public record Ring(double x, double z) {}

    public record Timing(int warning, int acceleration, int link) {}

    private final Timing timing;
    private final RandomGenerator random;
    private final boolean hard;
    private Step step = Step.SWIM;
    private Move move = Move.RAM;
    private long start;
    private int duration, stage, attacks, side = -1, bait, lures = 2, metres, misses, crew = 1;
    private boolean braced, muddy, first = true;
    private final Map<UUID, Integer> holds = new HashMap<>();
    private final Map<UUID, Ring> choices = new HashMap<>();
    private List<Ring> rings = List.of();
    private long firstStrike;
    private boolean linked;
    private final Set<UUID> hits = new HashSet<>();

    public RaftHunt(RandomGenerator random, boolean hard) {
        this(random, hard, new Timing(76, 7, 30));
    }

    public RaftHunt(RandomGenerator random, boolean hard, Timing timing) {
        this.timing = timing;
        this.random = random;
        this.hard = hard;
    }

    public Step step() {
        return step;
    }

    public Move move() {
        return move;
    }

    public int side() {
        return side;
    }

    public int stage() {
        return stage;
    }

    public int metres() {
        return metres;
    }

    public int bait() {
        return bait;
    }

    public int lures() {
        return lures;
    }

    public boolean first() {
        return first;
    }

    public boolean braced() {
        return braced;
    }

    public boolean closing() {
        return step == Step.CLOSING;
    }

    public long left(long now) {
        return Math.max(0, start + duration - now);
    }

    public double progress(long now) {
        return Math.clamp((double) (now - start) / duration, 0, 1);
    }

    private void enter(Step next, long now, int ticks) {
        step = next;
        start = now;
        duration = ticks;
    }

    public void begin(long now) {
        enter(Step.SWIM, now, 110);
    }

    public void tug(long now) {
        metres = 18;
        bait = 0;
        braced = false;
        first = false;
        enter(Step.SWIM, now, 60);
    }

    public boolean lure(int direction) {
        if (stage < 1 || metres > 0 || lures <= 0 || bait != 0 || Math.abs(direction) != 1)
            return false;
        bait = direction;
        lures--;
        return true;
    }

    public double ringX() {
        return move == Move.RAM ? -side * 3.2 : 0;
    }

    public double ringZ() {
        return move == Move.RAM ? 0 : move == Move.SWEEP ? -side * 3.5 : 3;
    }

    public double radius() {
        // Do not extend a mercy ring into the final wave.
        return misses >= 2 ? (move == Move.SURGE ? 2 : 2.4) : 1.8;
    }

    public boolean unsafe(double x, double z) {
        return switch (move) {
            case RAM -> x * side > .35;
            case SWEEP -> z * side > 0;
            case BREACH -> Math.abs(z + 1.5) < 2.4;
            case SURGE -> z < 1;
        };
    }

    public List<Ring> rings() {
        return rings;
    }

    public static List<Ring> positions(double x, double z, boolean split) {
        if (!split) return List.of(new Ring(x, z));
        return x == 0
                ? List.of(new Ring(-2.5, z), new Ring(2.5, z))
                : List.of(new Ring(x, -2.5), new Ring(x, 2.5));
    }

    public boolean locked(Ring ring) {
        return choices.entrySet().stream()
                .anyMatch(entry -> entry.getValue().equals(ring) && held(entry.getKey()) == 16);
    }

    public boolean hold(UUID id, double x, double z) {
        if (step != Step.WARN || held(id) == 16 || unsafe(x, z)) return false;
        for (Ring ring : rings) {
            if (Math.hypot(x - ring.x(), z - ring.z()) > radius() || locked(ring)) continue;
            if (!ring.equals(choices.put(id, ring))) holds.remove(id);
            if (holds.merge(id, 1, Integer::sum) != 16) return false;
            braced = rings.stream().allMatch(this::locked);
            return true;
        }
        return false;
    }

    public boolean landed(UUID id) {
        return hits.contains(id);
    }

    public boolean linked() {
        return linked;
    }

    public boolean canLink(long now) {
        return step == Step.OPEN
                && braced
                && crew == 2
                && hits.size() == 1
                && now - firstStrike <= timing.link()
                && left(now) > 0;
    }

    public int held(UUID id) {
        return Math.min(16, holds.getOrDefault(id, 0));
    }

    public boolean hit(UUID id) {
        return hits.contains(id) || (!braced && !hits.isEmpty());
    }

    public int strike(UUID id, long now) {
        if (step != Step.OPEN
                || left(now) == 0
                || hits.size() >= crew
                || (!braced && !hits.isEmpty())
                || !hits.add(id)) return 0;
        if (!braced) return 3;
        if (hits.size() == 1) firstStrike = now;
        else linked = now - firstStrike <= timing.link();
        return crew == 1 ? 7 : hits.size() == 1 ? 4 : linked ? 3 : 1;
    }

    public boolean reel(long now) {
        if (step != Step.REEL || left(now) == 0) return false;
        metres -= 6;
        misses = 0;
        enter(metres == 0 ? Step.CLOSING : Step.SWIM, now, metres == 0 ? 80 : 50);
        return true;
    }

    private void warn(long now, boolean slow, int present) {
        crew = Math.clamp(present, 1, 2);
        rings = positions(ringX(), ringZ(), !first && crew == 2);
        choices.clear();
        linked = false;
        braced = false;
        holds.clear();
        hits.clear();
        int warning =
                first
                        ? 80
                        : Math.max(
                                54,
                                timing.warning()
                                        - timing.acceleration() * (metres > 0 ? 2 : stage)
                                        - (hard ? 6 : 0));
        enter(Step.WARN, now, warning + (slow ? 10 : 0));
    }

    private void choose() {
        if (metres > 0) {
            move = metres == 18 ? Move.RAM : metres == 12 ? Move.SWEEP : Move.SURGE;
            side = metres == 18 ? -1 : 1;
            return;
        }
        if (first) return;
        if (bait != 0) {
            move = Move.RAM;
            side = bait;
            bait = 0;
            return;
        }
        side = random.nextBoolean() ? 1 : -1;
        if (stage == 2 && move != Move.BREACH && (attacks % 2 == 0 || random.nextBoolean()))
            move = Move.BREACH;
        else move = move == Move.RAM ? Move.SWEEP : Move.RAM;
    }

    public boolean tick(long now, double hp, boolean slow, int present) {
        if (metres == 0) stage = hp <= .4 ? 2 : hp <= .7 ? 1 : 0;
        if (left(now) > 0 || closing()) return false;
        switch (step) {
            case SWIM -> {
                if (metres == 0 && stage > 0 && !muddy && (hard || attacks % 2 == 1)) {
                    muddy = true;
                    enter(Step.MUD, now, slow ? 90 : 80);
                    break;
                }
                choose();
                if (metres == 0 && move == Move.BREACH) enter(Step.DIVE, now, 36);
                else warn(now, slow, present);
            }
            case MUD -> enter(Step.SWIM, now, 24);
            case DIVE -> warn(now, slow, present);
            case WARN -> enter(Step.IMPACT, now, 36);
            case IMPACT -> {
                if (metres > 0) {
                    if (!braced) misses++;
                    enter(braced ? Step.REEL : Step.SWIM, now, braced ? (hard ? 70 : 90) : 48);
                } else {

                    enter(
                            Step.OPEN,
                            now,
                            (braced
                                            ? (first
                                                    ? 160
                                                    : Math.max(
                                                            60, 100 - stage * 14 - (hard ? 12 : 0)))
                                            : 50)
                                    + 6);
                }
            }
            case OPEN -> {
                first = false;
                attacks++;
                muddy = false;
                enter(Step.SWIM, now, (hard ? 70 : 94) - stage * 14);
            }
            case REEL -> {
                misses++;
                enter(Step.SWIM, now, 48);
            }
            case CLOSING -> {
                return false;
            }
        }
        return true;
    }

    /** Horseshoe around the bow. Only a breach may cross above the boat. */
    public Pose target(long now) {
        double u = progress(now), bob = .28 * Math.sin((now % 100000) * .15);
        if (closing()) return new Pose(2.8, 1 + 5 * Math.sin(Math.PI * u), -10.5);
        if (metres > 0)
            return new Pose(
                    side * 3,
                    .55 + bob + (step == Step.IMPACT ? 1.2 * Math.sin(Math.PI * u) : 0),
                    -9 - metres * .42);
        if (step == Step.SWIM || step == Step.MUD) {
            double angle = first ? .25 - u * 1.6 : 2 * Math.sin(now * .021);
            return new Pose(12 * Math.sin(angle), .3 + bob, -12 * Math.cos(angle));
        }
        if (step == Step.DIVE) return new Pose(-side * 11, -2.4 * Math.sin(Math.PI * u), -2);
        if (step == Step.OPEN)
            return new Pose(side * 8, braced ? 1.1 + bob : .25 + bob, -3 + u * 3);
        if (step == Step.WARN) {
            double z = move == Move.SWEEP ? side * 3 * u : -2;
            return new Pose((move == Move.BREACH ? -side : side) * (12 - u * 2), .3 + bob, z);
        }
        if (move == Move.SWEEP)
            return new Pose(side * (10 - 2 * Math.sin(Math.PI * u)), .75 + bob, side * (3 - 6 * u));
        if (move == Move.BREACH)
            return new Pose(side * (22 * u - 11), .4 + 8 * Math.sin(Math.PI * u), -1.5);
        return new Pose(
                side * (10 - 3 * Math.sin(Math.PI * u)), .4 + 1.5 * Math.sin(Math.PI * u), -2);
    }
}
