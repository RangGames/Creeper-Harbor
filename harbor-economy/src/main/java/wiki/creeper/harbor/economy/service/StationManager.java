package wiki.creeper.harbor.economy.service;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.function.Supplier;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.world.WorldLoadEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;
import wiki.creeper.harbor.economy.api.event.MarketUpdatedEvent;
import wiki.creeper.harbor.economy.content.StationDef;
import wiki.creeper.harbor.npc.api.NpcService;

/**
 * Crafting stations, auction boards and fish market price boards (docs 20 7.4 "Stations: place an
 * Interaction entity at the stations coordinates; clicking shows only that station's recipes").
 * Entities are not saved (setPersistent false) and are restored on content, world and chunk load.
 * At startup, entities still carrying the PDC marker are removed.
 */
public final class StationManager implements Listener {

    /** Station click handling (crafting screen, auction house). */
    public interface Opener {
        void open(Player player, StationDef station);
    }

    private final Plugin plugin;
    private final HarborApi api;
    private final NamespacedKey key;
    private final List<Entity> spawned = new ArrayList<>();

    private final java.util.Set<java.util.UUID> boardClicks = new java.util.HashSet<>();
    private final List<TextDisplay> boards = new ArrayList<>();

    private @Nullable Opener opener;
    private Supplier<Component> boardText = Component::empty;

    public StationManager(Plugin plugin, HarborApi api) {
        this.plugin = plugin;
        this.api = api;
        this.key = new NamespacedKey(plugin, "station");
    }

    public void setOpener(Opener opener) {
        this.opener = opener;
    }

    /** Text of the market_board Text Displays (rebuilt on every market update). */
    public void setBoardText(Supplier<Component> text) {
        this.boardText = text;
        refreshBoards();
    }

    /** Name of the first price board station (for "see the board" messages), if any. */
    public Optional<String> boardName() {
        return all().stream()
                .filter(s -> s.kind() == StationDef.Kind.MARKET_BOARD)
                .map(StationDef::name)
                .findFirst();
    }

    /** Main thread: redraws every price board. */
    public void refreshBoards() {
        if (boards.isEmpty()) {
            return;
        }
        Component text = boardText.get();
        boards.removeIf(d -> !d.isValid());
        for (TextDisplay d : boards) {
            d.text(text);
        }
    }

    public Collection<StationDef> all() {
        return api.content().snapshot().all(StationDef.TYPE).values();
    }

    public Optional<StationDef> get(HarborId id) {
        return api.content().snapshot().get(StationDef.TYPE, id);
    }

    /** Content world ID → Bukkit world (balance.yml world_alias, same rule as Fishing and NPC). */
    Optional<World> world(String contentWorld) {
        World direct = Bukkit.getWorld(contentWorld);
        if (direct != null) {
            return Optional.of(direct);
        }
        Balance balance = api.content().snapshot().single(Balance.TYPE);
        for (String alias : balance.keys("world_alias")) {
            if (balance.string("world_alias." + alias).orElse("").equals(contentWorld)) {
                World w = Bukkit.getWorld(alias);
                if (w != null) {
                    return Optional.of(w);
                }
            }
        }
        return Optional.empty();
    }

    Optional<Location> location(StationDef station) {
        return world(station.world())
                .map(w -> new Location(w, station.x(), station.y(), station.z()));
    }

    /** Nearest station within the radius (any kind if kind is null). */
    public Optional<StationDef> nearest(
            Player player, StationDef.@Nullable Kind kind, double radius) {
        return nearestMatching(player, s -> kind == null || s.kind() == kind, radius);
    }

    /** Staff can also serve players at their current position, without spawning another hitbox. */
    Optional<Location> nearbyStaff(Player player, double radius, String... ids) {
        var service = api.service(NpcService.class);
        if (service.isEmpty()) return Optional.empty();
        Location at = Objects.requireNonNull(player.getLocation());
        for (String id : ids) {
            var location = service.get().location(NpcId.parse(id));
            if (location.isPresent()
                    && player.getWorld().equals(location.get().getWorld())
                    && at.distanceSquared(location.get()) <= radius * radius) return location;
        }
        return Optional.empty();
    }

    Optional<StationDef> nearestCraft(Player player, double radius) {
        return nearestMatching(player, s -> s.kind().craftStation().isPresent(), radius);
    }

    private Optional<StationDef> nearestMatching(
            Player player, java.util.function.Predicate<StationDef> filter, double radius) {
        Location at = Objects.requireNonNull(player.getLocation());
        StationDef best = null;
        double bestDist = radius * radius;
        for (StationDef station : all()) {
            if (!filter.test(station)) {
                continue;
            }
            Optional<Location> loc = location(station);
            if (loc.isEmpty() || !Objects.equals(loc.get().getWorld(), at.getWorld())) {
                continue;
            }
            double d = loc.get().distanceSquared(at);
            if (d <= bestDist) {
                bestDist = d;
                best = station;
            }
        }
        return Optional.ofNullable(best);
    }

    /** Whether the content has at least one station of this kind. */
    public boolean anyOf(StationDef.Kind kind) {
        return all().stream().anyMatch(s -> s.kind() == kind);
    }

    // ------------------------------------------------------------------ Entities

    public void respawn() {
        despawn();
        for (World world : Bukkit.getWorlds()) {
            cleanup(world);
        }
        for (StationDef station : all()) {
            location(station).ifPresent(loc -> spawn(station, loc));
        }
    }

    private void spawn(StationDef station, Location loc) {
        World world = Objects.requireNonNull(loc.getWorld());
        var panel = station.display();
        int half = station.kind() == StationDef.Kind.MARKET_BOARD && panel != null ? 2 : 0;
        for (int offset = -half; offset <= half; offset++) {
            Location hit = loc.clone();
            if (panel != null) {
                double angle = Math.toRadians(panel.yaw());
                hit.add(
                        Math.cos(angle) * offset * station.width(),
                        0,
                        Math.sin(angle) * offset * station.width());
            }
            Interaction entity =
                    world.spawn(
                            hit,
                            Interaction.class,
                            e -> {
                                e.setPersistent(false);
                                e.setInteractionWidth(station.width());
                                e.setInteractionHeight(station.height());
                                e.setResponsive(true);
                                e.getPersistentDataContainer()
                                        .set(
                                                key,
                                                PersistentDataType.STRING,
                                                station.id().toString());
                            });
            spawned.add(entity);
        }
        if (station.kind() == StationDef.Kind.COOKING) {
            spawned.add(
                    world.spawn(
                            loc.clone().subtract(0.5, 0, 0.5),
                            org.bukkit.entity.BlockDisplay.class,
                            d -> {
                                d.setPersistent(false);
                                var stove =
                                        (org.bukkit.block.data.type.Furnace)
                                                org.bukkit.Material.SMOKER.createBlockData();
                                stove.setLit(true);
                                d.setBlock(stove);
                                d.getPersistentDataContainer()
                                        .set(
                                                key,
                                                PersistentDataType.STRING,
                                                station.id().toString());
                            }));
            spawned.add(
                    world.spawn(
                            loc.clone().add(0, 1.28, 0),
                            TextDisplay.class,
                            d -> {
                                d.setPersistent(false);
                                d.setBillboard(Display.Billboard.VERTICAL);
                                d.text(Component.text(station.name() + " · 우클릭 /요리"));
                                d.getPersistentDataContainer()
                                        .set(
                                                key,
                                                PersistentDataType.STRING,
                                                station.id().toString());
                            }));
        }
        if (station.kind() == StationDef.Kind.MARKET_BOARD) {
            Component text = boardText.get();
            Location anchor = loc.clone();
            if (panel == null) anchor.add(0, station.height() + 0.4, 0);
            else {
                anchor.setY(panel.y());
                anchor.setYaw(panel.yaw());
            }
            TextDisplay board =
                    world.spawn(
                            anchor,
                            TextDisplay.class,
                            d -> {
                                d.setPersistent(false);
                                d.setBillboard(
                                        panel == null
                                                ? Display.Billboard.VERTICAL
                                                : Display.Billboard.FIXED);
                                d.setLineWidth(320);
                                d.setDefaultBackground(false);
                                d.setBackgroundColor(org.bukkit.Color.fromARGB(232, 5, 19, 36));
                                d.setShadowed(true);
                                d.setBrightness(new Display.Brightness(15, 15));
                                d.setAlignment(TextDisplay.TextAlignment.LEFT);
                                d.text(text);
                                d.getPersistentDataContainer()
                                        .set(
                                                key,
                                                PersistentDataType.STRING,
                                                station.id().toString());
                            });
            boards.add(board);
        }
    }

    private void cleanup(World world) {
        for (Entity entity : world.getEntitiesByClass(Interaction.class)) {
            if (entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                entity.remove();
            }
        }
        for (Entity entity : world.getEntitiesByClass(org.bukkit.entity.BlockDisplay.class)) {
            if (entity.getPersistentDataContainer().has(key, PersistentDataType.STRING))
                entity.remove();
        }
        for (Entity entity : world.getEntitiesByClass(TextDisplay.class)) {
            if (entity.getPersistentDataContainer().has(key, PersistentDataType.STRING)) {
                entity.remove();
            }
        }
    }

    public void despawn() {
        spawned.forEach(Entity::remove);
        spawned.clear();
        boards.forEach(Entity::remove);
        boards.clear();
    }

    @EventHandler
    public void onEntities(org.bukkit.event.world.EntitiesLoadEvent event) {
        var c = event.getChunk();
        for (var station : all()) {
            if ((((int) Math.floor(station.x())) >> 4) != c.getX()
                    || (((int) Math.floor(station.z())) >> 4) != c.getZ()) continue;
            var at = location(station).orElse(null);
            if (at == null || !event.getWorld().equals(at.getWorld())) continue;
            var _ = Bukkit.getScheduler().runTask(plugin, () -> restoreStation(station));
        }
    }

    private void restoreStation(StationDef station) {
        // A content reload can move or remove a station before this scheduled tick.
        if (get(station.id()).filter(station::equals).isEmpty()) return;
        var at = location(station).orElse(null);
        if (at == null) return;
        var w = at.getWorld();
        if (w == null || !w.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) return;
        spawned.removeIf(e -> !e.isValid());
        boards.removeIf(e -> !e.isValid());
        for (var e : spawned)
            if (e instanceof Interaction
                    && station.id()
                            .toString()
                            .equals(
                                    e.getPersistentDataContainer()
                                            .get(key, PersistentDataType.STRING))) return;
        spawn(station, at);
    }

    @EventHandler
    public void onMarket(MarketUpdatedEvent event) {
        refreshBoards();
    }

    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        if (event.reloadedTypes().contains(StationDef.TYPE.name())
                || event.reloadedTypes().contains(Balance.TYPE.name())) {
            respawn();
        }
    }

    @EventHandler
    public void onWorldLoad(WorldLoadEvent event) {
        for (StationDef station : all()) {
            location(station)
                    .filter(l -> Objects.equals(l.getWorld(), event.getWorld()))
                    .ifPresent(l -> spawn(station, l));
        }
    }

    // Precise clicks have a separate Bukkit handler list. Some clients send both events.
    @EventHandler(ignoreCancelled = true)
    public void onBoardPoint(org.bukkit.event.player.PlayerInteractAtEntityEvent event) {
        interact(event, true);
    }

    @EventHandler(ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        interact(event, false);
    }

    private void interact(PlayerInteractEntityEvent event, boolean boardOnly) {
        if (event.getHand() != EquipmentSlot.HAND
                || !(event.getRightClicked() instanceof Interaction interaction)) {
            return;
        }
        String id = interaction.getPersistentDataContainer().get(key, PersistentDataType.STRING);
        if (id == null) {
            return;
        }
        Opener o = opener;
        HarborId stationId = HarborId.tryParse(id).orElse(null);
        if (o == null || stationId == null) {
            return;
        }
        StationDef station = get(stationId).orElse(null);
        if (station == null) return;
        boolean market = station.kind() == StationDef.Kind.MARKET_BOARD;
        if (boardOnly && !market) return;
        event.setCancelled(true);
        if (market) {
            var playerId = event.getPlayer().getUniqueId();
            if (!boardClicks.add(playerId)) return;
            var _ =
                    Bukkit.getScheduler()
                            .runTask(
                                    plugin,
                                    () -> {
                                        boardClicks.remove(playerId);
                                    });
        }
        o.open(event.getPlayer(), station);
    }
}
