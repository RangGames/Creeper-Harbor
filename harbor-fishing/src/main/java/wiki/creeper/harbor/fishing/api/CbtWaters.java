package wiki.creeper.harbor.fishing.api;

import java.util.Set;
import wiki.creeper.harbor.common.id.RegionId;

/** Playable waters during season 1, independent of level, visits and the preview week. */
public final class CbtWaters {
    private CbtWaters() {}

    private static final Set<String> CLOSED = Set.of("frost_fjord", "ash_trench", "void_sea");

    public static boolean beta(int season) {
        return season == 1;
    }

    public static boolean closed(int season, RegionId region) {
        return closed(season, region.id().name());
    }

    public static boolean closed(int season, String region) {
        return beta(season) && CLOSED.contains(region);
    }
}
