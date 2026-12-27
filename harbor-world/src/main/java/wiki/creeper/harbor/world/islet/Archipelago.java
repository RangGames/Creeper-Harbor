package wiki.creeper.harbor.world.islet;

import java.time.*;
import java.util.*;
import java.util.concurrent.ThreadLocalRandom;
import java.util.function.Consumer;
import org.bukkit.*;
import org.bukkit.entity.*;
import org.bukkit.event.*;
import org.bukkit.event.world.ChunkLoadEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.IsletTheme;
import wiki.creeper.harbor.world.api.ShipService;

/**
 * Single owner, four independently expiring slots. Reserve before raising and retire after undo.
 */
final class Archipelago implements Listener {
    private record Sea(
            String id, int left, int right, int north, int south, List<IsletTheme> kinds) {}

    private static final List<Sea> SEAS =
            List.of(
                    new Sea(
                            "harbor",
                            -25,
                            25,
                            12,
                            29,
                            List.of(
                                    IsletTheme.PALM,
                                    IsletTheme.PALM,
                                    IsletTheme.REEF,
                                    IsletTheme.PIRATE)),
                    new Sea(
                            "swamp",
                            36,
                            85,
                            -74,
                            -38,
                            List.of(
                                    IsletTheme.FUNGUS,
                                    IsletTheme.FUNGUS,
                                    IsletTheme.PIRATE,
                                    IsletTheme.MOON)),
                    new Sea(
                            "coral_isles",
                            -38,
                            38,
                            112,
                            158,
                            List.of(
                                    IsletTheme.REEF,
                                    IsletTheme.PIRATE,
                                    IsletTheme.MOON,
                                    IsletTheme.RUINS)),
                    new Sea(
                            "frost_fjord",
                            -22,
                            26,
                            -188,
                            -124,
                            List.of(IsletTheme.MOON, IsletTheme.RUINS)),
                    new Sea(
                            "ash_trench",
                            -200,
                            -137,
                            19,
                            31,
                            List.of(IsletTheme.VOLCANO, IsletTheme.VOLCANO, IsletTheme.RUINS)));

    private static final String DEEP_CYCLE = "islet/deep_cycle";

    // Keep the two volcano entries for every ruins entry in the ash biome.
    static int deepArea(int cycle) {
        return switch (Math.floorMod(cycle, 3)) {
            case 0 -> 4;
            case 1 -> 3;
            default -> 2;
        };
    }

    static IsletTheme ashTheme(int cycle) {
        return Math.floorMod(cycle, 9) == 6 ? IsletTheme.RUINS : IsletTheme.VOLCANO;
    }

    private int deepCycle;

    private static final class Slot {
        final int index;
        @Nullable Island island;
        @Nullable IslandPlan plan;
        boolean busy, live, retiring;
        long next;
        int failures;
        int target = -1;

        Slot(int index) {
            this.index = index;
        }

        String key() {
            return "islet/slot" + index;
        }
    }

    private final Slot[] slots = {new Slot(0), new Slot(1), new Slot(2), new Slot(3)};
    private final WorldKit kit;
    private final IslandTerrain terrain;
    private final ShipService ships;
    private final Consumer<Island> evacuate;
    private final Consumer<Island> announce;
    private boolean restored;

    Archipelago(
            WorldKit kit, ShipService ships, Consumer<Island> evacuate, Consumer<Island> announce) {
        this.kit = kit;
        this.ships = ships;
        this.evacuate = evacuate;
        this.announce = announce;
        terrain = new IslandTerrain(kit);
    }

    List<Island> active() {
        List<Island> out = new ArrayList<>();
        long now = System.currentTimeMillis();
        for (Slot s : slots)
            if (s.live && !s.retiring && s.island != null && s.island.end() > now)
                out.add(s.island);
        return out;
    }

    boolean current(Island a) {
        Slot s = slots[a.slot()];
        return s.live
                && !s.retiring
                && s.island != null
                && s.island.seed() == a.seed()
                && a.end() > System.currentTimeMillis();
    }

    boolean protects(Location at) {
        var w = at.getWorld();
        if (w == null || at.getBlockY() < 27 || at.getBlockY() > 42) return false;
        for (Slot s : slots) {
            var a = s.island;
            if (a != null
                    && a.world().equals(w.getUID())
                    && Math.abs(at.getBlockX() - a.x()) <= 14
                    && Math.abs(at.getBlockZ() - a.z()) <= 14) return true;
        }
        return false;
    }

    IslandPlan plan(Island a) {
        return Objects.requireNonNull(slots[a.slot()].plan);
    }

    enum Inspection {
        MATCH,
        CHANGED,
        LOADING,
        EXPIRED
    }

    void verify(Island a, Consumer<Inspection> report) {
        inspect(a, 2, report);
    }

    private void inspect(Island a, int retries, Consumer<Inspection> report) {
        World w = kit.bukkitWorld("harbor_main");
        if (w == null || !current(a)) {
            report.accept(Inspection.EXPIRED);
            return;
        }
        terrain.load(
                w,
                a,
                chunks -> {
                    if (!current(a)) {
                        report.accept(Inspection.EXPIRED);
                        return;
                    }
                    if (chunks.size() != 4 || chunks.stream().anyMatch(c -> !c.isLoaded())) {
                        if (retries > 0) {
                            var _ = kit.tasks().later(5, () -> inspect(a, retries - 1, report));
                        } else report.accept(Inspection.LOADING);
                        return;
                    }
                    var plan = plan(a);
                    boolean matches =
                            plan.nodes.size() == 8
                                    && chunks.stream()
                                            .allMatch(
                                                    c -> Objects.equals(terrain.owner(c), a.seed()))
                                    && plan.blocks.entrySet().stream()
                                            .allMatch(
                                                    e ->
                                                            IslandTerrain.block(w, a, e.getKey())
                                                                    .getType()
                                                                    .name()
                                                                    .equals(e.getValue()));
                    report.accept(matches ? Inspection.MATCH : Inspection.CHANGED);
                });
    }

    void tick() {
        var w = kit.bukkitWorld("harbor_main");
        if (w == null || kit.index().regions().isEmpty()) return;
        long now = System.currentTimeMillis();
        if (!restored) {
            deepCycle =
                    kit.api()
                            .flags()
                            .serverValue(DEEP_CYCLE)
                            .filter(v -> v.matches("[0-8]"))
                            .map(Integer::parseInt)
                            .orElse(0);
            for (var s : slots) {
                s.next =
                        now
                                + switch (s.index) {
                                    case 2 -> 300000;
                                    case 3 -> 900000;
                                    default -> 0;
                                };
                kit.api()
                        .flags()
                        .serverValue(s.key())
                        .ifPresent(
                                raw -> {
                                    var a = Island.decode(raw);
                                    if (a.slot() != s.index || !a.world().equals(w.getUID())) {
                                        kit.log()
                                                .error(
                                                        "Refusing to change island slot {} after world identity change",
                                                        s.index);
                                        s.next = Long.MAX_VALUE;
                                        return;
                                    }
                                    s.island = a;
                                    s.next = 0;
                                });
            }
            restored = true;
            for (var chunk : w.getLoadedChunks()) checkOrphan(chunk);
        }
        for (var s : slots) {
            if (s.busy || now < s.next) continue;
            boolean enabled = kit.balance().b().bool("islet.enabled", true);
            var a = s.island;
            if (a == null) {
                if (enabled) search(s, w, now);
                continue;
            }
            if (!w.getUID().equals(a.world())) continue;
            if (!enabled || a.end() <= now || s.retiring) {
                retire(w, s, a);
                continue;
            }
            if (!s.live) {
                s.busy = true;
                terrain.load(
                        w,
                        a,
                        chunks -> {
                            if (chunks.size() != 4) {
                                retry(s);
                                return;
                            }
                            build(w, s, a, chunks, true);
                        });
            }
        }
    }

    @EventHandler
    public void chunk(ChunkLoadEvent e) {
        if (restored && !e.isNewChunk() && e.getWorld().equals(kit.bukkitWorld("harbor_main")))
            checkOrphan(e.getChunk());
    }

    private void checkOrphan(Chunk c) {
        var owner = terrain.owner(c);
        if (owner == null) return;
        for (Slot s : slots) if (s.island != null && s.island.seed() == owner.longValue()) return;
        terrain.undo(owner, c);
    }

    private void retry(Slot s) {
        s.next = System.currentTimeMillis() + Math.min(30000L, 1000L * (1 + s.failures / 5));
        s.busy = false;
        if (++s.failures % 40 == 0)
            kit.log().warn("Still waiting for a safe island site or recovery, slot {}", s.index);
    }

    private void search(Slot s, World w, long now) {
        var rnd = ThreadLocalRandom.current();
        boolean special = s.index == 2 && mirageDue(now);
        // Re-test other sites in the same sea before considering a different sea. Otherwise the
        // first warm area wins even when an equally safe remote region has been drawn.
        if (special) s.target = 2;
        else if (s.target < 0 || (s.failures > 0 && s.failures % 12 == 0)) {
            s.target =
                    switch (s.index) {
                        case 0 -> 0;
                        case 1 -> rnd.nextInt(1, 3);
                        case 2 -> rnd.nextInt(5);
                        default -> s.failures < 12 ? deepArea(deepCycle) : rnd.nextInt(2, 5);
                    };
        }
        Sea sea = SEAS.get(s.target);
        IsletTheme kind;
        if (special) kind = IsletTheme.MIRAGE;
        else if (s.index == 3 && s.target == 4) kind = ashTheme(deepCycle);
        else kind = sea.kinds.get(rnd.nextInt(sea.kinds.size()));
        int duration = Math.clamp(kit.balance().b().integer("islet.minutes", 45), 6, 120);
        for (int attempt = 0; attempt < 24; attempt++) {
            int x = rnd.nextInt(sea.left, sea.right + 1) * 16,
                    z = rnd.nextInt(sea.north, sea.south + 1) * 16;
            var a =
                    new Island(
                            s.index,
                            w.getUID(),
                            sea.id,
                            x,
                            z,
                            rnd.nextLong(),
                            now + duration * 60000L,
                            kind,
                            "");
            if (Arrays.stream(slots).anyMatch(t -> t.island != null && t.island.near(x, z, 112)))
                continue;
            var entry = kit.index().at("harbor_main", x, z).orElse(null);
            if (entry == null
                    || !entry.id().equals(a.region())
                    || !IslandTerrain.clearOfLandmarks(a, entry)) continue;
            if (!w.getWorldBorder().isInside(new Location(w, x - 16, 28, z - 16))
                    || !w.getWorldBorder().isInside(new Location(w, x + 16, 28, z + 16))) continue;
            s.busy = true;
            s.island = a;
            terrain.load(
                    w,
                    a,
                    chunks -> {
                        if (!terrain.survey(w, a, chunks, false)) {
                            s.island = null;
                            retry(s);
                            return;
                        }
                        var _ =
                                kit.api()
                                        .flags()
                                        .setServer(s.key(), a.encode(), false)
                                        .whenCompleteAsync(
                                                (v, error) -> {
                                                    if (error != null) {
                                                        kit.log()
                                                                .error(
                                                                        "Island reservation failed",
                                                                        error);
                                                        s.island = null;
                                                        retry(s);
                                                        return;
                                                    }
                                                    build(w, s, a, chunks, false);
                                                },
                                                kit.tasks().main());
                    });
            return;
        }
        retry(s);
    }

    private boolean mirageDue(long now) {
        long day = Math.floorDiv(now + 9 * 3600000L, 86400000L);
        long time = Math.floorMod(now + 9 * 3600000L, 86400000L);
        return time >= 18 * 3600000L
                && !kit.api()
                        .flags()
                        .serverValue("islet/mirage")
                        .orElse("")
                        .equals(String.valueOf(day));
    }

    private void build(World w, Slot s, Island a, List<Chunk> chunks, boolean resume) {
        var plan = new IslandPlan(a.theme(), a.seed());
        terrain.raise(
                w,
                a,
                plan,
                chunks,
                resume,
                ok -> {
                    s.busy = false;
                    if (!ok) {
                        s.failures++;
                        s.retiring = true;
                        return;
                    }
                    s.plan = plan;
                    s.live = true;
                    s.failures = 0;
                    s.target = -1;
                    if (!resume
                            && s.index == 3
                            && SEAS.get(deepArea(deepCycle)).id().equals(a.area())) {
                        deepCycle = (deepCycle + 1) % 9;
                        var _ =
                                kit.api()
                                        .flags()
                                        .setServer(DEEP_CYCLE, String.valueOf(deepCycle), false)
                                        .exceptionally(
                                                error -> {
                                                    kit.log()
                                                            .error(
                                                                    "Island cycle save failed",
                                                                    error);
                                                    return null;
                                                });
                    }
                    if (!resume && a.theme() == IsletTheme.MIRAGE) {
                        var _ =
                                kit.api()
                                        .flags()
                                        .setServer(
                                                "islet/mirage",
                                                String.valueOf(
                                                        Math.floorDiv(
                                                                System.currentTimeMillis()
                                                                        + 9 * 3600000L,
                                                                86400000L)),
                                                false);
                    }
                    kit.log()
                            .info(
                                    "Island {} {} at {},{} ({} blocks, {} sites, resumed={})",
                                    s.index,
                                    a.theme(),
                                    a.x(),
                                    a.z(),
                                    plan.blocks.size(),
                                    plan.nodes.size(),
                                    resume);
                    if (!resume) announce.accept(a);
                });
    }

    boolean discover(Island a, String name) {
        Slot s = slots[a.slot()];
        if (!current(a) || s.island == null || !s.island.finder().isEmpty()) return false;
        var found = a.found(name);
        s.island = found;
        s.busy = true;
        var _ =
                kit.api()
                        .flags()
                        .setServer(s.key(), found.encode(), false)
                        .whenCompleteAsync(
                                (v, error) -> {
                                    s.busy = false;
                                    if (error != null)
                                        kit.log().error("Island finder write failed", error);
                                },
                                kit.tasks().main());
        return true;
    }

    private void retire(World w, Slot s, Island a) {
        s.busy = true;
        s.retiring = true;
        terrain.load(
                w,
                a,
                chunks -> {
                    if (chunks.size() != 4) {
                        retry(s);
                        return;
                    }
                    boolean owned =
                            chunks.stream()
                                    .anyMatch(
                                            chunk ->
                                                    Objects.equals(terrain.owner(chunk), a.seed()));
                    if (owned) {
                        evacuate.accept(a);
                        for (Entity e :
                                w.getNearbyEntities(
                                        new Location(w, a.x(), 30, a.z()), 15, 12, 15)) {
                            if (e instanceof Boat && WorldKit.loc(e).getY() > 29)
                                ships.byEntity(e).ifPresent(ship -> ships.recall(ship.owner()));
                        }
                    }
                    int restoredBlocks = 0;
                    for (Chunk c : chunks) restoredBlocks += terrain.restore(a, c);
                    if (restoredBlocks > 0)
                        kit.log()
                                .info(
                                        "Restored {} island blocks in slot {}",
                                        restoredBlocks,
                                        s.index);
                    var _ =
                            kit.api()
                                    .flags()
                                    .unsetServer(s.key())
                                    .whenCompleteAsync(
                                            (v, error) -> {
                                                if (error != null) {
                                                    kit.log()
                                                            .error(
                                                                    "Island retirement failed",
                                                                    error);
                                                    retry(s);
                                                    return;
                                                }
                                                boolean cooling = s.live && s.index >= 2;
                                                if (!s.live)
                                                    s.next =
                                                            System.currentTimeMillis()
                                                                    + Math.min(
                                                                            60000L,
                                                                            3000L * s.failures);
                                                s.island = null;
                                                s.plan = null;
                                                s.live = false;
                                                s.retiring = false;
                                                s.busy = false;
                                                if (cooling)
                                                    s.next =
                                                            System.currentTimeMillis()
                                                                    + ThreadLocalRandom.current()
                                                                                    .nextInt(1, 16)
                                                                            * 60000L;
                                            },
                                            kit.tasks().main());
                });
    }
}
