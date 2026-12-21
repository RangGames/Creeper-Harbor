package wiki.creeper.harbor.core.jump;

record JumpZone(double x, double y, double z, float yaw, double height, double forward) {
    static final double MAX_HEIGHT = 24, MAX_FORWARD = 18;
    static final double RADIUS = 2, WATER_REACH = 2.2;

    JumpZone {
        if (!Double.isFinite(x)
                || !Double.isFinite(y)
                || !Double.isFinite(z)
                || !Float.isFinite(yaw)
                || !(height >= 1 && height <= MAX_HEIGHT && forward >= 0 && forward <= MAX_FORWARD))
            throw new IllegalArgumentException("Invalid jump zone");
    }

    double dx() {
        return -Math.sin(Math.toRadians(yaw));
    }

    double dz() {
        return Math.cos(Math.toRadians(yaw));
    }

    double distance2(double px, double pz) {
        return (x - px) * (x - px) + (z - pz) * (z - pz);
    }

    boolean contains(double px, double py, double pz, boolean water) {
        return py <= y + .32
                && py >= y - (water ? WATER_REACH : .32)
                && distance2(px, pz) <= RADIUS * RADIUS;
    }

    boolean hasLeft(double px, double py, double pz, boolean ground, boolean water) {
        return distance2(px, pz) > (RADIUS + .1) * (RADIUS + .1)
                || ((ground || water) && (py > y + .5 || py < y - (water ? WATER_REACH + .2 : .5)));
    }

    boolean overlaps(JumpZone other) {
        return Math.abs(y - other.y) <= .64 && distance2(other.x, other.z) < 4 * RADIUS * RADIUS;
    }

    static @org.jspecify.annotations.Nullable JumpZone nearest(
            java.util.List<JumpZone> zones, double x, double y, double z, boolean water) {
        JumpZone best = null;
        double min = Double.POSITIVE_INFINITY;
        for (JumpZone pad : zones) {
            if (!pad.contains(x, y, z, water)) continue;
            double distance = pad.distance2(x, z) + (pad.y - y) * (pad.y - y);
            if (distance < min) {
                min = distance;
                best = pad;
            }
        }
        return best;
    }

    String encode() {
        return x + " " + y + " " + z + " " + yaw + " " + height + " " + forward;
    }

    static JumpZone decode(String row) {
        String[] v = row.split(" ", -1);
        if (v.length != 6) throw new IllegalArgumentException("Invalid jump zone data");
        return new JumpZone(
                Double.parseDouble(v[0]),
                Double.parseDouble(v[1]),
                Double.parseDouble(v[2]),
                Float.parseFloat(v[3]),
                Double.parseDouble(v[4]),
                Double.parseDouble(v[5]));
    }

    record Launch(double x, double y, double z) {}

    // Estimate level-ground travel without steering. Water slows the first part of the ascent.
    Launch launch(boolean water, double feet) {
        double depth = water ? Math.clamp(y - feet, 0, WATER_REACH) : 0;
        double lo = 0, hi = 3.8;
        for (int i = 0; i < 32; i++) {
            double mid = (lo + hi) / 2, rise = 0, v = mid;
            while (v > 0) {
                boolean wet = water && (rise == 0 || rise < depth);
                rise += v;
                v = wet ? v * .8 - .005 : (v - .08) * .98;
            }
            if (rise < height + depth) lo = mid;
            else hi = mid;
        }
        double h = 0, travel = 0, speed = 1, v = hi;
        do {
            boolean wet = water && (h == 0 || h < depth);
            double drag = wet ? .8 : (travel == 0 ? .546 : .91);
            h += v;
            v = wet ? v * .8 - .005 : (v - .08) * .98;
            travel += speed;
            speed *= drag;
        } while (v > 0 || h > depth);
        double horizontal = Math.min(3.89, forward / travel);
        return new Launch(dx() * horizontal, hi, dz() * horizontal);
    }
}
