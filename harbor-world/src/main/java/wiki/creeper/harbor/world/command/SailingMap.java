package wiki.creeper.harbor.world.command;

import java.util.*;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.*;
import org.bukkit.entity.Player;
import org.bukkit.event.*;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.chart.VoyageGuide;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;
import wiki.creeper.harbor.world.ride.RideManager;
import wiki.creeper.harbor.world.sea.SeaGuide;
import wiki.creeper.harbor.world.spot.SpotManager;

final class SailingMap implements Listener {
    private final WorldKit kit;
    private final RegionManager regions;
    private final VoyageGuide guide;
    private final RideManager rides;
    private final SpotManager spots;
    private final Map<UUID, Long> combat = new HashMap<>();
    private final Set<UUID> pending = new HashSet<>();

    SailingMap(
            WorldKit kit,
            RegionManager regions,
            VoyageGuide guide,
            RideManager rides,
            SpotManager spots) {
        this.kit = kit;
        this.regions = regions;
        this.guide = guide;
        this.rides = rides;
        this.spots = spots;
        Bukkit.getPluginManager().registerEvents(this, kit.plugin());
    }

    @EventHandler(ignoreCancelled = true, priority = EventPriority.MONITOR)
    public void damage(EntityDamageEvent e) {
        if (e.getEntity() instanceof Player p)
            combat.put(p.getUniqueId(), System.currentTimeMillis() + 15000);
        if (e.getDamageSource().getCausingEntity() instanceof Player p)
            combat.put(p.getUniqueId(), System.currentTimeMillis() + 15000);
    }

    @EventHandler
    public void quit(PlayerQuitEvent e) {
        combat.remove(e.getPlayer().getUniqueId());
        pending.remove(e.getPlayer().getUniqueId());
    }

    private Component msg(String key) {
        return kit.api().messages().get("world.atlas." + key);
    }

    private boolean visited(Player p, WorldIndex.Entry dest) {
        return regions.hasVisited(p.getUniqueId(), dest.id());
    }

    @EventHandler
    public void first(wiki.creeper.harbor.world.api.event.RegionFirstVisitEvent e) {
        if (e.region().id().name().equals("swamp")) kit.send(e.getPlayer(), "world.yard.guide");
    }

    void smelt(Player p) {
        var inv = p.getInventory();
        var iron = org.bukkit.inventory.ItemStack.of(Material.IRON_NUGGET, 9);
        if (!kit.api().infra().role().name().equals("MAIN")
                || p.isDead()
                || inv.firstEmpty() < 0
                || !inv.containsAtLeast(iron, 9)) {
            kit.send(p, "world.yard.nuggets");
            return;
        }
        inv.removeItem(iron);
        kit.give(p, org.bukkit.inventory.ItemStack.of(Material.IRON_INGOT));
        kit.send(p, "world.yard.smelting");
    }

    void timber(Player p) {
        var here = regions.entryAt(WorldKit.loc(p));
        if (here.isPresent()
                && kit.api().infra().role().name().equals("MAIN")
                && regions.status(p, here.get(), true).allowed()) {
            for (var d : here.get().ext().docks()) {
                if (d.kind() != RegionExt.DockKind.PIER) continue;
                var a = d.at();
                if (WorldKit.loc(p).distanceSquared(new Location(p.getWorld(), a.x(), a.y(), a.z()))
                        > 64) continue;
                var k = kit.key("wood_" + d.id());
                var data = p.getPersistentDataContainer();
                long now = System.currentTimeMillis();
                long available = data.getOrDefault(k, PersistentDataType.LONG, 0L);
                if (available > now) {
                    kit.send(
                            p,
                            "world.yard.regrow",
                            Placeholder.unparsed(
                                    "seconds", Long.toString((available - now + 999) / 1000)));
                    return;
                }
                if (p.getInventory().firstEmpty() < 0 || p.isInsideVehicle() || p.isDead()) {
                    kit.send(p, "world.yard.space");
                    return;
                }
                data.set(k, PersistentDataType.LONG, now + 600000);
                kit.give(p, org.bukkit.inventory.ItemStack.of(Material.OAK_PLANKS, 5));
                kit.send(p, "world.yard.got");
                return;
            }
        }
        kit.send(p, "world.yard.guide");
    }

    void open(Player p) {
        Menu menu = new Menu(msg("title"), 6);
        var here = regions.entryAt(WorldKit.loc(p));
        for (var region : kit.index().regions()) {
            int slot =
                    switch (region.id().id().name()) {
                        case "harbor" -> 22;
                        case "swamp" -> 15;
                        case "coral_isles" -> 32;
                        case "frost_fjord" -> 4;
                        case "ash_trench" -> 10;
                        case "lava_lake" -> 26;
                        case "void_sea" -> 27;
                        default -> -1;
                    };
            if (slot < 0) continue;
            boolean known = visited(p, region);
            boolean current = here.map(r -> r.id().equals(region.id())).orElse(false);
            var lore = new ArrayList<>(guide.lore(p, region, known));
            if (current) lore.add(msg("here"));
            var stop =
                    region.ext().docks().stream()
                            .filter(d -> d.kind() == RegionExt.DockKind.AIRSHIP)
                            .findFirst();
            lore.add(msg(!known ? "locked" : stop.isEmpty() ? "walk" : "choose"));
            menu.button(
                    slot,
                    MenuIcons.of(
                            !known
                                    ? Material.GRAY_DYE
                                    : current ? Material.GOLD_INGOT : Material.ENDER_PEARL,
                            Component.text(region.def().name()),
                            lore),
                    e -> {
                        p.closeInventory();
                        if (!known || e.isRightClick() || stop.isEmpty()) {
                            guide.start(p, region.id());
                            return;
                        }
                        kit.api()
                                .dialogs()
                                .confirm(
                                        p,
                                        msg("title"),
                                        List.of(Component.text(region.def().name()), msg("terms")),
                                        msg("yes"),
                                        msg("no"),
                                        ok -> {
                                            if (ok && p.isOnline()) begin(p, region);
                                        });
                    });
        }
        int i = 36;
        if (here.isPresent()) {
            var region = here.get();
            for (var s : spots.spots(region.id())) {
                if (!SeaGuide.visible(s, java.time.Instant.now()) || i >= 45) continue;
                var label = msg("bank" + s.kind());
                var sea = new SeaGuide(kit);
                var where = sea.position(p, s);
                menu.button(
                        i++,
                        MenuIcons.of(
                                Material.TROPICAL_FISH,
                                label,
                                List.of(
                                        where,
                                        sea.radius(),
                                        bankFish(region, s.kind()),
                                        msg("sail"))),
                        e -> {
                            p.closeInventory();
                            if (!SeaGuide.visible(s, java.time.Instant.now())
                                    || !spots.spots(region.id()).contains(s)
                                    || !regions.current(p.getUniqueId())
                                            .filter(region.id()::equals)
                                            .isPresent()) {
                                kit.send(p, "world.atlas.moved");
                                return;
                            }
                            guide.school(p, region, s, label, spots);
                        });
            }
        }
        link(menu, p, 48, Material.IRON_NUGGET, "forge", "철제련");
        link(menu, p, 46, Material.OAK_LOG, "timber", "벌목");
        link(menu, p, 45, Material.WRITABLE_BOOK, "quests", "퀘스트");
        link(menu, p, 47, Material.MAP, "chart", "해도");
        link(menu, p, 49, Material.OAK_BOAT, "yard", "조선소");
        if (kit.api().service(wiki.creeper.harbor.world.api.IsletService.class).isPresent())
            link(menu, p, 50, Material.COMPASS, "islet", "무인도");
        link(menu, p, 51, Material.COOKED_COD, "food", "요리납품");
        link(menu, p, 53, Material.CLOCK, "events", "달력");
        menu.open(p);
    }

    private Component bankFish(WorldIndex.Entry region, int kind) {
        var species =
                kit
                        .api()
                        .content()
                        .snapshot()
                        .all(wiki.creeper.harbor.common.content.type.FishDef.TYPE)
                        .values()
                        .stream()
                        .filter(
                                f ->
                                        f.region().equals(region.id())
                                                && !f.grade()
                                                        .isAtLeast(
                                                                wiki.creeper.harbor.common.model
                                                                        .Grade.LEGENDARY))
                        .filter(
                                f ->
                                        kind < 1
                                                || kind > 3
                                                || f.grade()
                                                        == switch (kind) {
                                                            case 1 ->
                                                                    wiki.creeper.harbor.common.model
                                                                            .Grade.UNCOMMON;
                                                            case 2 ->
                                                                    wiki.creeper.harbor.common.model
                                                                            .Grade.RARE;
                                                            default ->
                                                                    wiki.creeper.harbor.common.model
                                                                            .Grade.EPIC;
                                                        })
                        .sorted(
                                java.util.Comparator.comparingDouble(
                                                (wiki.creeper.harbor.common.content.type.FishDef
                                                                f) ->
                                                        kind == 5 ? -f.sizeMax() : -f.weight())
                                        .thenComparingInt(f -> f.no()))
                        .limit(3)
                        .map(f -> f.name())
                        .collect(java.util.stream.Collectors.joining(" · "));
        return species.isEmpty()
                ? msg("conditions")
                : kit.api()
                        .messages()
                        .get("world.atlas.species", Placeholder.unparsed("fish", species));
    }

    private void link(Menu m, Player p, int slot, Material icon, String key, String cmd) {
        m.button(
                slot,
                MenuIcons.of(icon, msg(key), List.of()),
                e -> {
                    p.closeInventory();
                    p.performCommand(cmd);
                });
    }

    private boolean allowed(Player p, WorldIndex.Entry r) {
        var id = p.getUniqueId();
        var data = p.getPersistentDataContainer();
        long now = System.currentTimeMillis();
        long until = data.getOrDefault(kit.key("atlas_next"), PersistentDataType.LONG, 0L);
        if (until > now) {
            kit.send(
                    p,
                    "world.atlas.cool",
                    Placeholder.unparsed("seconds", Long.toString((until - now + 999) / 1000)));
            return false;
        }
        if (!p.isOnline()
                || p.isDead()
                || p.isInsideVehicle()
                || p.isGliding()
                || p.isFlying()
                || p.isSleeping()
                || !kit.api().infra().role().name().equals("MAIN")
                || !kit.worldId(p.getWorld()).equals(r.def().world())
                || regions.entryAt(WorldKit.loc(p)).isEmpty()
                || rides.queued(p)
                || rides.riding(p)
                || combat.getOrDefault(id, 0L) > now
                || data.has(kit.key("freight"))
                || kit.api().service(FishingService.class).map(f -> f.isFishing(id)).orElse(true)
                || !visited(p, r)
                || !regions.status(p, r, true).allowed()) {
            kit.send(p, "world.atlas.denied");
            return false;
        }
        return true;
    }

    private static boolean safe(Location to) {
        for (int dy = 0; dy <= 24; dy++) {
            var feet = to.getBlock();
            var base = feet.getRelative(0, -1, 0);
            if (!feet.getType().isAir() || !feet.getRelative(0, 1, 0).getType().isAir())
                return false;
            if (base.getType() == Material.WATER
                    && base.getRelative(0, -1, 0).getType() == Material.WATER) return true;
            if (base.isSolid()) {
                return switch (base.getType()) {
                    case MAGMA_BLOCK, CACTUS, CAMPFIRE, SOUL_CAMPFIRE, POINTED_DRIPSTONE -> false;
                    default -> true;
                };
            }
            to.subtract(0, 1, 0);
        }
        return false;
    }

    private void begin(Player p, WorldIndex.Entry r) {
        if (!allowed(p, r) || !pending.add(p.getUniqueId())) return;
        step(p, r, WorldKit.loc(p), 5);
    }

    private void step(Player p, WorldIndex.Entry r, Location start, int left) {
        if (!p.isOnline() || !pending.contains(p.getUniqueId())) return;
        if (!p.getWorld().equals(start.getWorld())
                || start.toVector().setY(0).distanceSquared(WorldKit.loc(p).toVector().setY(0))
                        > 0.25
                || Math.abs(start.getY() - p.getY()) > 1.5) {
            pending.remove(p.getUniqueId());
            kit.send(p, "world.atlas.cancel");
            return;
        }
        if (left > 0) {
            kit.actionBar(
                    p, "world.atlas.wait", Placeholder.unparsed("seconds", String.valueOf(left)));
            kit.tasks().later(20, () -> step(p, r, start, left - 1));
            return;
        }
        pending.remove(p.getUniqueId());
        var fresh = kit.index().get(r.id());
        if (fresh.isEmpty() || !allowed(p, fresh.get())) return;
        for (var d : fresh.get().ext().docks()) {
            if (d.kind() != RegionExt.DockKind.AIRSHIP) continue;
            var a = d.at();
            var to = new Location(p.getWorld(), a.x(), a.y(), a.z(), a.yaw(), 0);
            if (!safe(to)) {
                kit.send(p, "world.atlas.unsafe");
                return;
            }
            if (p.teleport(to)) {
                p.getPersistentDataContainer()
                        .set(
                                kit.key("atlas_next"),
                                PersistentDataType.LONG,
                                System.currentTimeMillis() + 300000);
                guide.cancel(p);
            }
            return;
        }
    }
}
