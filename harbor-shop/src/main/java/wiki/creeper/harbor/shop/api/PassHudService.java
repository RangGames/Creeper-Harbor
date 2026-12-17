package wiki.creeper.harbor.shop.api;

import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;

/** Compact current pass progress for online players, on the main thread. */
public interface PassHudService {
    Optional<Component> line(UUID player);
}
