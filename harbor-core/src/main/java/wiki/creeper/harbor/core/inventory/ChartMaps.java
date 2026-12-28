package wiki.creeper.harbor.core.inventory;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.MapId;
import java.awt.Color;
import java.awt.image.BufferedImage;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.map.MapCanvas;
import org.bukkit.map.MapRenderer;
import org.bukkit.map.MapView;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.core.api.ChartMapSource;
import wiki.creeper.harbor.core.api.ContentNames;
import wiki.creeper.harbor.core.task.Tasks;

/** Map numbers and renderers are local to a backend. Only the tagged region travels. */
final class ChartMaps {
    private static final NamespacedKey REGION = new NamespacedKey("harbor-world", "chart_region");
    private static final NamespacedKey ITEM = new NamespacedKey("harbor", "id");
    private final Map<RegionId, MapView> previews = new HashMap<>();
    private final Map<UUID, Map<RegionId, MapCanvas>> drawn = new HashMap<>();
    private final Supplier<ContentSnapshot> content;
    private final Tasks tasks;
    private final Logger log;

    ChartMaps(Supplier<ContentSnapshot> content, Tasks tasks, Logger log) {
        this.content = content;
        this.tasks = tasks;
        this.log = log;
    }

    private static NamespacedKey key(RegionId id) {
        return new NamespacedKey(
                "harbor", "chart_preview/" + id.id().namespace() + "/" + id.id().path());
    }

    private @Nullable RegionId region(@Nullable ItemStack stack) {
        if (stack == null || stack.getType() != Material.FILLED_MAP) return null;
        var tags = stack.getPersistentDataContainer();
        if (!"harbor:item/tool/sea_chart".equals(tags.get(ITEM, PersistentDataType.STRING)))
            return null;
        String raw = tags.get(REGION, PersistentDataType.STRING);
        if (raw == null) return null;
        return HarborId.tryParse(raw)
                .flatMap(id -> content.get().get(RegionDef.TYPE, id))
                .map(RegionDef::id)
                .orElse(null);
    }

    void forget(UUID uuid) {
        drawn.remove(uuid);
    }

    void bind(Player player) {
        forget(player.getUniqueId());
        ChartMapSource source = Bukkit.getServicesManager().load(ChartMapSource.class);
        Map<RegionId, MapView> views = new HashMap<>();
        for (Inventory inventory :
                java.util.List.of(player.getInventory(), player.getEnderChest())) {
            for (int i = 0; i < inventory.getSize(); i++) {
                ItemStack stack = inventory.getItem(i);
                if (stack == null) continue;
                try {
                    RegionId id = region(stack);
                    if (id == null) continue;
                    MapView view =
                            views.computeIfAbsent(
                                    id,
                                    r -> {
                                        MapView live = source == null ? null : source.localView(r);
                                        return live != null
                                                ? live
                                                : previews.computeIfAbsent(r, this::preview);
                                    });
                    MapId current = stack.getData(DataComponentTypes.MAP_ID);
                    if (current == null || current.id() != view.getId()) {
                        stack.setData(DataComponentTypes.MAP_ID, MapId.mapId(view.getId()));
                        inventory.setItem(i, stack);
                    }
                } catch (RuntimeException e) {
                    log.warn("해도 연결 실패: {} slot {}", player.getUniqueId(), i, e);
                }
            }
        }
        if (!views.isEmpty()) {
            var _ =
                    tasks.sync(
                            () -> {
                                if (player.isOnline()) views.values().forEach(player::sendMap);
                            });
        }
    }

    // Capture once per region after closing the inventory and before serializing player PDC.
    void capture(Player player) {
        ChartMapSource source = Bukkit.getServicesManager().load(ChartMapSource.class);
        if (source == null) return;
        Set<RegionId> seen = new HashSet<>();
        for (Inventory inventory :
                java.util.List.of(player.getInventory(), player.getEnderChest())) {
            for (ItemStack stack : inventory.getContents()) {
                try {
                    RegionId id = region(stack);
                    if (id == null || !seen.add(id)) continue;
                    int[] rgb = source.picture(player.getUniqueId(), id);
                    if (rgb != null)
                        player.getPersistentDataContainer()
                                .set(
                                        key(id),
                                        PersistentDataType.BYTE_ARRAY,
                                        ChartPicture.encode(rgb));
                } catch (RuntimeException e) {
                    log.warn("해도 미리보기 저장 실패: {}", player.getUniqueId(), e);
                }
            }
        }
    }

    private MapView preview(RegionId id) {
        var world = Bukkit.getWorlds().getFirst();
        var data = world.getPersistentDataContainer();
        Integer saved = data.get(key(id), PersistentDataType.INTEGER);
        MapView view = saved == null ? null : Bukkit.getMap(saved);
        if (view == null) {
            view = Bukkit.createMap(world);
            data.set(key(id), PersistentDataType.INTEGER, view.getId());
        }
        for (var renderer : java.util.List.copyOf(view.getRenderers()))
            view.removeRenderer(renderer);
        view.setTrackingPosition(false);
        view.setLocked(true);
        view.addRenderer(
                new MapRenderer(true) {
                    @Override
                    public boolean isExplorerMap() {
                        return false;
                    }

                    @Override
                    public void render(MapView map, MapCanvas canvas, Player viewer) {
                        var previous =
                                drawn.computeIfAbsent(
                                        viewer.getUniqueId(), ignored -> new HashMap<>());
                        if (canvas.equals(previous.get(id))) return;
                        var image =
                                new BufferedImage(
                                        ChartPicture.SIZE,
                                        ChartPicture.SIZE,
                                        BufferedImage.TYPE_INT_RGB);
                        byte[] bytes =
                                viewer.getPersistentDataContainer()
                                        .get(key(id), PersistentDataType.BYTE_ARRAY);
                        int[] pixels =
                                bytes == null ? null : ChartPicture.decode(bytes).orElse(null);
                        if (pixels != null) {
                            image.setRGB(
                                    0,
                                    0,
                                    ChartPicture.SIZE,
                                    ChartPicture.SIZE,
                                    pixels,
                                    0,
                                    ChartPicture.SIZE);
                        } else {
                            // A legacy chart has no preview until the owner's next visit to its
                            // home server.
                            var g = image.createGraphics();
                            try {
                                g.setColor(new Color(0xf7e9a3));
                                g.fillRect(0, 0, 128, 128);
                                g.setColor(new Color(0x645432));
                                g.drawRect(4, 4, 119, 119);
                                String label =
                                        content.get()
                                                .get(RegionDef.TYPE, id.id())
                                                .map(RegionDef::name)
                                                .orElseGet(() -> ContentNames.plain(id.id()));
                                g.drawString(
                                        label,
                                        Math.max(
                                                6,
                                                (128 - g.getFontMetrics().stringWidth(label)) / 2),
                                        68);
                            } finally {
                                g.dispose();
                            }
                        }
                        canvas.drawImage(0, 0, image);
                        previous.put(id, canvas);
                    }
                });
        return view;
    }
}
