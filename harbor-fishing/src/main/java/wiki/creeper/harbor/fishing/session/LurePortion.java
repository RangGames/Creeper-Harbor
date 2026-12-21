package wiki.creeper.harbor.fishing.session;

/** A legacy stack holds one front lure and zero or more unused spares. */
record LurePortion(int spares, int left, int maximum) {
    static LurePortion of(int amount, int remaining, int maximum) {
        return new LurePortion(amount - 1, Math.clamp(remaining, 1, maximum), maximum);
    }

    boolean needsSpace() {
        return spend().needsSplit();
    }

    LurePortion spend() {
        return new LurePortion(spares, left - 1, maximum);
    }

    boolean needsSplit() {
        return spares > 0 && left > 0 && left < maximum;
    }

    static boolean prefer(int candidate, int current) {
        return candidate > 0 && candidate < current;
    }
}
