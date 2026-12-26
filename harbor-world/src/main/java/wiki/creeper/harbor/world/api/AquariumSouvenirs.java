package wiki.creeper.harbor.world.api;

import java.util.function.BooleanSupplier;
import org.bukkit.entity.Player;

/** The aquarium counter sells a subset of housing decor through the regular shop transaction. */
@FunctionalInterface
public interface AquariumSouvenirs {
    /** Main thread. The supplier checks that the counter is still unlocked and in reach. */
    void open(Player player, BooleanSupplier inReach);
}
