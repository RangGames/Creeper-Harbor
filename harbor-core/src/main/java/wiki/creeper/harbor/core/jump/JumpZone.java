package wiki.creeper.harbor.core.jump;

record JumpZone(double x, double y, double z, float yaw, double height, double forward) {
    static final double MAX_HEIGHT = 24, MAX_FORWARD = 18;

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

    boolean contains(double px, double py, double pz) {
        return Math.abs(y - py) <= 0.32 && distance2(px, pz) <= 1;
    }

    boolean overlaps(JumpZone other) {
        return Math.abs(y - other.y) <= 0.64 && distance2(other.x, other.z) < 4;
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

    // Vanilla displacement before gravity and drag, assuming ordinary ground and no steering.
    Launch launch() {
        double lo = 0, hi = 3;
        for (int i = 0; i < 32; i++) {
            double mid = (lo + hi) / 2, rise = 0;
            for (double v = mid; v > 0; v = (v - 0.08) * 0.98) rise += v;
            if (rise < height) lo = mid;
            else hi = mid;
        }
        double h = 0, travel = 0, speed = 1, v = hi;
        do {
            h += v;
            v = (v - 0.08) * 0.98;
            travel += speed;
            speed *= travel == 1 ? 0.546 : 0.91;
        } while (h > 0);
        return new Launch(dx() * forward / travel, hi, dz() * forward / travel);
    }
}
