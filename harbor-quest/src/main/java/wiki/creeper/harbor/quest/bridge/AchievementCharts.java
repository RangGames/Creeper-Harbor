package wiki.creeper.harbor.quest.bridge;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.api.ChartService;
import wiki.creeper.harbor.world.api.TreasureHistory;

/** Isolated so the optional World API is not linked on the lobby. */
public final class AchievementCharts {
    private AchievementCharts() {}

    public static void treasure(UUID player, BiConsumer<Integer, Integer> restore) {
        var history = Bukkit.getServicesManager().load(TreasureHistory.class);
        if (history == null) return;
        var totals = history.atLogin(player);
        restore.accept(totals.digs(), totals.barrels());
    }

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
