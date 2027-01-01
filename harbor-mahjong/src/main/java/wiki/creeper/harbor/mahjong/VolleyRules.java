package wiki.creeper.harbor.mahjong;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/** One court. Even slots are blue, odd slots are orange. Clock values are server ticks. */
final class VolleyRules {
    static final double NET = -22.5;
    static final double NET_TOP = 104;
    static final double FLOOR = 100;
    static final double GRAVITY = 0.03;
    static final double RADIUS = 9.0 / 32;
    static final double SPEED = 0.72;

    enum Stroke {
        SERVE,
        PASS,
        SHOT,
        SMASH,
        BLOCK
    }

    enum Fault {
        NONE,
        OUT,
        GROUND,
        NET,
        DOUBLE,
        FOUR,
        FOOT,
        LATE,
        SERVICE_BLOCK,
        SERVICE_ATTACK
    }

    record Place(int x, int z) {}

    record Point(
            int winner,
            int blue,
            int orange,
            boolean swapped,
            boolean setDone,
            boolean finished,
            boolean technical) {}

    final List<VolleyRecords.Score> completed = new ArrayList<>();
    final int size, rounds, target;
    final int[] points = new int[2], sets = new int[2], next = new int[2];
    final boolean[] usedTimeout = new boolean[2];
    int serving, south, contacts, last = -1;
    boolean served, blocked, attackOnServe;
    final int first;

    VolleyRules(int size, int first, int rounds, int target) {
        if (rounds < 1 || rounds > 3 || (target != 11 && target != 21))
            throw new IllegalArgumentException();
        this.rounds = rounds;
        this.target = target;
        if ((size != 1 && size != 2) || first < 0 || first > 1)
            throw new IllegalArgumentException();
        this.size = size;
        this.first = first;
        serving = first;
    }

    int server() {
        return serving + 2 * next[serving];
    }

    int side(int team) {
        return team == south ? 1 : -1;
    }

    int team(double z) {
        return z > NET ? south : 1 - south;
    }

    int set() {
        return sets[0] + sets[1] + 1;
    }

    int goal() {
        return target;
    }

    int matchWinner() {
        return sets[0] == sets[1] ? -1 : sets[0] > sets[1] ? 0 : 1;
    }

    static boolean inside(double x, double z) {
        return x >= -58 && x < -38 && z >= -36 && z < -9;
    }

    static boolean serveZone(double x, double z, int side) {
        return x >= -58 && x < -38 && (side > 0 ? z >= -9 && z < -7 : z < -36 && z >= -38);
    }

    double startZ(int slot) {
        return NET + (slot == server() ? 14 : 7) * side(slot % 2);
    }

    boolean positioned(int slot, double x, double z) {
        int sign = side(slot % 2);
        return slot == server()
                ? serveZone(x, z, sign)
                : (z - NET) * sign >= .32 && x >= -59 && x <= -37 && z >= -38 && z <= -7;
    }

    static List<Place> perimeter() {
        List<Place> seats = new ArrayList<>();
        for (int i = 0; i <= 14; i++) {
            for (int z : i == 0 ? new int[] {-23} : new int[] {-23 - i, -23 + i}) {
                seats.add(new Place(-59, z));
                seats.add(new Place(-38, z));
            }
        }
        for (int i = 0; i < 10; i++)
            for (int x : new int[] {-58 + i, -39 - i}) {
                seats.add(new Place(x, -37));
                seats.add(new Place(x, -9));
            }
        return List.copyOf(seats);
    }

    void resetRally() {
        last = -1;
        contacts = 0;
        served = false;
        blocked = false;
        attackOnServe = false;
    }

    Fault touch(int slot, Stroke stroke, double height) {
        if (stroke == Stroke.SERVE) {
            resetRally();
            last = slot;
            served = true;
            return Fault.NONE;
        }
        if (served && stroke == Stroke.BLOCK) return Fault.SERVICE_BLOCK;
        if (slot == last && !blocked && size == 2) return Fault.DOUBLE;
        if (last % 2 != slot % 2) contacts = 0;
        if (++contacts > 3) return Fault.FOUR;
        attackOnServe = served && height - RADIUS > NET_TOP;
        served = false;
        blocked = stroke == Stroke.BLOCK;
        last = slot;
        return Fault.NONE;
    }

    Point score(int winner, int decider) {
        boolean change = winner != serving;
        serving = winner;
        if (change) next[winner] = (next[winner] + 1) % size;
        points[winner]++;
        int a = points[0], b = points[1], sum = a + b;
        boolean done = points[winner] >= goal() && points[winner] - points[1 - winner] >= 2;
        boolean swap = !done && sum % (set() == 3 ? 5 : 7) == 0;
        boolean technical = !done && target == 21 && set() < 3 && sum == 21;
        if (swap) south = 1 - south;
        if (done) {
            completed.add(new VolleyRecords.Score(a, b));
            sets[winner]++;
            if (set() <= rounds) {
                serving = set() == 2 ? 1 - first : decider;
                south = 1 - south;
                points[0] = points[1] = 0;
                next[0] = next[1] = 0;
                usedTimeout[0] = usedTimeout[1] = false;
            }
        }
        resetRally();
        return new Point(winner, a, b, swap, done, done && set() > rounds, technical);
    }

    static Stroke stroke(boolean right, boolean sneaking, boolean intercept) {
        if (!sneaking) return right ? Stroke.SMASH : Stroke.SHOT;
        return right && intercept ? Stroke.BLOCK : Stroke.PASS;
    }

    record Landing(double x, double z, int ticks, boolean inBounds) {}

    static final class Ball {
        double x, y, z, vx, vy, vz;
        boolean smash;
        private int flatTicks;

        Ball(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        void hit(Stroke s, double yaw, double pitch) {
            double look = Math.clamp(-pitch / 90, -1, 1);
            double speed =
                    switch (s) {
                        case PASS -> .57;
                        case SMASH -> 1.5 * SPEED;
                        case BLOCK -> .41;
                        case SERVE, SHOT -> SPEED;
                    };
            double lift =
                    switch (s) {
                        case SERVE -> .585 + .055 * look;
                        case PASS -> .54 + .025 * look;
                        case SHOT -> .54 + .115 * look;
                        case SMASH -> speed * Math.sin(Math.toRadians(-pitch));
                        case BLOCK -> .16;
                    };
            double v = Math.sqrt(speed * speed - lift * lift);
            vy = lift;
            vx = -Math.sin(Math.toRadians(yaw)) * v;
            vz = Math.cos(Math.toRadians(yaw)) * v;
            smash = s == Stroke.SMASH;
            // Keep the shot straight across the court, then let high misses fall normally.
            flatTicks = smash ? 16 : 0;
        }

        // The flight is deterministic between contacts, including rebounds off the mesh.
        Optional<Landing> predict(VolleyRules rules) {
            Ball copy = new Ball(x, y, z);
            copy.vx = vx;
            copy.vy = vy;
            copy.vz = vz;
            copy.smash = smash;
            copy.flatTicks = flatTicks;
            for (int ticks = 1; ticks <= 100; ticks++) {
                Fault result = copy.step(rules);
                if (result == Fault.NONE) continue;
                if (result == Fault.GROUND || (result == Fault.OUT && copy.y <= FLOOR + RADIUS)) {
                    return Optional.of(new Landing(copy.x, copy.z, ticks, result == Fault.GROUND));
                }
                break;
            }
            return Optional.empty();
        }

        Fault step(VolleyRules rules) {
            double oldZ = z;
            double oldX = x;
            x += vx;
            z += vz;
            double oldY = y;
            double gravity = flatTicks > 0 ? .004 : GRAVITY;
            if (flatTicks > 0) flatTicks--;
            y += vy - gravity / 2;
            vy -= gravity;
            // Sweep the full 9-pixel cube across the mesh, including a smash that
            // enters and exits the slab in a single tick. The display interpolates linearly.
            if (Math.min(oldZ, z) <= NET + RADIUS && Math.max(oldZ, z) >= NET - RADIUS) {
                double enter = 0, exit = 1;
                if (vz != 0) {
                    double extent = Math.copySign(RADIUS, vz);
                    enter = Math.max(0, (NET - extent - oldZ) / vz);
                    exit = Math.min(1, (NET + extent - oldZ) / vz);
                }
                double lowest = oldY + (y - oldY) * (y >= oldY ? enter : exit);
                double left = Math.min(oldX + vx * enter, oldX + vx * exit) - RADIUS;
                double right = Math.max(oldX + vx * enter, oldX + vx * exit) + RADIUS;
                if (left < -58 || right > -38) return Fault.OUT;
                if (lowest - RADIUS <= NET_TOP) {
                    if (rules.served || rules.contacts >= 3 || lowest < 102) return Fault.NET;
                    double side =
                            rules.last < 0
                                    ? Math.copySign(1, oldZ - NET)
                                    : rules.side(rules.last % 2);
                    z = NET + side * (RADIUS + .01);
                    vz = side * Math.abs(vz) * .22;
                    vx *= .5;
                    vy *= .4;
                    smash = false;
                    flatTicks = 0;
                } else if (rules.attackOnServe
                        && ((oldZ < NET && z >= NET) || (oldZ > NET && z <= NET))) {
                    return Fault.SERVICE_ATTACK;
                }
            }
            if (y <= FLOOR + RADIUS) {
                double t = Math.clamp((oldY - FLOOR - RADIUS) / (oldY - y), 0, 1);
                x = oldX + t * vx;
                z = oldZ + t * vz;
                return inside(x, z) ? Fault.GROUND : Fault.OUT;
            }
            return Fault.NONE;
        }
    }
}
