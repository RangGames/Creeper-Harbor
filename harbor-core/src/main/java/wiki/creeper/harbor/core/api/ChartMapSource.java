package wiki.creeper.harbor.core.api;

import java.util.UUID;
import org.bukkit.map.MapView;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;

/** Local chart rendering supplied by World. All calls are on the main thread. */
public interface ChartMapSource {
    /** Reattach the live renderer even when the incoming map number happens to match. */
    @Nullable MapView localView(RegionId region);

    /** Player-specific 128x128 RGB pixels, including fog but no live cursors. */
    int @Nullable [] picture(UUID player, RegionId region);
}
