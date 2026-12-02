package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.DungeonDef;
import wiki.creeper.harbor.boss.data.DungeonRepository;
import wiki.creeper.harbor.boss.logic.GlyphSequence;

/** One dungeon run (main thread only). */
final class DungeonRun {

    enum State {
        /** Party arrived, countdown before the first room. */
        STARTING,
        RUNNING,
        /** Ended, waiting to send everyone back. */
        ENDING
    }

    /** One member. */
    static final class Member {
        final UUID uuid;
        final DungeonRepository.ReturnPoint back;
        final String entryKey;
        final int entryWeek;
        double oxygen;
        boolean online = true;
        long offlineUntil;
        boolean warned;

        Member(UUID uuid, DungeonRepository.ReturnPoint back, String entryKey, int entryWeek) {
            this.uuid = uuid;
            this.back = back;
            this.entryKey = entryKey;
            this.entryWeek = entryWeek;
        }
    }

    final UUID id;
    final DungeonDef def;
    final int cell;
    final World world;
    final List<DungeonWorld.PlacedRoom> rooms;
    final long seed;
    final SplittableRandom random;
    final UUID leader;
    final long startedAt;
    final Map<UUID, Member> members = new LinkedHashMap<>();

    State state = State.STARTING;
    int countdown;
    int timeLeft;
    int lives;

    /** Room whose objective is active (or was just cleared). */
    int room;

    boolean roomCleared;
    int roomsCleared;

    // Objective state of the active room.
    @Nullable GlyphSequence glyphs;
    final Map<Location, Integer> glyphAt = new HashMap<>();
    boolean showing;
    int showToken;
    int retryIn;
    int ringNext;
    int ringTimer;
    int wave;
    int waveGap;
    final Set<UUID> mobs = new HashSet<>();
    @Nullable UUID elite;
    int addTimer;
    int adds;
    @Nullable Location chest;

    DungeonRun(
            UUID id,
            DungeonDef def,
            int cell,
            World world,
            List<DungeonWorld.PlacedRoom> rooms,
            long seed,
            UUID leader) {
        this.id = id;
        this.def = def;
        this.cell = cell;
        this.world = world;
        this.rooms = List.copyOf(rooms);
        this.seed = seed;
        this.random = new SplittableRandom(seed);
        this.leader = leader;
        this.startedAt = System.currentTimeMillis();
        this.timeLeft = def.timeLimit();
        this.lives = def.lives();
    }

    DungeonWorld.PlacedRoom current() {
        return rooms.get(room);
    }

    boolean lastRoom() {
        return room >= rooms.size() - 1;
    }

    /** Online members that are in the dungeon world. */
    List<Player> players() {
        List<Player> out = new ArrayList<>();
        for (Member m : members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            if (m.online && p != null && p.getWorld().equals(world)) {
                out.add(p);
            }
        }
        return out;
    }

    long elapsedMs() {
        return System.currentTimeMillis() - startedAt;
    }

    /** Clears the per-room objective state (new room). */
    void resetObjective() {
        glyphs = null;
        glyphAt.clear();
        showing = false;
        showToken++;
        retryIn = 0;
        ringNext = 0;
        ringTimer = 0;
        wave = 0;
        waveGap = 0;
        mobs.clear();
        elite = null;
        addTimer = 0;
        adds = 0;
    }
}
