package wiki.creeper.harbor.core.api;

import java.util.List;
import java.util.UUID;
import org.bukkit.entity.Player;

/** Optional social actions on the departure board, on the main thread. */
public interface CompanionService {
    List<String> actions();

    List<String> choices(UUID viewer, String text);

    void command(Player player, String line);
}
