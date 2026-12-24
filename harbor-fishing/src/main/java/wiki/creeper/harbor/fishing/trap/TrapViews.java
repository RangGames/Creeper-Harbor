package wiki.creeper.harbor.fishing.trap;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Chunk;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.world.ChunkLoadEvent;
import org.bukkit.event.world.EntitiesLoadEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.HarborApi;

/**
 * Owner-only trap looks ('17-1' 3.4, proposed): a trap is an ItemDisplay (the trap item) plus an
 * Interaction hitbox at its buoy spot, hidden by default and shown only to the owner, so several
 * players can keep traps at the same spot. Nothing is placed in the world: the entities are not
 * persistent and exist only while the owner is on this server and the spot's chunk is loaded
 * (respawned on join and chunk load from the traps rows). Main thread only.
 *
 * <p>Earlier versions placed a real barrel block (trap ID in its PDC) and a persistent ItemDisplay.
 * Those are removed when their chunk loads ({@link #onChunkLoad}, {@link #onEntitiesLoad}).
 */
final class TrapViews implements Listener {

    /** One trap look; the entities are null while the chunk is unloaded. */
    private static final class View {
        final long id;
        final UUID owner;
        final String world;
        final int x;
        final int y;
        final int z;
        final ItemId item;
        @Nullable ItemDisplay display;
        @Nullable Interaction hitbox;

        View(long id, UUID owner, String world, int x, int y, int z, ItemId item) {
            this.id = id;
            this.owner = owner;
            this.world = world;
            this.x = x;
            this.y = y;
            this.z = z;
            this.item = item;
        }

        boolean spawned() {
            ItemDisplay d = display;
            Interaction h = hitbox;
            return d != null && d.isValid() && h != null && h.isValid();
        }

        boolean inChunk(Chunk chunk) {
            return world.equals(chunk.getWorld().getName())
                    && x >> 4 == chunk.getX()
                    && z >> 4 == chunk.getZ();
        }
    }

    private final Plugin plugin;
    private final HarborApi api;
    private final Logger log;
    private final TrapManager traps;
    private final NamespacedKey trapKey;
    private final Map<Long, View> views = new HashMap<>();
    private final Map<UUID, Set<Long>> byOwner = new HashMap<>();

    TrapViews(Plugin plugin, HarborApi api, Logger log, TrapManager traps) {
        this.plugin = plugin;
        this.api = api;
        this.log = log;
        this.traps = traps;
        this.trapKey = new NamespacedKey(plugin, "trap_id");
    }

    NamespacedKey trapKey() {
        return trapKey;
    }

    /** Loads the looks of everyone already online (plugin start). */
    void start() {
        for (Player p : Bukkit.getOnlinePlayers()) {
            load(p);
        }
    }

    /** Removes every look (plugin stop). */
    void shutdown() {
        for (View v : views.values()) {
            despawn(v);
        }
        views.clear();
        byOwner.clear();
    }

    // ------------------------------------------------------------------ Changes

    /** A trap was just placed by an online owner. */
    void add(long id, UUID owner, String world, int x, int y, int z, ItemId item) {
        View v = new View(id, owner, world, x, y, z, item);
        View old = views.put(id, v);
        if (old != null) {
            despawn(old);
        }
        byOwner.computeIfAbsent(owner, k -> new HashSet<>()).add(id);
        spawnIfLoaded(v);
    }

    /** The trap is gone (removed, retrieved, season reset). */
    void remove(long id) {
        View v = views.remove(id);
        if (v == null) {
            return;
        }
        despawn(v);
        Set<Long> ids = byOwner.get(v.owner);
        if (ids != null) {
            ids.remove(id);
            if (ids.isEmpty()) {
                byOwner.remove(v.owner);
            }
        }
    }

    boolean occupied(UUID owner, String world, int x, int z) {
        Set<Long> ids = byOwner.get(owner);
        if (ids == null) return false;
        for (long id : ids) {
            View v = views.get(id);
            if (v != null && v.x == x && v.z == z && v.world.equals(world)) return true;
        }
        return false;
    }

    /** ID of a trap shown at that block (any owner; empty if none). */
    @Nullable Long trapIdAt(Location at) {
        World w = at.getWorld();
        if (w == null) {
            return null;
        }
        for (View v : views.values()) {
            if (v.world.equals(w.getName())
                    && v.x == at.getBlockX()
                    && v.y == at.getBlockY()
                    && v.z == at.getBlockZ()) {
                return v.id;
            }
        }
        return null;
    }

    /** Trap ID of a look entity (null for other entities). */
    @Nullable Long trapIdOf(Entity entity) {
        return entity.getPersistentDataContainer().get(trapKey, PersistentDataType.LONG);
    }

    // ------------------------------------------------------------------ Owner presence

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        load(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Set<Long> ids = byOwner.remove(event.getPlayer().getUniqueId());
        if (ids == null) {
            return;
        }
        for (Long id : ids) {
            View v = views.remove(id);
            if (v != null) {
                despawn(v);
            }
        }
    }

    private void load(Player player) {
        UUID uuid = player.getUniqueId();
        int season = traps.season();
        var _ =
                api.database()
                        .async(c -> TrapRepository.byOwner(c, uuid, season, false))
                        .whenCompleteAsync(
                                (rows, error) -> {
                                    if (error != null) {
                                        log.warn(
                                                "통발 표시를 불러오지 못했습니다 ({}): {}",
                                                uuid,
                                                String.valueOf(error));
                                        return;
                                    }
                                    if (!player.isOnline()) {
                                        return;
                                    }
                                    for (TrapRow r : rows) {
                                        if (Bukkit.getWorld(r.world()) != null) {
                                            add(
                                                    r.id(), uuid, r.world(), r.x(), r.y(), r.z(),
                                                    r.item());
                                        }
                                    }
                                },
                                traps.tasks().main());
    }

    // ------------------------------------------------------------------ Chunks

    @EventHandler
    public void onChunkLoad(ChunkLoadEvent event) {
        Chunk chunk = event.getChunk();
        if (!event.isNewChunk()) {
            clearLegacyBarrels(chunk);
        }
        List<View> here = new ArrayList<>();
        for (View v : views.values()) {
            if (v.inChunk(chunk) && !v.spawned()) {
                here.add(v);
            }
        }
        here.forEach(this::spawn);
    }

    /** Old persistent trap looks (barrel era) come back with their chunk: remove them. */
    @EventHandler
    public void onEntitiesLoad(EntitiesLoadEvent event) {
        for (Entity e : event.getEntities()) {
            if (trapIdOf(e) != null) {
                e.remove();
            }
        }
    }

    /** Barrel blocks placed by the trap system before owner-only looks. */
    private void clearLegacyBarrels(Chunk chunk) {
        for (var state : chunk.getTileEntities(b -> b.getType() == Material.BARREL, false)) {
            if (state instanceof org.bukkit.block.TileState tile
                    && tile.getPersistentDataContainer().has(trapKey, PersistentDataType.LONG)) {
                tile.getBlock().setType(Material.AIR, false);
            }
        }
    }

    // ------------------------------------------------------------------ Entities

    private void spawnIfLoaded(View v) {
        World w = Bukkit.getWorld(v.world);
        if (w != null && w.isChunkLoaded(v.x >> 4, v.z >> 4)) {
            spawn(v);
        }
    }

    private void spawn(View v) {
        despawn(v);
        World w = Bukkit.getWorld(v.world);
        Player owner = Bukkit.getPlayer(v.owner);
        if (w == null || owner == null) {
            return;
        }
        ItemStack look = look(v.item);
        Location base = new Location(w, v.x + 0.5, v.y, v.z + 0.5);
        ItemDisplay display =
                w.spawn(
                        base.clone().add(0, 0.5, 0),
                        ItemDisplay.class,
                        d -> {
                            d.setVisibleByDefault(false);
                            d.setPersistent(false);
                            d.setItemStack(look);
                            d.setBillboard(Display.Billboard.FIXED);
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                            d.getPersistentDataContainer()
                                    .set(trapKey, PersistentDataType.LONG, v.id);
                        });
        Interaction hitbox =
                w.spawn(
                        base,
                        Interaction.class,
                        i -> {
                            i.setVisibleByDefault(false);
                            i.setPersistent(false);
                            i.setInteractionWidth(0.9f);
                            i.setInteractionHeight(0.9f);
                            i.setResponsive(true);
                            i.getPersistentDataContainer()
                                    .set(trapKey, PersistentDataType.LONG, v.id);
                        });
        owner.showEntity(plugin, display);
        owner.showEntity(plugin, hitbox);
        v.display = display;
        v.hitbox = hitbox;
    }

    private static void despawn(View v) {
        ItemDisplay d = v.display;
        if (d != null) {
            d.remove();
        }
        Interaction h = v.hitbox;
        if (h != null) {
            h.remove();
        }
        v.display = null;
        v.hitbox = null;
    }

    private ItemStack look(ItemId item) {
        return api.content()
                .snapshot()
                .get(ItemDef.TYPE, item.id())
                .map(def -> api.items().create(def, 1))
                .orElseGet(() -> new ItemStack(Material.BARREL));
    }
}
