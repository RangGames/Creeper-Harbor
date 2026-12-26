package wiki.creeper.harbor.quest.bridge;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.api.ChartService;

/** Isolated so the optional World API is not linked on the lobby. */
public final class AchievementCharts {
    private AchievementCharts() {}

    public static Map<HarborId, Integer> percentages(UUID player) {
        ChartService charts = Bukkit.getServicesManager().load(ChartService.class);
        Map<HarborId, Integer> result = new HashMap<>();
        if (charts != null)
            charts.progress(player)
                    .forEach(
                            (region, chart) -> {
                                if (chart.total() > 0)
                                    result.put(
                                            region.id(),
                                            Math.clamp(
                                                    100L * chart.visited() / chart.total(),
                                                    0,
                                                    100));
                            });
        return result;
    }
}
