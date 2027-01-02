package wiki.creeper.harbor.npc.entity;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/** Coalesce the entity, hand and use events of one click, including the last page of a dialog. */
final class ConversationClicks {
    private static final int PAGE_TICKS = 2;
    private final Map<UUID, Integer> lastClick = new HashMap<>();
    private final Map<UUID, Integer> lastUse = new HashMap<>();

    private final Map<UUID, Integer> lastRejection = new HashMap<>();

    boolean reject(UUID id, int tick) {
        markUse(id, tick);
        lastClick.put(id, tick);
        Integer last = lastRejection.get(id);
        if (last != null && tick - last < 8) return false;
        lastRejection.put(id, tick);
        return true;
    }

    boolean duplicate(UUID id, int tick, int cooldown) {
        Integer last = lastClick.get(id);
        if (last != null && tick - last < cooldown) return true;
        lastClick.put(id, tick);
        return false;
    }

    boolean turn(UUID id, int tick) {
        return !duplicate(id, tick, PAGE_TICKS);
    }

    boolean captureUse(UUID id, int tick, boolean speaking) {
        if (speaking) {
            markUse(id, tick);
            return true;
        }
        Integer previous = lastUse.get(id);
        return previous != null && tick - previous < PAGE_TICKS;
    }

    void markUse(UUID id, int tick) {
        lastUse.put(id, tick);
    }

    void forget(UUID id) {
        lastClick.remove(id);
        lastUse.remove(id);
        lastRejection.remove(id);
    }
}
