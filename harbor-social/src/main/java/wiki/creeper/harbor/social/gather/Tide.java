package wiki.creeper.harbor.social.gather;

import java.util.random.RandomGenerator;

/** Wall clock intervals, including the five-minute warning in high tide. */
record Tide(boolean open, long end, boolean warned) {
    static Tide start(boolean open, long now, RandomGenerator random) {
        return new Tide(open, now + random.nextInt(10, 31) * 60000L, false);
    }

    Tide advance(long now, RandomGenerator random) {
        if (now >= end) return start(!open, now, random);
        if (!open && !warned && now >= end - 300000L) return new Tide(false, end, true);
        return this;
    }

    String encode() {
        return open + "," + end + "," + warned;
    }

    static Tide restore(String value, long now, RandomGenerator random) {
        String[] parts = value.split(",", -1);
        if (parts.length == 3) {
            try {
                long end = Long.parseLong(parts[1]);
                if (end > now && end <= now + 1800000L) {
                    boolean open = Boolean.parseBoolean(parts[0]);
                    return new Tide(
                            open,
                            end,
                            Boolean.parseBoolean(parts[2]) || (!open && end - now < 299000L));
                }
            } catch (NumberFormatException ignored) {
                // Start a fresh interval if the saved clock is unreadable.
            }
        }
        return start(false, now, random);
    }
}
