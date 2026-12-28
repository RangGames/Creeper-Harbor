package wiki.creeper.harbor.collection.aquarium;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.collection.content.AquariumRules;
import wiki.creeper.harbor.collection.content.Box;
import wiki.creeper.harbor.collection.content.Point;
import wiki.creeper.harbor.collection.data.CollectionRepository.SpeciesRow;
import wiki.creeper.harbor.collection.service.Locs;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.rig.FishRigs;
import wiki.creeper.harbor.common.rig.RigDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.core.api.RigOptions;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Harbor aquarium tank display (docs 20 4.4 "tank display" · "tank structures"). Runs only on the
 * main server (the server that has aquarium.yml display.world).
 *
 * <ul>
 *   <li>Each donated species gets one Core rig swimming in a tank. Rigs are hidden by default and
 *       visible only to players inside the aquarium view box.
 *   <li>visible_max rigs are shown at once; any more rotate every rotate_minutes ({@link
 *       TankLayout}).
 *   <li>Tanks with no viewer within lod_radius skip swim movement (animation LOD is Core
 *       rig.lod_distance).
 *   <li>A structure template is placed per stage. On startup and on stage-up, checks whether it
 *       matches the current stage and places it if not (idempotent). Players inside the area are
 *       moved to the entrance just before placing. Structure files are read on a virtual thread;
 *       placement happens on the main thread.
 * </ul>
 */
public final class AquariumTanks {

    private static final int TICK = 5;
    private static final double MARGIN = 0.3;

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final Map<FishId, Swimmer> swimmers = new LinkedHashMap<>();
    private final Map<String, TextDisplay> labels = new HashMap<>();
    private final Set<UUID> viewers = new HashSet<>();
    private List<SpeciesRow> species = List.of();
    private int stage;
    private long rotation;
    private long ticks;
    private final AquariumStructures structures;
    private final org.bukkit.plugin.Plugin plugin =
            org.bukkit.plugin.java.JavaPlugin.getProvidingPlugin(AquariumTanks.class);
    private boolean ready;
    private boolean rotating;
    private int expected;
    private final Map<String, TankWater> water = new HashMap<>();

    private @Nullable BukkitTask task;

    /** One swimming rig. */
    private static final class Swimmer {
        final RigInstance rig;
        final AquariumRules.Tank tank;
        final double clearance;
        long nextMove;

        Swimmer(RigInstance rig, AquariumRules.Tank tank, double clearance) {
            this.clearance = clearance;
            this.rig = rig;
            this.tank = tank;
        }
    }

    public AquariumTanks(HarborApi api, Tasks tasks, Logger log) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.structures = new AquariumStructures(tasks, log);
    }

    private AquariumRules.Display display() {
        return api.content().snapshot().single(AquariumRules.TYPE).display();
    }

    private @Nullable World world() {
        AquariumRules.Display d = display();
        return d.enabled() ? Bukkit.getWorld(d.world()) : null;
    }

    public void start() {
        task = tasks.timer(20, TICK, this::tick);
    }

    public void stop() {
        BukkitTask t = task;
        if (t != null) {
            t.cancel();
        }
        reload();
    }

    /** Only a completed authoritative progress read may request a structure. */
    public void update(List<SpeciesRow> newSpecies, int newStage) {
        boolean changed = !ready || stage != newStage || !species.equals(newSpecies);
        species = List.copyOf(newSpecies);
        stage = newStage;
        ready = true;
        World world = world();
        if (world == null) {
            clear();
            structures.invalidate();
            return;
        }
        structures.ensure(world, api.content().snapshot().single(AquariumRules.TYPE), stage);
        if (changed && !viewers.isEmpty()) relayout();
    }

    public void reload() {
        ready = false;
        structures.invalidate();
        clear();
    }

    // ------------------------------------------------------------------ layout

    private void relayout() {
        World world = world();
        if (world == null) {
            return;
        }
        AquariumRules.Display d = display();
        if (viewers.isEmpty()) return;
        List<AquariumRules.Tank> open = d.openTanks(stage);
        water.clear();
        for (var t : open) {
            water.put(
                    t.id(),
                    new TankWater(
                            t.box(),
                            (x, y, z) ->
                                    world.isChunkLoaded(x >> 4, z >> 4)
                                            && TankWater.swimmable(
                                                    world.getBlockAt(x, y, z).getType())));
        }
        Set<FishId> deep = new HashSet<>();
        List<FishId> ids = new ArrayList<>();
        for (SpeciesRow row : species) {
            if (rigFor(row.fish(), d).isEmpty()) continue;
            ids.add(row.fish());
            api.content()
                    .snapshot()
                    .get(FishDef.TYPE, row.fish().id())
                    .filter(f -> d.deepRegions().contains(f.region()))
                    .ifPresent(f -> deep.add(f.id()));
        }
        Map<FishId, String> layout = TankLayout.assign(ids, open, deep, d.visibleMax(), rotation);
        expected = layout.size();
        rotating = expected > 0 && ids.size() > expected;
        // Remove species that are gone or whose tank changed
        swimmers.entrySet()
                .removeIf(
                        e -> {
                            String tank = layout.get(e.getKey());
                            if (tank == null
                                    || !tank.equals(e.getValue().tank.id())
                                    || !e.getValue().rig.isValid()) {
                                e.getValue().rig.remove();
                                return true;
                            }
                            return false;
                        });
        Map<String, AquariumRules.Tank> tanks = new HashMap<>();
        open.forEach(t -> tanks.put(t.id(), t));
        List<Player> watching = watching(world);
        for (Map.Entry<FishId, String> e : layout.entrySet()) {
            if (swimmers.containsKey(e.getKey())) {
                continue;
            }
            AquariumRules.Tank tank = tanks.get(e.getValue());
            Optional<RigId> rig = rigFor(e.getKey(), d);
            if (tank == null || rig.isEmpty()) {
                continue;
            }
            double scale = tankScale(e.getKey(), rig.get(), tank);
            double margin =
                    api.rigs()
                            .definition(rig.get())
                            .map(def -> Math.max(MARGIN, def.length() * def.scale() * scale * 0.51))
                            .orElse(MARGIN);
            Point p = waypoint(tank, margin, null);
            if (p == null) continue;
            Location at = new Location(world, p.x(), p.y(), p.z(), random() * 360f, 0);
            if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                continue;
            }
            try {
                RigInstance instance =
                        api.rigs()
                                .spawn(
                                        rig.get(),
                                        at,
                                        RigOptions.privateTo(List.<Player>of())
                                                .withAnimation("swim")
                                                .withPhase(-1)
                                                .withScale(scale));
                instance.setViewers(watching);
                swimmers.put(e.getKey(), new Swimmer(instance, tank, margin));
            } catch (IllegalArgumentException ex) {
                log.warn("수조 리그를 띄우지 못했습니다: {} {}", rig.get(), String.valueOf(ex.getMessage()));
            }
        }
        layout.keySet().retainAll(swimmers.keySet());
        drawLabels(world, open, layout);
    }

    /**
     * Draws the species rig at the species size (middle of size_cm), shrunk so it does not exceed
     * half the tank width (resource pack species models are larger than life size). 1 if the rig
     * has no body length.
     */
    private double tankScale(FishId fish, RigId rig, AquariumRules.Tank tank) {
        Optional<RigDef> def = api.rigs().definition(rig);
        if (def.isEmpty() || def.get().length() <= 0) {
            return 1.0;
        }
        Box box = tank.box();
        double room = Math.min(box.maxX() + 1 - box.minX(), box.maxZ() + 1 - box.minZ()) / 2;
        double length =
                api.content()
                        .snapshot()
                        .get(FishDef.TYPE, fish.id())
                        .map(FishRigs::naturalLength)
                        .orElse(def.get().length() * def.get().scale());
        return FishRigs.fitScale(def.get(), room > 0 ? Math.min(length, room) : length);
    }

    /**
     * Species rig rig/fish/&lt;model name&gt; (FishRigs; species ID name if absent) → otherwise
     * fallback_rig.
     */
    private Optional<RigId> rigFor(FishId fish, AquariumRules.Display d) {
        Optional<FishDef> def = api.content().snapshot().get(FishDef.TYPE, fish.id());
        if (def.isPresent()) {
            RigId own = FishRigs.rigOf(def.get());
            if (api.rigs().ids().contains(own)) {
                return Optional.of(own);
            }
        }
        RigId byId = new RigId(new HarborId(fish.id().namespace(), "rig/fish/" + fish.id().name()));
        if (api.rigs().ids().contains(byId)) {
            return Optional.of(byId);
        }
        RigId fallback = d.fallbackRig();
        return fallback != null && api.rigs().ids().contains(fallback)
                ? Optional.of(fallback)
                : Optional.empty();
    }

    /**
     * Tank name tag: species in the tank and their first donor (a species donated for the first
     * time has the donor's name engraved on the tag).
     */
    private void drawLabels(
            World world, List<AquariumRules.Tank> open, Map<FishId, String> layout) {
        labels.values().forEach(TextDisplay::remove);
        labels.clear();
        Map<FishId, SpeciesRow> rows = new HashMap<>();
        species.forEach(r -> rows.put(r.fish(), r));
        for (AquariumRules.Tank tank : open) {
            List<Component> lines = new ArrayList<>();
            String key = "collection.aquarium.tanks." + tank.id();
            lines.add(
                    api.messages().has(key)
                            ? api.messages().get(key)
                            : api.messages().get("display_fallback.tank"));
            layout.forEach(
                    (fish, tankId) -> {
                        SpeciesRow row = rows.get(fish);
                        if (!tankId.equals(tank.id()) || row == null) {
                            return;
                        }
                        String name =
                                api.content()
                                        .snapshot()
                                        .get(FishDef.TYPE, fish.id())
                                        .map(FishDef::name)
                                        .orElseGet(
                                                () ->
                                                        api.messages()
                                                                .plainText(
                                                                        "display_fallback.fish"));
                        lines.add(
                                api.messages()
                                        .get(
                                                "collection.aquarium.tank_line",
                                                Placeholder.unparsed("name", name),
                                                Placeholder.unparsed("donor", row.donor())));
                    });
            Point label = tank.label();
            Box box = tank.box();
            Location at =
                    label != null
                            ? new Location(world, label.x(), label.y(), label.z())
                            : new Location(world, box.centerX(), box.maxY() + 2.4, box.centerZ());
            if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                continue;
            }
            Component text =
                    Component.join(net.kyori.adventure.text.JoinConfiguration.newlines(), lines);
            TextDisplay display =
                    world.spawn(
                            at,
                            TextDisplay.class,
                            e -> {
                                e.setPersistent(false);
                                e.setVisibleByDefault(false);
                                // Fit all eleven lines between the top of the front glass and the
                                // ceiling.
                                e.setBillboard(Display.Billboard.VERTICAL);
                                e.setLineWidth(340);
                                var transform = e.getTransformation();
                                transform.getScale().mul(0.75f);
                                e.setTransformation(transform);
                                e.text(text);
                            });
            for (Player viewer : watching(world)) viewer.showEntity(plugin, display);
            labels.put(tank.id(), display);
        }
    }

    private void clear() {
        swimmers.values().forEach(s -> s.rig.remove());
        swimmers.clear();
        labels.values().forEach(TextDisplay::remove);
        labels.clear();
        water.clear();
        viewers.clear();
        rotating = false;
        expected = 0;
    }

    // ------------------------------------------------------------------ periodic task

    private void tick() {
        if (!ready) return;
        World world = world();
        if (world == null) {
            if (!viewers.isEmpty()) clear();
            structures.invalidate();
            return;
        }
        ticks += TICK;
        AquariumRules.Display d = display();
        long turn = ticks / (d.rotateMinutes() * 60L * 20L);
        boolean rotate = turn != rotation && rotating;
        rotation = turn;
        if (ticks % 600 < TICK) {
            structures.ensure(world, api.content().snapshot().single(AquariumRules.TYPE), stage);
        }
        if (ticks % 20 < TICK) {
            boolean hadViewers = !viewers.isEmpty();
            updateViewers(world);
            if (viewers.isEmpty()) return;
            boolean repair =
                    ticks % 200 < TICK
                            && (swimmers.size() != expected
                                    || labels.size() != d.openTanks(stage).size()
                                    || swimmers.values().stream().anyMatch(s -> !s.rig.isValid())
                                    || labels.values().stream()
                                            .anyMatch(label -> !label.isValid()));
            if (!hadViewers || rotate || repair) relayout();
        }
        if (viewers.isEmpty()) return;
        List<Player> watching = watching(world);
        for (Swimmer s : swimmers.values()) {
            if (!s.rig.isValid() || ticks < s.nextMove || !near(watching, s.tank, d.lodRadius())) {
                continue;
            }
            swim(s, world, d.swimSpeed());
        }
    }

    private @Nullable Point waypoint(AquariumRules.Tank tank, double radius, @Nullable Point from) {
        TankWater map = water.get(tank.id());
        if (map == null) return null;
        for (int attempt = 0; attempt < 16; attempt++) {
            Point p = tank.box().lerp(random(), random(), random(), radius);
            if (map.clear(from == null ? p : from, p, radius)) return p;
        }
        return null;
    }

    private void swim(Swimmer s, World world, double speed) {
        Location from = s.rig.location();
        Point p = waypoint(s.tank, s.clearance, new Point(from.getX(), from.getY(), from.getZ()));
        if (p == null) {
            s.nextMove = ticks + 20;
            return;
        }
        double dx = p.x() - from.getX();
        double dy = p.y() - from.getY();
        double dz = p.z() - from.getZ();
        double dist = Math.sqrt(dx * dx + dy * dy + dz * dz);
        int moveTicks = (int) Math.clamp(dist / Math.max(0.01, speed), 10, 59);
        float yaw = (float) Math.toDegrees(Math.atan2(-dx, dz));
        float pitch = (float) -Math.toDegrees(Math.atan2(dy, Math.max(1e-3, Math.hypot(dx, dz))));
        s.rig.setHeading(yaw, Math.clamp(pitch, -30f, 30f));
        s.rig.moveTo(new Location(world, p.x(), p.y(), p.z(), yaw, 0), moveTicks);
        s.nextMove = ticks + moveTicks + ThreadLocalRandom.current().nextInt(0, 20);
    }

    /** Viewers: players inside the view box. Shown on entry, hidden on exit. */
    private void updateViewers(World world) {
        List<Player> now = watching(world);
        Set<UUID> ids = new HashSet<>();
        now.forEach(p -> ids.add(p.getUniqueId()));
        if (ids.equals(viewers)) {
            return;
        }
        if (ids.isEmpty()) {
            clear();
            return;
        }
        for (UUID id : viewers) {
            Player leaving = Bukkit.getPlayer(id);
            if (!ids.contains(id) && leaving != null)
                labels.values().forEach(label -> leaving.hideEntity(plugin, label));
        }
        for (Player p : now) {
            if (!viewers.contains(p.getUniqueId()))
                labels.values().forEach(label -> p.showEntity(plugin, label));
        }
        viewers.clear();
        viewers.addAll(ids);
        for (Swimmer s : swimmers.values()) {
            s.rig.setViewers(now);
        }
    }

    private List<Player> watching(World world) {
        Box view = display().view();
        List<Player> result = new ArrayList<>();
        for (Player p : world.getPlayers()) {
            Location l = Locs.of(p);
            if (view.isEmpty() || view.contains(l.getX(), l.getY(), l.getZ())) {
                result.add(p);
            }
        }
        return result;
    }

    private static boolean near(List<Player> players, AquariumRules.Tank tank, double radius) {
        Box b = tank.box();
        double r2 = radius * radius;
        for (Player p : players) {
            Location l = Locs.of(p);
            double dx = l.getX() - b.centerX();
            double dy = l.getY() - b.centerY();
            double dz = l.getZ() - b.centerZ();
            if (dx * dx + dy * dy + dz * dz <= r2) {
                return true;
            }
        }
        return false;
    }

    private static float random() {
        return ThreadLocalRandom.current().nextFloat();
    }
}
