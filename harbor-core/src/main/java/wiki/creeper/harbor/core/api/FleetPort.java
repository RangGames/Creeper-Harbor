package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.redis.Channel;

/** World-side travel and refresh hooks. All other fleet actions work without a world. */
public interface FleetPort {
    record PlotChanged(long plotId, boolean drop) {}

    Channel<PlotChanged> CHANGED = new Channel<>("harbor:housing", PlotChanged.class);

    CompletableFuture<Boolean> visit(Player player, UUID owner);

    void refresh(long plot);
}
