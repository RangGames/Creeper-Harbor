package wiki.creeper.harbor.quest.service;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.QuestId;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.npc.api.ResidentVisibility;
import wiki.creeper.harbor.quest.api.QuestState;
import wiki.creeper.harbor.quest.content.Objective;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestData;
import wiki.creeper.harbor.quest.data.QuestEntry;
import wiki.creeper.harbor.quest.logic.Matchers;
import wiki.creeper.harbor.quest.logic.QuestMachine;

/**
 * Tracking UI and location checks (docs 20 6.4):
 *
 * <ul>
 *   <li>Progress action bar "Harbor Mackerel 3/10" (batched to once per second per player)
 *   <li>Direction and distance to the current objective of the tracked quest (action bar, every 2
 *       seconds; the direction is an arrow picture above the text, see {@link WaypointArrow}). The
 *       locator bar waypoint for the same target is {@link QuestLocator}
 *   <li>visit objectives: without World region entry events, a regions.yml polygon check once per
 *       10 ticks on moves that change block coordinates, only for players with an active visit
 *       objective
 *   <li>Region entry → chronicle recap (D9)
 * </ul>
 */
public final class Tracker implements wiki.creeper.harbor.npc.api.ResidentGuide {
    private final Map<UUID, NpcId> residents = new HashMap<>();

    @Override
    public boolean following(Player player, NpcId npc) {
        return npc.equals(residents.get(player.getUniqueId()));
    }

    @Override
    public void toggle(Player player, NpcId npc) {
        UUID id = player.getUniqueId();
        if (residents.remove(id, npc)) {
            lastWaypoint.remove(id);
            locator.hide(player);
            engine.api.messages().send(player, "resident.guide.off");
            return;
        }
        var guide = guides.get(id);
        if (guides.fighting(id) || (guide != null && guide.marker != null)) {
            engine.api.messages().send(player, "resident.guide.busy");
            return;
        }
        var dest = engine.deps.npcs().location(npc).orElse(null);
        if (dest == null || !player.getWorld().equals(dest.getWorld())) {
            engine.api.messages().send(player, "resident.guide.away");
            return;
        }
        if (!ResidentVisibility.allowed(engine.api, id, dest)) {
            engine.api.messages().send(player, "resident.guide.unvisited");
            return;
        }
        if (atResident(player, dest)) {
            engine.api.messages().send(player, "resident.guide.here");
            return;
        }
        residents.put(id, npc);
        lastWaypoint.remove(id);
        engine.api
                .messages()
                .send(
                        player,
                        "resident.guide.start",
                        Placeholder.component("npc", engine.deps.npcs().displayName(player, npc)),
                        Placeholder.unparsed("x", Integer.toString(dest.getBlockX())),
                        Placeholder.unparsed("y", Integer.toString(dest.getBlockY())),
                        Placeholder.unparsed("z", Integer.toString(dest.getBlockZ())));
    }

    private boolean atResident(Player player, Location dest) {
        double near = engine.balance().number("quest.tracker.waypoint_arrive_m", 3.0);
        return java.util.Objects.requireNonNull(player.getLocation()).distanceSquared(dest)
                <= near * near;
    }

    private Optional<TrackedTarget> residentTarget(Player player, UUID id) {
        NpcId npc = residents.get(id);
        if (npc == null) return Optional.empty();
        var dest = engine.deps.npcs().location(npc).orElse(null);
        if (dest == null
                || !player.getWorld().equals(dest.getWorld())
                || !ResidentVisibility.allowed(engine.api, id, dest)
                || atResident(player, dest)) {
            residents.remove(id);
            lastWaypoint.remove(id);
            return Optional.empty();
        }
        var guide = guides.get(id);
        if (guides.fighting(id) || (guide != null && guide.marker != null)) return Optional.empty();
        return Optional.of(
                new TrackedTarget(dest, engine.deps.npcs().displayName(player, npc), false, false));
    }

    private record Pos(String world, int x, int y, int z) {}

    private record ProgressBar(QuestId quest, Component text, ActivityFeed.Entry notice) {}

    private final QuestEngine engine;
    final Map<UUID, QuestId> offers = new HashMap<>();
    final TrackerBar trackerBar;
    final QuestLocator locator;
    final VoyageGuides guides = new VoyageGuides();
    private final Map<UUID, ProgressBar> pendingBar = new HashMap<>();
    private final Map<UUID, Pos> lastPos = new HashMap<>();
    private final Map<UUID, HarborId> lastRegion = new HashMap<>();

    /**
     * Last direction hint sent and its time (sent again only when it changed or is about to
     * disappear).
     */
    private final Map<UUID, Component> lastWaypoint = new HashMap<>();

    private final Map<UUID, Long> lastWaypointAt = new HashMap<>();

    Tracker(QuestEngine engine) {
        this.engine = engine;
        this.trackerBar = new TrackerBar(engine);
        this.locator = new QuestLocator(engine, this);
    }

    /** Drop the previous frame immediately when resuming between periodic refreshes. */
    void hideGuidedTracking(Player player) {
        UUID id = player.getUniqueId();
        ProgressBar pending = pendingBar.get(id);
        if (pending != null && guides.covers(id, pending.quest())) pendingBar.remove(id);
        QuestId tracked = engine.data(id).tracked();
        if (tracked != null && guides.covers(id, tracked)) {
            trackerBar.forget(id);
            locator.hide(player);
            lastWaypoint.remove(id);
        }
    }

    void forget(UUID uuid) {
        residents.remove(uuid);
        offers.remove(uuid);
        pendingBar.remove(uuid);
        lastPos.remove(uuid);
        lastRegion.remove(uuid);
        lastWaypoint.remove(uuid);
        lastWaypointAt.remove(uuid);
    }

    /** When an objective progresses (action bar batched per second). */
    void progressed(Player player, QuestDef def, Objective o, int value) {
        UUID id = player.getUniqueId();
        if (guides.covers(id, def.id())) return;
        Component text =
                engine.api
                        .messages()
                        .get(
                                "quest.actionbar.progress",
                                Placeholder.unparsed("quest", def.name()),
                                Placeholder.unparsed(
                                        "objective", engine.objectiveText(player, def, o)),
                                Placeholder.unparsed("value", String.valueOf(value)),
                                Placeholder.unparsed("count", String.valueOf(o.count())));
        pendingBar.put(
                id,
                new ProgressBar(
                        def.id(),
                        text,
                        new ActivityFeed.Entry("진행", def.name(), value, 0, 0, 0, o.count())));
    }

    /** Every 20 ticks: the batched progress action bar. */
    void flushBars() {
        for (Map.Entry<UUID, ProgressBar> e : Map.copyOf(pendingBar).entrySet()) {
            if (guides.fighting(e.getKey()) || guides.covers(e.getKey(), e.getValue().quest())) {
                pendingBar.remove(e.getKey());
                continue;
            }
            Player player = Bukkit.getPlayer(e.getKey());
            if (player != null
                    && (engine.deps.cutscenes().isPlaying(player)
                            || engine.deps.dialogs().session(player).isPresent())) {
                continue; // Do not cover speech or cutscene lines.
            }
            pendingBar.remove(e.getKey());
            if (player != null && !ActivityFeed.offer(player, e.getValue().notice())) {
                // Short NPC replies have no session but keep refreshing the action bar.
                engine.api
                        .ui()
                        .ambientActionBar(player, e.getValue().text(), Duration.ofSeconds(1));
            }
        }
    }

    /**
     * Every balance.yml quest.tracker.waypoint_refresh_ticks: direction to the tracked objective.
     * Sent only when the arrow or distance changed or the action bar is about to disappear. Skipped
     * without covering it while fishing, in a cutscene, or while another action bar is showing.
     */
    void showWaypoints() {
        if (engine.isViewOnly() && residents.isEmpty() && offers.isEmpty()) return;
        if (!engine.balance().bool("quest.tracker.waypoint_actionbar", true)) {
            return;
        }
        Duration quiet =
                Duration.ofMillis(
                        Math.round(
                                engine.balance().number("quest.tracker.waypoint_quiet_s", 3.0)
                                        * 1000));
        long keepMillis =
                Math.round(engine.balance().number("quest.tracker.waypoint_keep_s", 1.5) * 1000);
        long now = System.currentTimeMillis();
        for (HarborPlayer hp : engine.api.players().online()) {
            UUID uuid = hp.uuid();
            // The tutorial draws its own live direction on both Lobby and Play.
            var guide = guides.get(uuid);
            if (guide != null && guide.marker != null) {
                lastWaypoint.remove(uuid);
                continue;
            }
            Player player = Bukkit.getPlayer(uuid);
            if (player == null
                    || guides.fighting(uuid)
                    || engine.deps.fishing().isFishing(uuid)
                    || engine.deps.cutscenes().isPlaying(player)) {
                lastWaypoint.remove(uuid);
                continue;
            }
            Optional<Component> bar = waypoint(player, hp);
            if (bar.isEmpty()) {
                lastWaypoint.remove(uuid);
                continue;
            }
            Component c = bar.get();
            boolean changed = !c.equals(lastWaypoint.get(uuid));
            if (!changed && now - lastWaypointAt.getOrDefault(uuid, 0L) < keepMillis) {
                continue;
            }
            if (engine.api.ui().ambientActionBar(player, c, quiet)) {
                lastWaypoint.put(uuid, c);
                lastWaypointAt.put(uuid, now);
            } else {
                lastWaypoint.remove(uuid);
            }
        }
    }

    /**
     * Where the tracked quest points now: the turn-in NPC when READY, otherwise the first current
     * objective's waypoint, talk/deliver NPC or point. Same world as the player only.
     *
     * @param ready can be turned in
     * @param main main story quest
     */
    record TrackedTarget(Location at, Component label, boolean ready, boolean main) {}

    Optional<TrackedTarget> target(Player player, HarborPlayer hp) {
        var resident = residentTarget(player, hp.uuid());
        if (resident.isPresent()) return resident;
        QuestData data = hp.get(QuestEngine.COMPONENT);
        QuestId offer = offers.get(hp.uuid());
        if (offer != null && !guides.fighting(hp.uuid())) {
            var def = engine.def(offer).orElse(null);
            if (def != null
                    && engine.runsHere(def)
                    && engine.avail(hp, def).state() == QuestState.AVAILABLE) {
                var npc = def.startNpc();
                if (npc != null) {
                    var dest = engine.deps.npcs().location(npc).orElse(null);
                    if (dest != null && player.getWorld().equals(dest.getWorld()))
                        return Optional.of(
                                new TrackedTarget(
                                        dest,
                                        engine.deps.npcs().displayName(player, npc),
                                        false,
                                        def.main()));
                }
            }
            offers.remove(hp.uuid());
        }
        if (engine.isViewOnly()) return Optional.empty();
        var tracked = data.tracked();
        if (tracked == null || guides.fighting(hp.uuid()) || guides.covers(hp.uuid(), tracked)) {
            return Optional.empty();
        }
        return target(player, data, tracked);
    }

    Optional<TrackedTarget> target(Player player, QuestData data, QuestId tracked) {
        QuestEntry e = data.entries().get(tracked);
        Optional<QuestDef> def = engine.def(tracked);
        if (e == null
                || def.isEmpty()
                || !e.state().open()
                || !engine.inCurrentCycle(def.get(), e)) {
            return Optional.empty();
        }
        Location target = null;
        Component label;
        boolean ready = e.state() == QuestState.READY;
        if (ready && engine.visibleState(player, def.get(), e.state()) != QuestState.READY)
            return Optional.empty();
        if (ready) {
            Optional<NpcId> npc = def.get().turnInNpc();
            if (npc.isEmpty()) {
                return Optional.empty();
            }
            target = engine.deps.npcs().location(npc.get()).orElse(null);
            label = engine.deps.npcs().displayName(player, npc.get());
        } else {
            List<Objective> current = QuestMachine.current(def.get(), e.progress());
            if (current.isEmpty()) {
                return Optional.empty();
            }
            Objective o = current.getFirst();
            label = ClickHints.decorate(Component.text(engine.objectiveText(player, def.get(), o)));
            target = location(player, def.get(), o);
        }
        if (target == null
                || target.getWorld() == null
                || !target.getWorld().equals(player.getWorld())) {
            return Optional.empty();
        }
        return Optional.of(new TrackedTarget(target, label, ready, def.get().main()));
    }

    private Optional<Component> waypoint(Player player, HarborPlayer hp) {
        Optional<TrackedTarget> tracked = target(player, hp);
        if (tracked.isEmpty()) {
            return Optional.empty();
        }
        return Optional.of(directionHint(player, tracked.get().at(), tracked.get().label()));
    }

    Component directionHint(Player player, Location target, Component label) {
        Location at = java.util.Objects.requireNonNull(player.getLocation());
        double dx = target.getX() - at.getX();
        double dz = target.getZ() - at.getZ();
        double dy = target.getY() - at.getY();
        double distance = Math.sqrt(dx * dx + dz * dz);
        double rel = relativeAngle(dx, dz, at.getYaw());
        double near = engine.balance().number("quest.tracker.waypoint_arrive_m", 3.0);
        double vertical = engine.balance().number("quest.tracker.waypoint_vertical_m", 4.0);
        boolean arrived = distance <= near;
        Component height =
                Math.abs(dy) < vertical
                        ? Component.empty()
                        : engine.api
                                .messages()
                                .get(
                                        dy > 0
                                                ? "quest.actionbar.waypoint_up"
                                                : "quest.actionbar.waypoint_down",
                                        Placeholder.unparsed(
                                                "height",
                                                String.valueOf(Math.round(Math.abs(dy)))));
        Component text =
                engine.api
                        .messages()
                        .get(
                                "quest.actionbar.waypoint",
                                Placeholder.component("height", height),
                                waypointLabel(label),
                                Placeholder.unparsed(
                                        "distance", String.valueOf(Math.round(distance))));
        if (ItemModels.enabled(engine.balance())) {
            // the arrow picture above the text; nothing once arrived
            return arrived ? text : WaypointArrow.above(text, direction(rel));
        }
        Component arrow =
                engine.api
                        .messages()
                        .get(
                                "quest.actionbar.waypoint_arrow",
                                Placeholder.unparsed("arrow", arrived ? HERE : arrow(rel)));
        return Component.text().append(arrow).append(text).build();
    }

    // A plain placeholder leaves private-use mouse glyphs without their font.
    static TagResolver waypointLabel(Component label) {
        return Placeholder.component("target", label);
    }

    private static final String HERE = "●";

    /**
     * Angle of the objective relative to the facing direction (-180~180, positive = right).
     * Minecraft yaw is clockwise with 0 = +Z (south), 90 = -X (west).
     */
    static double relativeAngle(double dx, double dz, double yaw) {
        double bearing = Math.toDegrees(Math.atan2(-dx, dz));
        return ((bearing - yaw) % 360 + 540) % 360 - 180;
    }

    /** -180~180 degrees → 8-direction arrow (text, used while the resource pack is off). */
    static String arrow(double relative) {
        String[] arrows = {"↑", "↗", "→", "↘", "↓", "↙", "←", "↖"};
        return arrows[direction(relative)];
    }

    /** -180~180 degrees → one of 8 directions, clockwise from 0 = ahead. */
    static int direction(double relative) {
        return (int) Math.floorMod(Math.round(relative / 45.0), 8L);
    }

    @Nullable Location location(Player player, QuestDef def, Objective o) {
        Objective.Waypoint wp = o.waypoint();
        if (wp != null) {
            NpcId npc = wp.npc();
            if (npc != null) {
                return engine.deps.npcs().location(npc).orElse(null);
            }
            String worldId = wp.world();
            World world = worldId == null ? player.getWorld() : world(worldId);
            return world == null ? null : blockCenter(world, wp.x(), wp.y(), wp.z());
        }
        if (o.type().equals("talk") || o.type().equals("deliver")) {
            return QuestEngine.npcOf(def, o)
                    .flatMap(n -> engine.deps.npcs().location(n))
                    .orElse(null);
        }
        var p = o.target().point();
        if (p != null) {
            String worldId = p.world();
            World world = worldId == null ? player.getWorld() : world(worldId);
            return world == null ? null : blockCenter(world, p.x(), p.y(), p.z());
        }
        return null;
    }

    /**
     * Integer coordinates in content are block corners, so point at the block center (decimal
     * coordinates are kept as is).
     */
    private static Location blockCenter(World world, double x, double y, double z) {
        return new Location(world, center(x), y, center(z));
    }

    private static double center(double v) {
        return v == Math.rint(v) ? v + 0.5 : v;
    }

    /** Every 10 ticks: region and point checks only for players whose block coordinates changed. */
    void pollPositions() {
        for (HarborPlayer hp : engine.api.players().online()) {
            Player player = Bukkit.getPlayer(hp.uuid());
            if (player == null) {
                continue;
            }
            Location at = java.util.Objects.requireNonNull(player.getLocation());
            World world = at.getWorld();
            if (world == null) {
                continue;
            }
            String worldId = worldId(world);
            Pos pos = new Pos(worldId, at.getBlockX(), at.getBlockY(), at.getBlockZ());
            if (pos.equals(lastPos.get(hp.uuid()))) {
                continue;
            }
            lastPos.put(hp.uuid(), pos);
            HarborId region = regionAt(worldId, at.getX(), at.getZ());
            HarborId before = lastRegion.get(hp.uuid());
            if (region == null) {
                lastRegion.remove(hp.uuid());
            } else {
                lastRegion.put(hp.uuid(), region);
            }
            engine.chronicle()
                    .onMove(
                            player,
                            hp,
                            region,
                            at.getX(),
                            at.getZ(),
                            region != null && !region.equals(before));
            List<?> visits = engine.index(hp).get("visit");
            if ((visits != null && !visits.isEmpty()) || engine.achievementWants("visit")) {
                engine.progress(
                        player,
                        "visit",
                        o ->
                                Matchers.matchesVisit(
                                        o, region, worldId, at.getX(), at.getY(), at.getZ()),
                        1,
                        false);
            }
        }
    }

    /**
     * Region of a location (regions.yml bounds, balance.yml world_alias, same rules as Fishing).
     */
    @Nullable HarborId regionAt(String worldId, double x, double z) {
        for (RegionDef r : engine.snapshot().all(RegionDef.TYPE).values()) {
            if (r.world().equals(worldId) && r.contains(x, z)) {
                return r.id().id();
            }
        }
        return null;
    }

    String worldId(World world) {
        return engine.balance().string("world_alias." + world.getName()).orElse(world.getName());
    }

    @Nullable World world(String contentWorld) {
        World direct = Bukkit.getWorld(contentWorld);
        if (direct != null) {
            return direct;
        }
        var balance = engine.balance();
        for (String alias : balance.keys("world_alias")) {
            if (balance.string("world_alias." + alias).orElse("").equals(contentWorld)) {
                return Bukkit.getWorld(alias);
            }
        }
        return null;
    }
}
