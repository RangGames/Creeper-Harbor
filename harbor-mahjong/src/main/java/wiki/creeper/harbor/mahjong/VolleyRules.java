package wiki.creeper.harbor.mahjong;

import java.util.ArrayList;
import java.util.List;

/** One court. Even slots are blue, odd slots are orange. Clock values are server ticks. */
final class VolleyRules {
    static final double NET = -22.5;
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

    final int size;
    final int[] points = new int[2], sets = new int[2], next = new int[2];
    final boolean[] usedTimeout = new boolean[2];
    int serving, south, contacts, last = -1;
    boolean served, blocked, attackOnServe;
    final int first;

    VolleyRules(int size, int first) {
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
        return set() == 3 ? 15 : 21;
    }

    static boolean inside(double x, double z) {
        return x >= -58 && x < -38 && z >= -36 && z < -9;
    }

    static boolean serveZone(double x, double z, int side) {
        return x >= -58 && x < -38 && (side > 0 ? z >= -9 && z < -7 : z < -36 && z >= -38);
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
        attackOnServe = served && height - RADIUS > 103;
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
        boolean technical = !done && set() < 3 && sum == 21;
        if (swap) south = 1 - south;
        if (done) {
            sets[winner]++;
            if (sets[winner] < 2) {
                serving = set() == 2 ? 1 - first : decider;
                south = 1 - south;
                points[0] = points[1] = 0;
                next[0] = next[1] = 0;
                usedTimeout[0] = usedTimeout[1] = false;
            }
        }
        resetRally();
        return new Point(winner, a, b, swap, done, sets[winner] == 2, technical);
    }

    static Stroke stroke(boolean pass, boolean intercept, double vertical) {
        if (pass) return Stroke.PASS;
        if (intercept) return Stroke.BLOCK;
        return vertical > 0 ? Stroke.SMASH : Stroke.SHOT;
    }

    static final class Ball {
        double x, y, z, vx, vy, vz;
        boolean smash;

        Ball(double x, double y, double z) {
            this.x = x;
            this.y = y;
            this.z = z;
        }

        void hit(Stroke s, double yaw, double pitch) {
            double look = Math.clamp(-pitch / 90, -1, 1);
            double speed =
                    switch (s) {
                        case PASS -> .49;
                        case SMASH -> 1.5 * SPEED;
                        case BLOCK -> .41;
                        case SERVE, SHOT -> SPEED;
                    };
            double lift =
                    switch (s) {
                        case SERVE -> .51 + .09 * look;
                        case PASS -> .455 + .03 * look;
                        case SHOT -> .435 + .14 * look;
                        case SMASH -> .30 + .28 * look;
                        case BLOCK -> .16;
                    };
            double v = Math.sqrt(speed * speed - lift * lift);
            vy = lift;
            vx = -Math.sin(Math.toRadians(yaw)) * v;
            vz = Math.cos(Math.toRadians(yaw)) * v;
            smash = s == Stroke.SMASH;
        }

        Fault step(VolleyRules rules) {
            double oldZ = z;
            double oldX = x;
            x += vx;
            z += vz;
            double oldY = y;
            y += vy - GRAVITY / 2;
            vy -= GRAVITY;
            if ((oldZ < NET && z >= NET) || (oldZ > NET && z <= NET)) {
                double t = (NET - oldZ) / (z - oldZ);
                double cross = oldX + t * vx;
                if (cross < -58 || cross >= -38) return Fault.OUT;
                if (oldY + (y - oldY) * t <= 103) {
                    if (rules.served || rules.contacts >= 3 || oldY + (y - oldY) * t < 102)
                        return Fault.NET;
                    z = NET + Math.copySign(.08, oldZ - NET);
                    vz *= -.22;
                    vx *= .5;
                    vy *= .4;
                    smash = false;
                } else if (rules.attackOnServe) return Fault.SERVICE_ATTACK;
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
