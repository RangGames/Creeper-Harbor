package wiki.creeper.harbor.core.api;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.plugin.Plugin;

/**
 * Who owns a player's music channel (proposed): a module that plays its own music (Boss theme)
 * holds it, and World region music steps aside while any enabled holder remains. Transient (not
 * saved). Main thread only.
 */
public final class MusicHold {

    private static final Map<UUID, Set<Plugin>> HOLDS = new HashMap<>();

    private MusicHold() {}

    public static void hold(Plugin owner, UUID player) {
        HOLDS.computeIfAbsent(player, u -> new HashSet<>()).add(owner);
    }

    public static void release(Plugin owner, UUID player) {
        Set<Plugin> owners = HOLDS.get(player);
        if (owners != null && owners.remove(owner) && owners.isEmpty()) {
            HOLDS.remove(player);
        }
    }

    /** Whether an enabled plugin holds the player's music channel. */
    public static boolean held(UUID player) {
        Set<Plugin> owners = HOLDS.get(player);
        if (owners == null) {
            return false;
        }
        owners.removeIf(p -> !p.isEnabled());
        if (owners.isEmpty()) {
            HOLDS.remove(player);
            return false;
        }
        return true;
    }
}
