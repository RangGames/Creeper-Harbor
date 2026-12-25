package wiki.creeper.harbor.core.api;

import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import org.jspecify.annotations.Nullable;

/** A single durable flag. Packet handlers read only immutable snapshots, never Bukkit state. */
public record SoundPreferences(int muted) {
    public static final String FLAG = "settings/sound";
    public static final int ALL = 1;
    public static final int SHIP = 2;
    public static final int RECORD = 4;
    public static final int NPC = 8;
    private static final int MASK = ALL | SHIP | RECORD | NPC;
    public static final SoundPreferences DEFAULT = new SoundPreferences(0);
    private static final ConcurrentMap<UUID, SoundPreferences> ACTIVE = new ConcurrentHashMap<>();

    public static SoundPreferences read(@Nullable String value) {
        if (value == null) return DEFAULT;
        try {
            int bits = Integer.parseInt(value);
            return bits >= 0 && bits <= MASK ? new SoundPreferences(bits) : DEFAULT;
        } catch (NumberFormatException ignored) {
            return DEFAULT;
        }
    }

    public static SoundPreferences current(UUID player) {
        return ACTIVE.getOrDefault(player, DEFAULT);
    }

    public static void update(UUID player, SoundPreferences next) {
        if (next.muted == 0) ACTIVE.remove(player);
        else ACTIVE.put(player, next);
    }

    public boolean selected(int bit) {
        return (muted & bit) == 0;
    }

    public int displayMuted() {
        return selected(ALL) ? muted : MASK;
    }

    public boolean audible(int bit) {
        return selected(ALL) && selected(bit);
    }

    public SoundPreferences toggle(int bit) {
        return new SoundPreferences(muted ^ bit);
    }

    public boolean accepts(String key) {
        if (!selected(ALL)) return false;
        if (key.startsWith("harbor:ship.") || key.startsWith("minecraft:entity.boat."))
            return selected(SHIP);
        return !key.equals("harbor:catch.new_record") || selected(RECORD);
    }
}
