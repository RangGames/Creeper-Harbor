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

        boolean expired(long now) {
            return !online && now >= offlineUntil;
        }
    }

    final UUID id;
    final DungeonDef def;
    final int cell;
    final World world;

    /** Rooms placed so far (a branch room is placed when the party chooses it). */
    final List<DungeonWorld.PlacedRoom> rooms;

    /** The run's room plan (one slot per room position). */
    final List<wiki.creeper.harbor.boss.logic.DungeonPlan.Slot> plan;

    /** Affixes of the day the run started. */
    final List<DungeonDef.Affix> affixes;

    /** Sum of the bonus of opened bonus chests (reward multiplier). */
    double bonus;

    /** Bonus chests stay claimable until the final chest is opened. */
    final Map<Location, Double> bonusChests = new HashMap<>();

    /** Branch choice open (the cleared room's gate stays shut until a room is chosen). */
    boolean choosing;

    boolean buildingBranch;

    int chooseLeft;

    /** Boss fight of the current boss room (null when none is on). */
    @Nullable UUID encounter;

    /** Seconds until the room's boss (re)starts after a wipe or a failed start (0 = none). */
    int bossRetry;

    private long rodDeadlineMs;

    boolean waitingForRod() {
        return rodDeadlineMs != 0;
    }

    /** Retrying the boss must not renew the window on every check. Use the same clock as rejoin. */
    int rodWaitSeconds(long now, int graceSeconds) {
        if (!waitingForRod()) {
            rodDeadlineMs = now + 1000L * graceSeconds;
        }
        return (int) Math.ceilDiv(Math.max(0L, rodDeadlineMs - now), 1000L);
    }

    void resetBossWait() {
        rodDeadlineMs = 0;
        bossRetry = 0;
    }

    /** Affix hazards (jellyfish) of the run, outside the room's own mobs. */
    final Set<UUID> hazards = new HashSet<>();

    int hazardTimer;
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

    /** Ring visiting order of this room (ring marker numbers), varied per run. */
    List<Integer> ringOrder = List.of();

    int ringSeconds;

    /** Waves of this room (the room's waves, sometimes one more). */
    int waveTotal;

    /** Elite health scale of this room (varied per run). */
    double eliteScale = 1;

    int wave;
    int waveGap;
    final Set<UUID> mobs = new HashSet<>();

    /** Where each room enemy spawned (put back there if it leaves the room). */
    final Map<UUID, Location> mobHome = new HashMap<>();

    @Nullable UUID elite;
    int addTimer;
    @Nullable Location chest;

    DungeonRun(
            UUID id,
            DungeonDef def,
            int cell,
            World world,
            List<DungeonWorld.PlacedRoom> rooms,
            List<wiki.creeper.harbor.boss.logic.DungeonPlan.Slot> plan,
            List<DungeonDef.Affix> affixes,
            long seed,
            UUID leader) {
        this.id = id;
        this.def = def;
        this.cell = cell;
        this.world = world;
        this.rooms = new ArrayList<>(rooms);
        this.plan = List.copyOf(plan);
        this.affixes = List.copyOf(affixes);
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
        return room >= plan.size() - 1;
    }

    /** Room positions of the whole run. */
    int roomCount() {
        return plan.size();
    }

    boolean affix(String id) {
        return wiki.creeper.harbor.boss.logic.DungeonPlan.has(affixes, id);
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

    /** Soldiers that are alive now, not how many have spawned over the entire fight. */
    int livingAdds() {
        UUID boss = elite;
        return mobs.size() - (boss != null && mobs.contains(boss) ? 1 : 0);
    }

    /** A single shared claim, even when somebody stayed behind in a previous room. */
    @Nullable Double claimBonus(Location at) {
        Double amount = bonusChests.remove(at);
        if (amount != null) {
            bonus += amount;
            if (at.equals(chest)) {
                chest = null;
            }
        }
        return amount;
    }

    /** Invalidate delayed flashes before the cell can be reused. */
    void cancelGlyphs() {
        glyphs = null;
        glyphAt.clear();
        showing = false;
        showToken++;
        retryIn = 0;
    }

    /** Nobody saw the rest of the pattern. Replay only the unpressed suffix on return. */
    void replayGlyphs() {
        if (glyphs != null && !roomCleared) {
            showToken++;
            showing = false;
            retryIn = 2;
        }
    }

    /** Clears the per-room objective state (new room). */
    void resetObjective() {
        cancelGlyphs();
        chest = null;
        resetBossWait();
        ringNext = 0;
        ringTimer = 0;
        ringOrder = List.of();
        ringSeconds = 0;
        waveTotal = 0;
        eliteScale = 1;
        wave = 0;
        waveGap = 0;
        mobs.clear();
        mobHome.clear();
        elite = null;
        addTimer = 0;
    }
}
