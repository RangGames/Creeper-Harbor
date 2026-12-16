package wiki.creeper.harbor.world.ship;

import org.jspecify.annotations.Nullable;

/** One virtual consignment. Its dispatch date stays fixed across retries and midnight. */
record Consignment(int season, long day, long ship, String stop, boolean returning) {
    static long price(long day, String stop, int price, double bonus) {
        int rate = 90 + Math.floorMod(day * 7 + stop.hashCode(), 21);
        return Math.round(Math.max(0, price) * 0.01 * rate * (1 + bonus));
    }

    String encode() {
        return season + ":" + day + ":" + ship + ":" + stop + ":" + returning;
    }

    static @Nullable Consignment decode(String value, int season) {
        String[] p = value.split(":", -1);
        if (p.length != 5
                || !p[0].equals(String.valueOf(season))
                || p[3].isEmpty()
                || (!p[4].equals("true") && !p[4].equals("false"))) return null;
        try {
            return new Consignment(
                    season,
                    Long.parseLong(p[1]),
                    Long.parseLong(p[2]),
                    p[3],
                    Boolean.parseBoolean(p[4]));
        } catch (NumberFormatException ignored) {
            return null;
        }
    }

    Consignment exchange() {
        return new Consignment(season, day, ship, stop, true);
    }

    String reference() {
        return "sea:" + season + ":" + day + ":" + stop;
    }

    boolean enough(double traveled, double distance, int radius) {
        return traveled >= Math.max(1, (distance - radius - 24) * 0.8);
    }
}
