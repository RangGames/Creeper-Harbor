package wiki.creeper.harbor.world.chart;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.bossbar.BossBar;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;
import wiki.creeper.harbor.world.sea.SeaEventManager;
import wiki.creeper.harbor.world.ship.ShipManager;

/**
 * Session-only guidance. RegionManager and ChartManager remain authoritative for arrivals and
 * rewards.
 */
public final class VoyageGuide implements Listener {
    private final WorldKit kit;
    private final RegionManager regions;
    private final ChartManager charts;
    private final ShipManager ships;
    private final SeaEventManager events;
    private final Map<UUID, Trip> trips = new HashMap<>();

    private static final class Trip {
        final Player player;
        final WorldIndex.Entry region;
        final boolean survey;
        final boolean pier;
        Component label;
        boolean waypoint;
        long expires;
        java.util.function.BooleanSupplier schoolValid = () -> true;
        boolean school;
        final BitSet skipped = new BitSet();
        final BossBar bar =
                BossBar.bossBar(Component.empty(), 0, BossBar.Color.BLUE, BossBar.Overlay.PROGRESS);
        Course target;
        final double initial;
        double last;
        double speed;
        long sampled = System.nanoTime();

        Trip(
                Player player,
                WorldIndex.Entry region,
                boolean survey,
                boolean pier,
                Course target,
                Location at) {
            this.player = player;
            this.region = region;
            label = Component.text(region.def().name());
            this.survey = survey;
            this.pier = pier;
            this.target = target;
            initial = Math.max(1, target.distance(at.getX(), at.getZ()));
            last = initial;
        }
    }

    public VoyageGuide(
            WorldKit kit,
            RegionManager regions,
            ChartManager charts,
            ShipManager ships,
            SeaEventManager events) {
        this.kit = kit;
        this.regions = regions;
        this.charts = charts;
        this.ships = ships;
        this.events = events;
        var _ = kit.tasks().timer(10, 10, this::tick);
    }

    public List<Component> lore(Player player, WorldIndex.Entry region, boolean visited) {
        var lines = new ArrayList<Component>();
        var messages = kit.api().messages();
        if (visited) lines.add(messages.get("world.sail.map"));
        var at = WorldKit.loc(player);
        if (!kit.worldId(at).equals(region.def().world())) {
            lines.add(messages.get("world.sail.other"));
            return lines;
        }
        var status = regions.unlockStatus(player, region.id());
        if (!status.allowed()) lines.add(messages.get("world.sail.locked"));
        else {
            var trip = trips.get(player.getUniqueId());
            var active =
                    trip != null && !trip.survey && !trip.waypoint && trip.region.equals(region)
                            ? trip.target
                            : null;
            var course = active != null ? active : destination(player, region, at);
            var visible = Course.visibleTarget(visited, course, active);
            if (visible != null) lines.add(coordinates(visible));
            if (course != null)
                lines.add(
                        messages.get(
                                "world.sail.route",
                                Placeholder.unparsed(
                                        "distance",
                                        String.valueOf(
                                                Math.round(
                                                        course.distance(at.getX(), at.getZ()))))));
            else lines.add(messages.get("world.sail.here"));
        }
        for (var event : events.active(region.id())) {
            lines.add(
                    new wiki.creeper.harbor.world.sea.SeaGuide(kit)
                            .line("live", event.name(), event.region(), event.endsAt()));
        }
        return lines;
    }

    private Component coordinates(Course course) {
        return kit.api()
                .messages()
                .get(
                        "world.atlas.approx",
                        Placeholder.unparsed("x", Integer.toString((int) Math.floor(course.x()))),
                        Placeholder.unparsed("z", Integer.toString((int) Math.floor(course.z()))));
    }

    private @Nullable Course destination(Player player, WorldIndex.Entry region, Location at) {
        var pier = region.ext().dock(RegionExt.DockKind.PIER);
        if (pier.isPresent()) {
            var point = pier.get().at();
            return new Course(point.x(), point.z(), -1);
        }
        if (inRegion(player, region)) return null;
        return nearest(region, null, new BitSet(), at);
    }

    private boolean inRegion(Player p, WorldIndex.Entry region) {
        return regions.current(p.getUniqueId()).filter(region.id()::equals).isPresent();
    }

    private @Nullable Course nearest(
            WorldIndex.Entry region, @Nullable ChartBits bits, BitSet skipped, Location at) {
        return Course.nearest(
                region.mask(), charts.terrain(region.id()), bits, skipped, at.getX(), at.getZ());
    }

    public void home(Player p) {
        var world = kit.worldId(WorldKit.loc(p));
        kit.index().regions().stream()
                .filter(
                        r ->
                                world.equals(r.def().world())
                                        && r.ext().dock(RegionExt.DockKind.PIER).isPresent())
                .findFirst()
                .ifPresentOrElse(r -> start(p, r.id()), () -> kit.send(p, "world.sail.no_pier"));
    }

    public void start(Player p, @Nullable RegionId id) {
        var region = id == null ? null : kit.index().get(id).orElse(null);
        if (region == null) {
            kit.send(p, "world.sail.unknown");
            return;
        }
        var at = WorldKit.loc(p);
        if (!kit.worldId(at).equals(region.def().world())) {
            kit.send(p, "world.sail.other");
            return;
        }
        var status = regions.unlockStatus(p, region.id());
        if (!status.allowed()) {
            regions.showRequirements(p, region, status);
            return;
        }
        var target = destination(p, region, at);
        if (target == null) {
            if (inRegion(p, region)) survey(p);
            else kit.send(p, "world.sail.empty");
            return;
        }
        begin(new Trip(p, region, false, target.cell() < 0, target, at));
    }

    public void waypoint(
            Player p, WorldIndex.Entry region, RegionExt.Point point, Component label) {
        waypoint(p, region, point, label, 0);
    }

    public void waypoint(
            Player p,
            WorldIndex.Entry region,
            RegionExt.Point point,
            Component label,
            long expires) {
        Trip trip =
                new Trip(
                        p,
                        region,
                        false,
                        true,
                        new Course(point.x(), point.z(), -1),
                        WorldKit.loc(p));
        trip.label = label;
        trip.waypoint = true;
        trip.expires = expires;
        begin(trip);
    }

    public void school(
            Player player,
            WorldIndex.Entry region,
            wiki.creeper.harbor.world.api.FishingSpot spot,
            Component label,
            wiki.creeper.harbor.world.spot.SpotManager spots) {
        waypoint(player, region, new RegionExt.Point(spot.x(), spot.y(), spot.z(), 0), label);
        Trip t = trips.get(player.getUniqueId());
        if (t != null) {
            t.school = true;
            t.schoolValid =
                    () ->
                            java.time.Instant.now().isBefore(spot.movesAt())
                                    && spots.spots(region.id()).contains(spot);
        }
    }

    public void survey(Player p) {
        var region = regions.currentEntry(p.getUniqueId()).orElse(null);
        if (region == null) {
            kit.send(p, "world.sail.outside");
            return;
        }
        var at = WorldKit.loc(p);
        var bits = charts.bits(p.getUniqueId(), region);
        var target = nearest(region, bits, new BitSet(), at);
        if (target == null) {
            kit.send(p, "world.sail.empty");
            return;
        }
        begin(new Trip(p, region, true, false, target, at));
    }

    private void begin(Trip trip) {
        var p = trip.player;
        clear(p);
        trips.put(p.getUniqueId(), trip);
        p.showBossBar(trip.bar);
        kit.send(
                p,
                trip.survey ? "world.sail.survey" : "world.sail.begin",
                Placeholder.component("name", trip.label));
        if (!trip.survey && !trip.waypoint) p.sendMessage(coordinates(trip.target));
        update(trip);
    }

    public void skip(Player p) {
        var trip = trips.get(p.getUniqueId());
        if (trip == null || !trip.survey) {
            kit.send(p, "world.sail.no_survey");
            return;
        }
        trip.skipped.set(trip.target.cell());
        advance(trip, charts.bits(p.getUniqueId(), trip.region), WorldKit.loc(p));
    }

    private boolean advance(Trip t, ChartBits bits, Location at) {
        var next = nearest(t.region, bits, t.skipped, at);
        if (next == null) {
            clear(t.player);
            kit.send(t.player, "world.sail.empty");
            return false;
        }
        t.target = next;
        return true;
    }

    private void tick() {
        if (trips.isEmpty()) return;
        for (var t : List.copyOf(trips.values())) update(t);
    }

    private void update(Trip t) {
        var p = t.player;
        var at = WorldKit.loc(p);
        if (!p.isOnline()
                || !t.region.equals(kit.index().get(t.region.id()).orElse(null))
                || !kit.worldId(at).equals(t.region.def().world())) {
            clear(p);
            return;
        }
        if (!t.schoolValid.getAsBoolean()) {
            clear(p);
            kit.send(p, "sea_guide.moved");
            return;
        }
        if (t.expires > 0 && System.currentTimeMillis() >= t.expires) {
            clear(p);
            kit.send(p, "islet.gone");
            return;
        }
        var bits = charts.bits(p.getUniqueId(), t.region);
        if (t.survey && bits.has(t.target.cell())) {
            kit.journey(p, "survey");
            if (!advance(t, bits, at)) return;
        }
        double distance = t.target.distance(at.getX(), at.getZ());
        if (!t.survey
                && inRegion(p, t.region)
                && (!t.pier
                        || distance
                                <= (t.expires > 0
                                        ? 10
                                        : t.school
                                                ? kit.balance().spotRadius()
                                                : t.waypoint ? ships.trade().radius() : 24))) {
            clear(p);
            kit.send(p, "world.sail.arrived", Placeholder.component("name", t.label));
            return;
        }
        var vehicle = p.getVehicle();
        float yaw = vehicle == null ? at.getYaw() : WorldKit.loc(vehicle).getYaw();
        var msg = kit.api().messages();
        var line =
                msg.get(
                        t.expires > 0 ? "islet.heading" : "world.sail.heading",
                        Placeholder.unparsed(
                                "minutes",
                                Long.toString(
                                        Math.max(
                                                1,
                                                (t.expires - System.currentTimeMillis() + 59999)
                                                        / 60000))),
                        Placeholder.component("name", t.label),
                        Placeholder.unparsed("arrow", t.target.arrow(at.getX(), at.getZ(), yaw)),
                        Placeholder.unparsed("distance", String.valueOf(Math.round(distance))));
        double progress = 1 - distance / t.initial;
        if (t.survey) {
            progress = bits.ratio(t.region.mask());
            int goal = t.region.mask().total();
            for (int step = 1; step <= kit.balance().chartSteps(); step++) {
                double threshold = kit.balance().chartStep(step);
                if (threshold > progress) {
                    goal = (int) Math.ceil(threshold * t.region.mask().total());
                    break;
                }
            }
            line =
                    line.append(
                            msg.get(
                                    "world.sail.progress",
                                    Placeholder.unparsed(
                                            "left", String.valueOf(goal - bits.visited())),
                                    Placeholder.unparsed(
                                            "percent",
                                            String.valueOf(Math.round(progress * 1000) / 10.0))));
        } else {
            long now = System.nanoTime();
            double elapsed = (now - t.sampled) / 1e9;
            if (elapsed >= 0.1) {
                double closing = (t.last - distance) / elapsed;
                t.speed = closing <= 0 ? 0 : t.speed == 0 ? closing : t.speed * 0.7 + closing * 0.3;
                t.last = distance;
                t.sampled = now;
            }
            if (t.speed >= 1)
                line =
                        line.append(
                                msg.get(
                                        "world.sail.eta",
                                        Placeholder.unparsed(
                                                "seconds",
                                                String.valueOf(
                                                        Math.ceilDiv(
                                                                Math.round(distance * 10),
                                                                Math.round(t.speed * 10))))));
        }
        boolean danger = false;
        if (events.stormAt(at).isPresent()) {
            line = line.append(msg.get("world.sail.storm"));
            danger = true;
        }
        var ship = ships.aboard(p);
        if (ship.isPresent() && ship.get().durability() * 4 <= ship.get().maxDurability()) {
            line = line.append(msg.get("world.sail.repair"));
            danger = true;
        }
        t.bar.name(line)
                .progress((float) Math.clamp(progress, 0, 1))
                .color(
                        danger
                                ? BossBar.Color.RED
                                : t.survey ? BossBar.Color.GREEN : BossBar.Color.BLUE);
    }

    public void cancel(Player p) {
        kit.send(p, clear(p) ? "world.sail.cancel" : "world.sail.none");
    }

    private boolean clear(Player p) {
        var t = trips.remove(p.getUniqueId());
        if (t == null) return false;
        p.hideBossBar(t.bar);
        return true;
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent e) {
        clear(e.getPlayer());
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent e) {
        clear(e.getEntity());
    }

    @EventHandler
    public void onWorld(PlayerChangedWorldEvent e) {
        clear(e.getPlayer());
    }

    public void shutdown() {
        for (var t : List.copyOf(trips.values())) clear(t.player);
    }
}
