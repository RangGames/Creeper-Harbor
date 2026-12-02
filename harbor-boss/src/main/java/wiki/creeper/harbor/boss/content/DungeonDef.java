package wiki.creeper.harbor.boss.content;

import java.util.List;
import java.util.Optional;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.rig.Vec3;

/**
 * Undersea ruins dungeon definition (dungeons/*.yml, docs 20 10.1 "rooms and puzzles content
 * dungeons/*.yml"; '4. Fishing presentation and boss fights' 3: rooms entered with diving gear,
 * oxygen management, puzzles and ruin fish, daily entry limit). Field names beyond the design are
 * proposed.
 *
 * <p>Each room is a structure file (content/structures/&lt;structure&gt;.nbt) placed side by side
 * along +X in a dungeon cell. Room features (spawn, gates, glyphs, rings, mob spawns, chest, air
 * pockets) come from DATA structure block markers inside the structure, so a room rebuilt in game
 * and saved with a structure block keeps working (see {@code logic/DungeonMarker}).
 *
 * @param world dungeon world on the hosting server (created as an empty world when missing)
 * @param entry where /던전 입장 works (null = anywhere; NPC dialog entry ignores it)
 * @param daily entries per account per game day (Season WeeklyLimitService day key)
 * @param timeLimit seconds for the whole run
 * @param lives shared party lives (a member who would die is pulled back to the room spawn)
 */
public record DungeonDef(
        HarborId id,
        String name,
        RegionId region,
        String world,
        @Nullable Entry entry,
        int partyMin,
        int partyMax,
        int daily,
        int timeLimit,
        int lives,
        List<ItemId> requiredItems,
        List<String> requiredFlags,
        List<Room> rooms,
        Loot loot) {

    public static final String PREFIX = "dungeon/";

    public DungeonDef {
        requiredItems = List.copyOf(requiredItems);
        requiredFlags = List.copyOf(requiredFlags);
        rooms = List.copyOf(rooms);
    }

    /** Entry point in the overworld (proposed). */
    public record Entry(String world, Vec3 at, double radius) {}

    /** Room objective. */
    public enum Objective implements Keyed {
        /** Reach the goal marker. */
        EXPLORE,
        /** Light the glyph markers in the order the mural shows. */
        GLYPHS,
        /** Swim through the ring markers in order within {@code seconds}. */
        RINGS,
        /** Defeat {@code waves} waves of mobs spawned at the mob markers. */
        GUARDIANS,
        /** Defeat the elite (elite marker) while adds keep coming, then open the chest. */
        ELITE,
        /** Open the chest. */
        TREASURE;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }

        /** Whether the room ends with the treasure chest (only allowed as the last room). */
        public boolean endsWithChest() {
            return this == ELITE || this == TREASURE;
        }
    }

    /**
     * One room.
     *
     * @param structure structure path under content/structures/ without .nbt
     * @param seconds ring course time (rings)
     * @param waves mob waves (guardians)
     * @param elite elite settings (elite)
     */
    public record Room(
            String id,
            String name,
            String structure,
            Objective objective,
            int seconds,
            int waves,
            @Nullable Elite elite) {}

    /**
     * Elite fight.
     *
     * @param hp elite max health for one player
     * @param perPlayer health increase per extra member (0.5 = +50%)
     * @param addInterval seconds between add spawns at the mob markers
     * @param maxAdds adds alive at once
     */
    public record Elite(double hp, double perPlayer, int addInterval, int maxAdds) {}

    /** Ruin fish reward (created through Fishing like a boss catch). */
    public record FishDrop(FishId fish, double chance) {}

    /**
     * Clear rewards (all members who are in the run when the chest opens).
     *
     * @param drops item drops (same format as boss loot)
     */
    public record Loot(long goldMin, long goldMax, List<BossDef.Drop> drops, List<FishDrop> fish) {
        public Loot {
            drops = List.copyOf(drops);
            fish = List.copyOf(fish);
        }
    }

    public static final ContentType.Entries<DungeonDef> TYPE =
            new ContentType.Entries<>(
                    "dungeon",
                    List.of("dungeons/*.yml"),
                    PREFIX,
                    DungeonDefParser::parse,
                    DungeonDef::id);

    public Optional<Room> room(int index) {
        return index >= 0 && index < rooms.size()
                ? Optional.of(rooms.get(index))
                : Optional.empty();
    }

    /** Daily entry key for Season WeeklyLimitService (docs 20 10.1 dungeon:&lt;id&gt;:day). */
    public String dayKey(java.time.LocalDate day) {
        return "dungeon:" + id.name() + ":day:" + day;
    }
}
