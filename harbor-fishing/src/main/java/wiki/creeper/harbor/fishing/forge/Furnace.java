package wiki.creeper.harbor.fishing.forge;

import java.util.Arrays;
import java.util.stream.Collectors;
import wiki.creeper.harbor.common.content.type.Balance;

/** Mutable draft confined to one action. Only immutable snapshots enter the player cache. */
final class Furnace {
    static final int MAX = 15;
    int step = -1,
            ore,
            lastBreak,
            dust,
            stones,
            high,
            essence,
            shards,
            lesson,
            gift,
            found,
            cooled,
            effects,
            style,
            hits,
            breaks;
    boolean unlocked;
    final int[] attempts = new int[3], drops = new int[3];
    final int[] gems = new int[16], recycled = new int[16];

    ForgeStore.Snapshot snapshot(long revision, int season) {
        int[] v = {
            season,
            step,
            ore,
            lastBreak,
            dust,
            stones,
            high,
            essence,
            shards,
            lesson,
            gift,
            found,
            cooled,
            effects,
            style,
            hits,
            breaks,
            unlocked ? 1 : 0
        };
        return new ForgeStore.Snapshot(
                revision,
                java.util.stream.Stream.of(v, gems, recycled, attempts, drops)
                        .flatMapToInt(Arrays::stream)
                        .mapToObj(Integer::toString)
                        .collect(Collectors.joining(",")));
    }

    static Furnace read(ForgeStore.Snapshot s, int season) {
        int[] v = Arrays.stream(s.payload().split(",")).mapToInt(Integer::parseInt).toArray();
        if (v.length != 56) throw new IllegalArgumentException("Invalid forge payload");
        Furnace f = new Furnace();
        f.lesson = v[9];
        f.gift = v[10];
        f.found = v[11];
        f.cooled = v[12];
        f.effects = v[13];
        f.style = v[14];
        f.hits = v[15];
        f.breaks = v[16];
        f.unlocked = v[17] != 0;
        if (v[0] == season) {
            f.step = v[1];
            f.ore = v[2];
            f.lastBreak = v[3];
            f.dust = v[4];
            f.stones = v[5];
            f.high = v[6];
            f.essence = v[7];
            f.shards = v[8];
            System.arraycopy(v, 50, f.attempts, 0, 3);
            System.arraycopy(v, 53, f.drops, 0, 3);
            System.arraycopy(v, 18, f.gems, 0, 16);
            System.arraycopy(v, 34, f.recycled, 0, 16);
        }
        return f;
    }

    enum Source {
        GATHER(0, "gather", .4),
        HUNT(1, "hunt", .8),
        FISH(2, "fish", 1.8);
        final String key;
        final double rate;

        final int index;

        Source(int index, String key, double rate) {
            this.index = index;
            this.key = key;
            this.rate = rate;
        }

        double percent(Balance b) {
            return Math.clamp(b.number("forge.drop." + key, rate), 0, 100);
        }
    }

    boolean roll(Balance b, Source source, int basisPoints) {
        unlocked = true;
        attempts[source.index]++;
        if (basisPoints >= Math.round(source.percent(b) * 100)) return false;
        drops[source.index]++;
        ore++;
        return true;
    }

    boolean practice() {
        return lesson < 5;
    }

    int level() {
        return practice() ? lesson : step;
    }

    boolean insert() {
        if (!unlocked || practice() || step != -1 || ore < 1) return false;
        ore--;
        step = 0;
        found |= 1;
        return true;
    }

    boolean retrieve() {
        if (!unlocked || practice() || step != 0 || ore == Integer.MAX_VALUE) return false;
        ore++;
        step = -1;
        return true;
    }

    int cost(Balance b) {
        return practice() ? 0 : Math.max(0, b.integer("forge.fee.s" + step, FEES[step]));
    }

    int chance(Balance b) {
        return practice()
                ? 100
                : Math.clamp(b.integer("forge.chance.s" + step, 100 - step * 5), 0, 100);
    }

    boolean hammer(Balance b, int roll) {
        if (!unlocked || level() < 0 || level() >= (practice() ? 4 : MAX))
            throw new IllegalStateException("No hammer action");
        if (practice()) {
            lesson++;
            return true;
        }
        hits++;
        if (roll < chance(b)) {
            lastBreak = 0;
            found |= 1 << ++step;
            return true;
        }
        lastBreak = step + 1;
        shards += lastBreak;
        breaks++;
        step = -1;
        return false;
    }

    boolean quench(boolean keep, Balance b) {
        if (practice()) {
            if (lesson != 4 || keep) return false;
            lesson = 5;
            gift = 3;
            return true;
        }
        if (step < 1) return false;
        cooled |= 1 << step;
        if (keep) gems[step]++;
        else crush(step, b);
        step = -1;
        return true;
    }

    void crush(int i, Balance b) {
        if (i < 4) {
            dust += i;
            stones += dust / 5;
            dust %= 5;
        }
        stones += normal(b, i);
        high += upper(b, i);
        essence += pure(b, i);
    }

    static boolean socketLevel(int i) {
        return i == 5 || i == 8 || i == 9 || i == 10;
    }

    /** Negative socket values denote bound minerals and must stay bound when removed. */
    java.util.OptionalInt exchangeSocket(int old, int replacement) {
        if ((old != 0 && !socketLevel(Math.abs(old)))
                || (replacement != 0 && !socketLevel(replacement))
                || Math.abs(old) == replacement
                || (old > 0 && gems[old] == Integer.MAX_VALUE)
                || (old < 0 && recycled[-old] == Integer.MAX_VALUE))
            return java.util.OptionalInt.empty();
        boolean bound = replacement > 0 && recycled[replacement] > 0;
        if (replacement != 0 && !consume(replacement)) return java.util.OptionalInt.empty();
        if (old > 0) gems[old]++;
        if (old < 0) recycled[-old]++;
        return java.util.OptionalInt.of(bound ? -replacement : replacement);
    }

    boolean consume(int i) {
        if (recycled[i] > 0) {
            recycled[i]--;
            return true;
        }
        if (gems[i] < 1) return false;
        gems[i]--;
        return true;
    }

    // Preview and settlement must use the same allocation, including partial practice credit.
    record Cost(int practice, int normal, int upper, int gemLevel) {
        boolean available(Furnace f) {
            return f.gift >= practice
                    && f.stones >= normal
                    && f.high >= upper
                    && (gemLevel == 0 || f.gems[gemLevel] > 0 || f.recycled[gemLevel] > 0);
        }
    }

    Cost costFor(int next, Balance b) {
        int price = price(b, next);
        int use = next == 1 ? Math.clamp(gift, 0, price) : 0;
        return new Cost(use, price - use, next == 10 ? 1 : 0, requiresGem(next) ? next : 0);
    }

    boolean enhance(int level, int cap, Balance b) {
        return level >= 0 && level < cap && cap <= 10 && improve(level + 1, b);
    }

    boolean improve(int next, Balance b) {
        if (next < 1 || next > 10) return false;
        Cost cost = costFor(next, b);
        if (!cost.available(this)) return false;
        if (cost.gemLevel() > 0 && !consume(cost.gemLevel())) return false;
        high -= cost.upper();
        gift -= cost.practice();
        stones -= cost.normal();
        return true;
    }

    static int cap(java.util.Map<String, Double> stats) {
        return Math.clamp(stats.getOrDefault("forge_cap", 3.0).intValue(), 1, 10);
    }

    static boolean requiresGem(int next) {
        return next == 5 || next == 8 || next == 10;
    }

    static int price(Balance b, int i) {
        return Math.max(1, b.integer("forge.price.s" + i, PRICES[i]));
    }

    static int normal(Balance b, int i) {
        return Math.max(0, b.integer("forge.normal.s" + i, NORMAL[i]));
    }

    static int upper(Balance b, int i) {
        return Math.max(0, b.integer("forge.upper.s" + i, UPPER[i]));
    }

    static int pure(Balance b, int i) {
        return Math.max(0, b.integer("forge.pure.s" + i, PURE[i]));
    }

    // Proposed defaults for servers retaining a customized balance file.
    private static final int[] FEES = {
        0, 5, 10, 15, 25, 45, 80, 150, 350, 600, 1000, 1600, 2500, 4000, 6000, 0
    };
    private static final int[] PRICES = {0, 3, 5, 10, 20, 35, 50, 75, 100, 150, 200};
    private static final int[] NORMAL = {0, 0, 0, 0, 3, 5, 9, 16, 32, 60, 120, 250, 0, 0, 0, 0};
    private static final int[] UPPER = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 3, 10, 25, 70, 250};
    private static final int[] PURE = {0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 1, 3, 9, 32};
}
