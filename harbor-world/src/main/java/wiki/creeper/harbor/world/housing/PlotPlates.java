package wiki.creeper.harbor.world.housing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.entity.Display;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.world.ChunkLoadEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.VisitPolicy;
import wiki.creeper.harbor.world.content.WorldBalance;

/**
 * Plot nameplates on the road in front of every plot (proposed): plot name, owner, likes, visits
 * and whether it is open, plus two lamp posts. The directory of all plots is re-read from the DB
 * every minute and shortly after a local change. Plates are non-persistent text displays spawned
 * when their chunk loads; the lamp posts are real blocks placed once on the road. Main thread.
 */
final class PlotPlates implements Listener {

    private final WorldKit kit;
    private final PlotStore store;
    private final Map<Long, ProfileRepository.PlateRow> rows = new HashMap<>();
    private final Map<Long, TextDisplay> plates = new HashMap<>();
    private boolean refreshQueued;

    PlotPlates(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    void start() {
        refresh();
        var _ = kit.tasks().timer(20 * 60, 20 * 60, this::refresh);
    }

    /** Re-reads the directory soon (debounced). */
    void touch() {
        if (refreshQueued) {
            return;
        }
        refreshQueued = true;
        var _ =
                kit.tasks()
                        .later(
                                40,
                                () -> {
                                    refreshQueued = false;
                                    refresh();
                                });
    }

    private void refresh() {
        if (world() == null) {
            return;
        }
        var _ =
                kit.api()
                        .database()
                        .async(ProfileRepository::plates)
                        .thenAcceptAsync(this::apply, kit.tasks().main());
    }

    private @Nullable World world() {
        return kit.bukkitWorld(store.worldId());
    }

    private void apply(List<ProfileRepository.PlateRow> fresh) {
        rows.clear();
        for (ProfileRepository.PlateRow r : fresh) {
            rows.put(r.plotId(), r);
        }
        World world = world();
        if (world == null) {
            return;
        }
        plates.entrySet().removeIf(e -> !e.getValue().isValid() || !rows.containsKey(e.getKey()));
        for (ProfileRepository.PlateRow r : fresh) {
            Location at = plateAt(world, r);
            if (world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)) {
                show(world, r);
            }
        }
    }

    @EventHandler
    public void onChunk(ChunkLoadEvent event) {
        World world = event.getWorld();
        if (!store.isHousingWorld(world)) {
            return;
        }
        int cx = event.getChunk().getX();
        int cz = event.getChunk().getZ();
        for (ProfileRepository.PlateRow r : rows.values()) {
            Location at = plateAt(world, r);
            if (at.getBlockX() >> 4 == cx && at.getBlockZ() >> 4 == cz) {
                // Spawn next tick: the chunk is still being set up during the event
                var _ = kit.tasks().later(1, () -> show(world, r));
            }
        }
    }

    /** Road row just south of the cell's yard, on the plot's center line. */
    private Location plateAt(World world, ProfileRepository.PlateRow r) {
        WorldBalance b = kit.balance();
        int cell = b.housingCell();
        int yardEnd = (cell - b.housingLargeSize()) / 2 + b.housingLargeSize();
        double x = (double) r.gridX() * cell + cell / 2.0;
        double z = (double) r.gridZ() * cell + yardEnd + 1.0;
        return new Location(world, x, b.housingFloorY() + 2.4, z, 180, 0);
    }

    private void show(World world, ProfileRepository.PlateRow r) {
        Location at = plateAt(world, r);
        lamps(world, at);
        Component text = text(r);
        TextDisplay plate = plates.get(r.plotId());
        if (plate != null && plate.isValid()) {
            plate.text(text);
            return;
        }
        plate =
                world.spawn(
                        at,
                        TextDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setBillboard(Display.Billboard.VERTICAL);
                            d.setShadowed(true);
                            d.setLineWidth(220);
                            d.setBackgroundColor(Color.fromARGB(110, 10, 20, 30));
                            d.setViewRange(0.6f);
                            d.text(text);
                        });
        plates.put(r.plotId(), plate);
    }

    private Component text(ProfileRepository.PlateRow r) {
        var msg = kit.api().messages();
        String name =
                r.name().isEmpty()
                        ? net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                                .plainText()
                                .serialize(
                                        msg.get(
                                                "world.housing.default_name",
                                                Placeholder.unparsed("owner", r.ownerName())))
                        : r.name();
        int level =
                ProfileRepository.progress(
                                kit.balance(),
                                r.name(),
                                r.greeting(),
                                r.tanks(),
                                r.size(),
                                r.visits(),
                                r.likes())
                        .level();
        return msg.get(
                r.policy() == VisitPolicy.PUBLIC
                        ? "world.housing.plate_open"
                        : "world.housing.plate_closed",
                Placeholder.unparsed("level", "" + level),
                Placeholder.component("badge", msg.get("world.housing.menu.badge.l" + level)),
                Placeholder.unparsed("name", name),
                Placeholder.unparsed("owner", r.ownerName()),
                Placeholder.unparsed("likes", String.valueOf(r.likes())),
                Placeholder.unparsed("visits", String.valueOf(r.visits())),
                Placeholder.component(
                        "policy", msg.get("world.housing.policy." + r.policy().key())));
    }

    /** Two lamp posts flanking the plate (placed once, only into air). */
    private static void lamps(World world, Location plate) {
        int y = plate.getBlockY() - 1;
        int z = plate.getBlockZ();
        for (int dx : new int[] {-3, 3}) {
            int x = (int) Math.floor(plate.getX()) + dx;
            Block base = world.getBlockAt(x, y, z);
            Block mid = base.getRelative(0, 1, 0);
            Block top = base.getRelative(0, 2, 0);
            if (base.getType().isAir() && mid.getType().isAir() && top.getType().isAir()) {
                base.setType(Material.SPRUCE_FENCE, false);
                mid.setType(Material.SPRUCE_FENCE, false);
                top.setType(Material.LANTERN, false);
            }
        }
    }
}
