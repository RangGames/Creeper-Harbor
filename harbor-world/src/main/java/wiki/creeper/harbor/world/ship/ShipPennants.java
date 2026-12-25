package wiki.creeper.harbor.world.ship;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.regex.Pattern;
import org.bukkit.Color;
import org.bukkit.entity.ItemDisplay;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FleetPixels;
import wiki.creeper.harbor.world.WorldKit;

/** Paint the existing animated flag display. No extra entities or per-tick badge lookups. */
final class ShipPennants {
    private static final Pattern GRID = Pattern.compile("(?:[0-9A-Fa-f]{6}|------){64}");
    private static final Map<String, Integer> CLOTH =
            Map.of(
                    "harbor:rig/ship/rowboat/flag", 0xA42524,
                    "harbor:rig/ship/harbor_trawler/flag", 0x254A96,
                    "harbor:rig/ship/starlight/flag", 0x245964,
                    "harbor:rig/ship/icebreaker/flag", 0x921E1E,
                    "harbor:rig/ship/ocean_explorer/sail", 0xFFFFFF,
                    "harbor:rig/ship/ocean_explorer/flag", 0x224F97);
    private final WorldKit kit;
    private final ShipFleet fleet;
    private boolean queued;
    private boolean loading;
    private boolean dirty;

    ShipPennants(WorldKit kit, ShipFleet fleet) {
        this.kit = kit;
        this.fleet = fleet;
    }

    void start() {
        kit.api()
                .bus()
                .subscribe(
                        FleetPixels.CHANGES, message -> kit.tasks().main().execute(this::request));
        var _ = kit.tasks().timer(1200, 1200, this::request);
    }

    void request() {
        if (loading) {
            dirty = true;
            return;
        }
        if (queued || fleet.afloatCount() == 0) return;
        queued = true;
        var _ = kit.tasks().later(2, this::refresh);
    }

    private void refresh() {
        queued = false;
        var boats = fleet.afloatList();
        List<UUID> owners =
                boats.stream()
                        .filter(a -> a.rig != null)
                        .map(a -> a.row.owner())
                        .distinct()
                        .toList();
        if (owners.isEmpty()) return;
        loading = true;
        var _ =
                kit.api()
                        .database()
                        .async(c -> read(c, owners))
                        .whenCompleteAsync(
                                (badges, error) -> {
                                    loading = false;
                                    if (dirty) {
                                        dirty = false;
                                        request();
                                        return;
                                    }
                                    if (error != null) {
                                        kit.log().warn("Could not refresh ship pennants", error);
                                        return;
                                    }
                                    for (var a : boats) {
                                        if (fleet.afloat(a.row.shipId()) == a && a.boat.isValid())
                                            paint(a, badges.get(a.row.owner()));
                                    }
                                },
                                kit.tasks().main());
    }

    private static Map<UUID, String> read(Connection c, List<UUID> owners) throws SQLException {
        Map<UUID, String> result = new HashMap<>();
        String params = String.join(",", Collections.nCopies(owners.size(), "?"));
        try (var ps =
                c.prepareStatement(
                        "SELECT m.uuid,f.badge FROM social_crew m JOIN social_fleet f ON f.id=m.fleet WHERE NOT f.closed AND m.uuid IN ("
                                + params
                                + ")")) {
            int i = 0;
            for (UUID owner : owners) ps.setObject(++i, owner);
            try (var rows = ps.executeQuery()) {
                while (rows.next()) {
                    String badge = rows.getString(2);
                    if (badge != null) result.put(rows.getObject(1, UUID.class), badge);
                }
            }
        } catch (SQLException ex) {
            if (ex.getErrorCode() != 1146) throw ex;
        }
        return result;
    }

    /** Row-major RGB cells, followed by the cloth tint used by the two margins. */
    static int[] colors(@Nullable String grid, int cloth) {
        if (grid == null
                || grid.length() != 384
                || !GRID.matcher(grid).matches()
                || grid.equals("------".repeat(64))) return new int[0];
        int[] rgb = new int[65];
        for (int i = 0; i < 64; i++) {
            int start = 6 * i;
            rgb[i] =
                    grid.charAt(start) == '-'
                            ? cloth
                            : Integer.parseInt(grid, start, start + 6, 16);
        }
        rgb[64] = cloth;
        return rgb;
    }

    private static void paint(Afloat a, @Nullable String grid) {
        var rig = a.rig;
        if (rig == null || !rig.isValid()) return;
        for (var entity : rig.entities()) {
            if (!(entity instanceof ItemDisplay display)) continue;
            var stack = display.getItemStack();
            if (stack.isEmpty()) continue;
            var model = stack.getData(DataComponentTypes.ITEM_MODEL);
            if (model == null) continue;
            Integer cloth = CLOTH.get(model.asString());
            if (cloth == null) continue;
            var key = DataComponentTypes.CUSTOM_MODEL_DATA;
            var old = stack.getData(key);
            if (old != null && !old.strings().equals(List.of("fleet_badge"))) continue;
            int[] rgb = colors(grid, cloth);
            if (rgb.length == 0) {
                if (old == null) continue;
                stack.resetData(key);
            } else {
                var data = CustomModelData.customModelData().addString("fleet_badge");
                for (int color : rgb) data.addColor(Color.fromRGB(color));
                var next = data.build();
                if (old != null && next.colors().equals(old.colors())) continue;
                stack.setData(key, next);
            }
            display.setItemStack(stack);
        }
    }
}
