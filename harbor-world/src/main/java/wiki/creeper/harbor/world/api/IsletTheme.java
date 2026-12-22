package wiki.creeper.harbor.world.api;

/**
 * Exclusive gather, fishing and terrain identifiers, also used by the recipe reachability check.
 */
public enum IsletTheme {
    PALM("coconut", "fiber", "tropical", "OCHRE_FROGLIGHT"),
    REEF("coral", "shell", "glass", "PINK_GLAZED_TERRACOTTA"),
    FUNGUS("cap", "spore", "puffer", "SHROOMLIGHT"),
    PIRATE("key", "coin", "chest", "RAW_GOLD_BLOCK"),
    MOON("moonstone", "herb", "ray", "PEARLESCENT_FROGLIGHT"),
    VOLCANO("basalt", "ember", "eel", "RAW_COPPER_BLOCK"),
    RUINS("tablet", "relic", "ancient", "CHISELED_TUFF"),
    MIRAGE("star", "dust", "whale", "SEA_LANTERN");
    public final String first, second, catchId, node;

    IsletTheme(String first, String second, String catchId, String node) {
        this.first = first;
        this.second = second;
        this.catchId = catchId;
        this.node = node;
    }

    public String key() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }
}
