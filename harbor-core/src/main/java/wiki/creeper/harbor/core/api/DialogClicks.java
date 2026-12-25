package wiki.creeper.harbor.core.api;

import java.util.Collections;
import java.util.Set;
import java.util.WeakHashMap;
import org.bukkit.event.player.PlayerInteractEvent;

/**
 * Main thread only. A custom tool may need a pre-cancelled air click, or another module may have
 * denied vanilla use but still expect quest credit. Only suppress the exact event the conversation
 * consumed. Weak keys do not retain players after event dispatch.
 */
public final class DialogClicks {
    private static final Set<PlayerInteractEvent> CLAIMED =
            Collections.newSetFromMap(new WeakHashMap<>());

    private DialogClicks() {}

    public static void consume(PlayerInteractEvent event) {
        event.setCancelled(true);
        CLAIMED.add(event);
    }

    public static boolean consumed(PlayerInteractEvent event) {
        return CLAIMED.contains(event);
    }
}
