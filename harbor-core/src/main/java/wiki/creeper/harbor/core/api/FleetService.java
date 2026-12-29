package wiki.creeper.harbor.core.api;

import java.util.UUID;
import org.jspecify.annotations.Nullable;

/** Report actual activities on the server that owns them, including instanced boss clears. */
public interface FleetService {
    /** A selected input channel, never evidence of current membership. */
    String CHAT_FLAG = "chat/fleet";

    record Catch(String species, String label, double cm, boolean legendary) {
        public Catch(String species, String label, double cm) {
            this(species, label, cm, false);
        }
    }

    default void entered(UUID player, String region) {}

    void earn(UUID player, String task, int amount, @Nullable Catch fish);

    default void earn(UUID player, String task, int amount) {
        earn(player, task, amount, null);
    }
}
