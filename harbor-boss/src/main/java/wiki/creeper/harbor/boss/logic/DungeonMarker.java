package wiki.creeper.harbor.boss.logic;

import java.util.Locale;
import java.util.Optional;
import wiki.creeper.harbor.common.model.Keyed;

/**
 * Room feature marker: a DATA structure block inside a dungeon room structure whose metadata is
 * {@code <kind> [argument]} (proposed format, the same in generated rooms and rooms built in game).
 * The plugin reads the markers when it places the room and replaces them with water (gates and
 * glyphs with their blocks).
 *
 * <ul>
 *   <li>{@code spawn [yaw]}: room entry point and respawn point (yaw default -90 = facing +X)
 *   <li>{@code air}: air pocket, oxygen refills within the pocket radius
 *   <li>{@code gate}: one gate block of the exit doorway, opened when the room is cleared
 *   <li>{@code goal}: explore objective target
 *   <li>{@code glyph <n>}: glyph block n of the glyph puzzle
 *   <li>{@code ring <n>}: center of ring n of the ring course (passed in ascending order)
 *   <li>{@code mob <type>}: mob spawn point (guardian · drowned · pufferfish · elder_guardian)
 *   <li>{@code elite <type>}: elite spawn point
 *   <li>{@code chest [facing]}: treasure chest (north · south · east · west, default west)
 * </ul>
 *
 * @param index number argument (glyph, ring), 0 if none
 * @param arg text argument (mob type, facing, yaw), empty if none
 */
public record DungeonMarker(Kind kind, int index, String arg) {

    public enum Kind implements Keyed {
        SPAWN,
        AIR,
        GATE,
        GOAL,
        GLYPH,
        RING,
        MOB,
        ELITE,
        CHEST,
        /** Boss room: arena center on the deck, at the water surface (proposed). */
        ARENA;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** Mob types a marker may spawn. */
    public enum MobType implements Keyed {
        GUARDIAN,
        ELDER_GUARDIAN,
        DROWNED,
        PUFFERFISH;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** Parses marker metadata; empty for text that is not a dungeon marker. */
    public static Optional<DungeonMarker> parse(String metadata) {
        String[] parts = metadata.trim().toLowerCase(Locale.ROOT).split("\\s+", -1);
        if (parts.length == 0 || parts[0].isEmpty()) {
            return Optional.empty();
        }
        Optional<Kind> kind = Keyed.fromKey(Kind.class, parts[0]);
        if (kind.isEmpty()) {
            return Optional.empty();
        }
        String arg = parts.length > 1 ? parts[1] : "";
        return switch (kind.get()) {
            case GLYPH, RING -> {
                try {
                    int n = Integer.parseInt(arg);
                    yield n >= 1
                            ? Optional.of(new DungeonMarker(kind.get(), n, ""))
                            : Optional.empty();
                } catch (NumberFormatException e) {
                    yield Optional.empty();
                }
            }
            case MOB, ELITE ->
                    Keyed.fromKey(MobType.class, arg)
                            .map(t -> new DungeonMarker(kind.get(), 0, t.key()));
            default -> Optional.of(new DungeonMarker(kind.get(), 0, arg));
        };
    }

    /** Mob type of a mob or elite marker. */
    public MobType mobType() {
        return Keyed.fromKey(MobType.class, arg).orElse(MobType.GUARDIAN);
    }

    /** Metadata text for this marker (generator). */
    public String metadata() {
        return switch (kind) {
            case GLYPH, RING -> kind.key() + " " + index;
            default -> arg.isEmpty() ? kind.key() : kind.key() + " " + arg;
        };
    }
}
