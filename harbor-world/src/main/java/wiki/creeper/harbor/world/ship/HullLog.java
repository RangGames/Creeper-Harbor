package wiki.creeper.harbor.world.ship;

/** Proposed sailing balance. Persist only distance and fractional wear, never temporary boosts. */
record HullLog(double metres, double fraction) {
    static final HullLog EMPTY = new HullLog(0, 0);

    record Step(HullLog log, int hp) {}

    static int penalty(int hp, int max) {
        if (max <= 0) return 0;
        if (hp <= max * .25) return 15;
        return hp <= max * .5 ? 7 : 0;
    }

    static double factor(String hull, boolean night) {
        return switch (hull) {
            case "rowboat" -> 0;
            case "starlight" -> night ? .5 : 1;
            case "ocean_explorer" -> .6;
            default -> 1;
        };
    }

    static double cost(
            String hull,
            boolean night,
            boolean impact,
            double distance,
            int grade,
            double interval,
            double hit,
            double stat) {
        double wear = distance / Math.max(1, interval) * factor(hull, night);
        if (impact && !hull.equals("rowboat")) wear += hull.equals("icebreaker") ? hit / 3 : hit;
        return wear * Math.clamp(stat, 0., 2.) * (1 - .1 * Math.clamp(grade, 0, 3));
    }

    Step sail(int hp, int max, double distance, double cost) {
        if (!Double.isFinite(distance) || distance <= .25 || distance > 20 || hp <= 0)
            return new Step(this, hp);
        double accumulated = fraction + Math.max(0, cost);
        int whole = (int) Math.floor(accumulated + 1e-9);
        int floor = Math.min(hp, Math.max(1, (int) Math.ceil(max * .1)));
        return new Step(
                new HullLog(metres + distance, Math.max(0, accumulated - whole)),
                Math.max(floor, hp - whole));
    }

    static int boost(int streak) {
        return Math.clamp(streak, 0, 3) * 2;
    }

    static final class Steering {
        private int streak;
        private boolean struck;
        private boolean escaped;

        void begin() {
            struck = false;
            escaped = false;
        }

        void reset() {
            begin();
            streak = 0;
        }

        int bonus() {
            return boost(streak);
        }

        boolean escaped() {
            return escaped;
        }

        boolean turn(int tick, int impact) {
            if (escaped) return false;
            escaped = true;
            if (!struck && tick <= impact) streak = Math.min(3, streak + 1);
            else streak = 0;
            return true;
        }

        boolean hit(boolean moving, int tick, int impact) {
            if (!moving || escaped || struck || tick < impact) return false;
            struck = true;
            streak = 0;
            return true;
        }
    }
}
