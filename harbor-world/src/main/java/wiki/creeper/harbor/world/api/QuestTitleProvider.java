package wiki.creeper.harbor.world.api;

import java.util.Optional;
import wiki.creeper.harbor.common.id.QuestId;

/** Optional quest title lookup for region entry hints. */
@FunctionalInterface
public interface QuestTitleProvider {
    Optional<String> title(QuestId id);
}
