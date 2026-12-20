package wiki.creeper.harbor.social.gather;

final class GatherRules {
    private GatherRules() {}

    static int duration(int ticks) {
        return Math.clamp(ticks, 2, 1200);
    }

    static int duration(int ticks, double saved) {
        return duration(duration(ticks) - (int) Math.round(Math.clamp(saved, 0, 1200)));
    }

    static boolean extraVegetable(Kind kind, int roll, int percent) {
        return kind == Kind.GRASS && roll < Math.clamp(percent, 0, 100);
    }

    static final java.util.List<String> VEGETABLES =
            wiki.creeper.harbor.core.api.GatheringDrops.VEGETABLES;

    static int timerFrame(int elapsed, int duration) {
        return Math.clamp((elapsed * 36 + duration - 1) / duration, 0, 36);
    }

    static boolean allowed(Kind kind, boolean hasRake, boolean lowTide) {
        return hasRake && (kind != Kind.FLAT || lowTide);
    }

    enum Kind {
        GRASS("potato", "brown_mushroom", "herb"),
        LEAF("berry", "berry", "herb"),
        DIVE("seaweed", "abalone", "urchin"),
        FLAT("clam", "clam", "octopus");
        final String primary;
        final String secondary;
        final String rare;

        Kind(String primary, String secondary, String rare) {
            this.primary = primary;
            this.secondary = secondary;
            this.rare = rare;
        }

        String roll(int roll, int rarePercent) {
            if (roll < rarePercent) return rare;
            return roll < rarePercent + (100 - rarePercent) / 3 ? secondary : primary;
        }
    }

    static String target(String reward) {
        return wiki.creeper.harbor.core.api.GatheringDrops.target(reward);
    }

    static boolean together(long elapsed, double distanceSquared) {
        return elapsed >= 0 && elapsed <= 10000 && distanceSquared <= 25;
    }

    static boolean site(int x, int y, int z, int spacing) {
        int hash = x * 73428767 ^ z * 912931 ^ y * 19349663;
        hash ^= hash >>> 16;
        return Math.floorMod(hash, spacing) == 0;
    }
}
