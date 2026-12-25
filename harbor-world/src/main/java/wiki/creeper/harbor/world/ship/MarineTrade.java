package wiki.creeper.harbor.world.ship;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.gui.HarborPanel;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;

/** The pier consigns supplies. A skipper brings the local specialty back on the same hull. */
public final class MarineTrade {
    private static final List<String> ROUTES =
            List.of(
                    "west_cove",
                    "river_bend",
                    "palm_island",
                    "lonely_isle",
                    "seal_rock",
                    "smoke_isle");
    private static final List<Material> GOODS =
            List.of(
                    Material.NAUTILUS_SHELL,
                    Material.LILY_PAD,
                    Material.COCOA_BEANS,
                    Material.PRISMARINE_CRYSTALS,
                    Material.BLUE_ICE,
                    Material.AMETHYST_SHARD);
    private final WorldKit kit;
    private final RegionManager regions;
    private final ShipFleet fleet;
    private final Set<UUID> pending = new HashSet<>();
    private WorldIndex index = WorldIndex.EMPTY;
    private final List<Stop> stops = new ArrayList<>();
    private RegionExt.@Nullable Point pier;
    private String world = "";

    private record Stop(WorldIndex.Entry region, RegionExt.TreasureSite site) {
        String id() {
            return site.id();
        }

        String flag() {
            return "voyage/found/" + id();
        }
    }

    MarineTrade(WorldKit kit, RegionManager regions, ShipFleet fleet) {
        this.kit = kit;
        this.regions = regions;
        this.fleet = fleet;
    }

    static boolean standardHull(String hull) {
        return switch (hull) {
            case "rowboat", "harbor_trawler", "starlight", "icebreaker", "ocean_explorer" -> true;
            default -> false;
        };
    }

    private void refresh() {
        if (index == kit.index()) return;
        index = kit.index();
        stops.clear();
        pier = null;
        world = "";
        for (var entry : index.regions()) {
            var dock = entry.ext().dock(RegionExt.DockKind.PIER);
            if (dock.isPresent()) {
                pier = dock.get().at();
                world = entry.def().world();
                break;
            }
        }
        for (var entry : index.regions()) {
            if (!world.equals(entry.def().world())) continue;
            for (var site : entry.ext().treasureSites()) {
                if (ROUTES.contains(site.id())) stops.add(new Stop(entry, site));
            }
        }
    }

    private static long today() {
        return LocalDate.now(ZoneId.of("Asia/Seoul")).toEpochDay();
    }

    private static double distance(Location at, RegionExt.Point point) {
        return Math.hypot(at.getX() - point.x(), at.getZ() - point.z());
    }

    public int radius() {
        return Math.clamp(kit.balance().b().integer("world.voyage.discovery_radius", 48), 12, 80);
    }

    private long quote(Stop stop, boolean trawler, long day) {
        int price = kit.balance().b().integer("world.voyage.gold." + stop.id(), 0);
        double bonus =
                trawler
                        ? Math.clamp(
                                kit.balance().b().number("world.voyage.trawler_bonus", 0.15), 0, 1)
                        : 0;
        return Consignment.price(day, stop.id(), price, bonus);
    }

    private @Nullable Consignment load(Player p) {
        String value =
                p.getPersistentDataContainer()
                        .getOrDefault(kit.key("freight"), PersistentDataType.STRING, "");
        return value.isEmpty() ? null : Consignment.decode(value, kit.season());
    }

    private void save(Player p, @Nullable Consignment c) {
        var data = p.getPersistentDataContainer();
        if (c == null) data.remove(kit.key("freight"));
        else data.set(kit.key("freight"), PersistentDataType.STRING, c.encode());
        data.remove(kit.key("sailed"));
    }

    private boolean paid(Player p, Stop stop, long day) {
        return kit.api()
                .flags()
                .playerValue(p.getUniqueId(), "voyage/paid/" + stop.id())
                .orElse("")
                .equals(String.valueOf(day));
    }

    private Component name(Stop stop) {
        return kit.api().messages().get("world.ocean." + stop.id());
    }

    private boolean discovered(Player p, Stop stop) {
        return kit.api().flags().hasPlayer(p.getUniqueId(), stop.flag());
    }

    public void open(Player p, VoyageGuide guide) {
        refresh();
        var msg = kit.api().messages();
        var menu = new Menu(HarborPanel.CHART.title(msg.get("world.ocean.title")), 5);
        var c = load(p);
        var boat = fleet.aboardAfloat(p).orElse(null);
        boolean trawler = boat != null && boat.row.type().name().equals("harbor_trawler");
        boolean matching = boat != null && c != null && boat.row.shipId() == c.ship();
        for (var stop : stops) {
            int i = ROUTES.indexOf(stop.id());
            boolean active = c != null && c.stop().equals(stop.id());
            boolean found = discovered(p, stop);
            var lines = new ArrayList<Component>();
            lines.add(
                    msg.get(
                            "world.ocean.where",
                            Placeholder.parsed("region", stop.region().def().name())));
            lines.add(msg.get("world.ocean.goods_" + stop.id()));
            long day = active && c != null ? c.day() : today();
            if (!active || matching)
                lines.add(
                        msg.get(
                                "world.ocean.quote",
                                Placeholder.unparsed(
                                        "gold_value", String.valueOf(quote(stop, trawler, day)))));
            if (active && c != null) {
                if (!matching) lines.add(msg.get("world.ocean.wrong_ship"));
                lines.add(msg.get(c.returning() ? "world.ocean.inbound" : "world.ocean.outbound"));
            } else if (paid(p, stop, day)) lines.add(msg.get("world.ocean.done"));
            else if (!regions.unlockStatus(p, stop.region().id()).allowed())
                lines.add(msg.get("world.sail.locked"));
            else if (c == null) lines.add(msg.get("world.ocean.accept"));
            lines.add(msg.get("world.ocean.track"));
            menu.button(
                    10 + i + (i % 2) * 18,
                    MenuIcons.of(
                            active ? Material.CHEST : found ? GOODS.get(i) : Material.MAP,
                            msg.get(
                                    found ? "world.ocean.found" : "world.ocean.unknown",
                                    Placeholder.component("name", name(stop))),
                            lines),
                    e -> {
                        boolean take = e.isRightClick();
                        if (!take && !e.isLeftClick()) return;
                        menu.afterClick(
                                p,
                                () -> {
                                    p.closeInventory();
                                    select(p, stop, take, guide);
                                });
                    });
        }
        menu.button(
                16,
                MenuIcons.of(
                        Material.WRITABLE_BOOK,
                        msg.get("world.ocean.rules"),
                        List.of(
                                msg.get("world.ocean.rule1"),
                                msg.get("world.ocean.rule2"),
                                msg.get("world.ocean.rule3"))),
                null);
        menu.button(
                38,
                MenuIcons.of(
                        Material.COMPASS,
                        msg.get("world.sail.home"),
                        List.of(msg.get("world.sail.home_hint"))),
                e ->
                        menu.afterClick(
                                p,
                                () -> {
                                    p.closeInventory();
                                    guide.home(p);
                                }));
        if (c != null)
            menu.button(
                    42,
                    MenuIcons.of(
                            Material.BARRIER,
                            msg.get("world.ocean.drop"),
                            List.of(msg.get("world.ocean.drop_hint"))),
                    e -> {
                        if (e.isShiftClick() && e.isRightClick())
                            menu.afterClick(
                                    p,
                                    () -> {
                                        if (!pending.contains(p.getUniqueId())
                                                && c.equals(load(p))) {
                                            save(p, null);
                                            p.closeInventory();
                                            guide.cancel(p);
                                            kit.send(p, "world.ocean.dropped");
                                        }
                                    });
                    });
        menu.open(p);
    }

    private void select(Player p, Stop stop, boolean take, VoyageGuide guide) {
        refresh();
        if (!stops.contains(stop) || pending.contains(p.getUniqueId())) return;
        var at = WorldKit.loc(p);
        if (!world.equals(kit.worldId(at))) {
            kit.send(p, "world.sail.other");
            return;
        }
        var c = load(p);
        if (c != null && c.stop().equals(stop.id()) && c.returning()) {
            guide.home(p);
            return;
        }
        var status = regions.unlockStatus(p, stop.region().id());
        if (!status.allowed()) {
            regions.showRequirements(p, stop.region(), status);
            return;
        }
        if (take) {
            if (c != null) {
                kit.send(p, "world.ocean.busy");
                return;
            }
            var dock = pier;
            var boat = fleet.aboardAfloat(p).orElse(null);
            if (boat == null
                    || !boat.row.owner().equals(p.getUniqueId())
                    || dock == null
                    || distance(at, dock) > 24) {
                kit.send(p, "world.ocean.pier");
                return;
            }
            long day = today();
            if (paid(p, stop, day) || quote(stop, false, day) <= 0) {
                kit.send(p, "world.ocean.done");
                return;
            }
            save(p, new Consignment(kit.season(), day, boat.row.shipId(), stop.id(), false));
            kit.send(p, "world.ocean.loaded", Placeholder.component("name", name(stop)));
        }
        guide.waypoint(p, stop.region(), stop.site().at(), name(stop));
    }

    void visit(Player p, Afloat boat, Location at, double sailed) {
        refresh();
        var dock = pier;
        if (dock == null || !world.equals(kit.worldId(at))) return;
        var here = regions.current(p.getUniqueId()).orElse(null);
        for (var stop : stops) {
            if (!stop.region().id().equals(here)
                    || distance(at, stop.site().at()) > radius()
                    || discovered(p, stop)) continue;
            var _ =
                    kit.api()
                            .flags()
                            .setPlayer(p.getUniqueId(), FlagService.Scope.SEASON, stop.flag());
            p.spawnParticle(Particle.END_ROD, at.clone().add(0, 1, 0), 24, 2, 1, 2, 0.03);
            kit.send(p, "world.ocean.discover", Placeholder.component("name", name(stop)));
        }
        if (!boat.row.owner().equals(p.getUniqueId()) || pending.contains(p.getUniqueId())) return;
        var c = load(p);
        if (c == null || c.ship() != boat.row.shipId()) return;
        var data = p.getPersistentDataContainer();
        double traveled =
                data.getOrDefault(kit.key("sailed"), PersistentDataType.DOUBLE, 0.0) + sailed;
        if (sailed > 0) data.set(kit.key("sailed"), PersistentDataType.DOUBLE, traveled);
        for (var stop : stops) {
            if (!stop.id().equals(c.stop())) continue;
            var point = stop.site().at();
            double length = Math.hypot(point.x() - dock.x(), point.z() - dock.z());
            if (!c.enough(traveled, length, radius())) return;
            if (c.returning()) {
                if (distance(at, dock) <= 24)
                    deliver(p, c, stop, boat.row.type().name().equals("harbor_trawler"));
            } else if (stop.region().id().equals(here) && distance(at, point) <= radius()) {
                save(p, c.exchange());
                kit.send(
                        p,
                        "world.ocean.swap",
                        Placeholder.component(
                                "goods",
                                kit.api().messages().get("world.ocean.goods_" + stop.id())));
            }
            return;
        }
    }

    private void deliver(Player p, Consignment c, Stop stop, boolean trawler) {
        long amount = quote(stop, trawler, c.day());
        UUID id = p.getUniqueId();
        if (amount <= 0 || !pending.add(id)) return;
        var _ =
                kit.api()
                        .currency()
                        .give(id, Currency.GOLD, amount, LedgerReason.SEA_TRADE, c.reference())
                        .whenComplete(
                                (result, error) -> {
                                    if (error != null
                                            || result == null
                                            || (!result.isOk()
                                                    && !(result instanceof Result.Err<?, ?> err
                                                            && err.error()
                                                                    == LedgerError.DUPLICATE))) {
                                        if (p.isOnline()) kit.send(p, "world.ocean.retry");
                                        var _ = kit.tasks().later(200, () -> pending.remove(id));
                                        return;
                                    }
                                    pending.remove(id);
                                    var _ =
                                            kit.api()
                                                    .flags()
                                                    .setPlayer(
                                                            id,
                                                            FlagService.Scope.SEASON,
                                                            "voyage/paid/" + stop.id(),
                                                            String.valueOf(c.day()));
                                    if (!p.isOnline() || !c.equals(load(p))) return;
                                    save(p, null);
                                    kit.send(
                                            p,
                                            result.isOk() ? "world.ocean.paid" : "world.ocean.done",
                                            Placeholder.unparsed(
                                                    "gold_value", String.valueOf(amount)));
                                });
    }
}
