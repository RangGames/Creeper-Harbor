package wiki.creeper.harbor.world.housing;

import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.function.BiConsumer;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.world.Icons;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.PlotInfo;

/** The owner chooses once. Each starter build and its completion marker share one chunk. */
enum IslandStyle {
    PALM(Material.JUNGLE_SAPLING),
    FISHER(Material.FISHING_ROD),
    CHERRY(Material.CHERRY_SAPLING),
    CORAL(Material.BUBBLE_CORAL_BLOCK),
    SNOW(Material.SNOWBALL),
    PIRATE(Material.BLACK_BANNER);
    private final Material icon;

    IslandStyle(Material icon) {
        this.icon = icon;
    }

    private static final String PREFIX = "world.housing.island.";

    static void choose(
            WorldKit kit,
            PlotStore store,
            Player p,
            PlotInfo plot,
            DockRequests requests,
            BiConsumer<Player, PlotInfo> move) {
        var msg = kit.api().messages();
        Menu menu = new Menu(msg.get(PREFIX + "title"), 4);
        int[] slots = {10, 13, 16, 19, 22, 25};
        int slotIndex = 0;
        for (IslandStyle style : values()) {
            String id = style.name().toLowerCase(Locale.ROOT);
            var name = msg.get(PREFIX + id);
            var detail = msg.get(PREFIX + id + "_detail");
            menu.button(
                    slots[slotIndex++],
                    Icons.of(style.icon, name, List.of(detail, msg.get(PREFIX + "hint"))),
                    e -> {
                        var answer = requests.begin(p.getUniqueId());
                        p.closeInventory();
                        kit.api()
                                .dialogs()
                                .confirm(
                                        p,
                                        msg.get(PREFIX + "confirm"),
                                        List.of(name, detail, msg.get(PREFIX + "once")),
                                        msg.get(PREFIX + "yes"),
                                        msg.get(PREFIX + "no"),
                                        ok -> {
                                            if (!answer.finish() || !p.isOnline()) return;
                                            if (!ok) {
                                                choose(kit, store, p, plot, requests, move);
                                                return;
                                            }
                                            settle(kit, store, p, plot, requests, move, id);
                                        });
                    });
        }
        menu.open(p);
    }

    private static void settle(
            WorldKit kit,
            PlotStore store,
            Player player,
            PlotInfo plot,
            DockRequests requests,
            BiConsumer<Player, PlotInfo> move,
            String id) {
        var saved = requests.begin(player.getUniqueId());
        var _ =
                store.settle(plot, id)
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (error != null) kit.log().error("섬 테마 저장 실패", error);
                                    if (!saved.finish() || !player.isOnline()) return;
                                    if (error != null
                                            || result == null
                                            || result.isEmpty()
                                            || result.get().info.theme().equals("default")) {
                                        kit.send(player, "world.housing.failed");
                                        return;
                                    }
                                    move.accept(player, result.get().info);
                                },
                                kit.tasks().main());
    }

    static void prepare(World world, PlotInfo plot, int y) {
        int cx = (plot.minX() + plot.maxX() + 1) / 2;
        int cz = (plot.minZ() + plot.maxZ() + 1) / 2;
        if (plot.theme().equals("default")) return;
        IslandStyle style = valueOf(plot.theme().toUpperCase(Locale.ROOT));
        int side = style == PIRATE ? 1 : -1;
        var data = world.getChunkAt((cx - 1) >> 4, (cz + side) >> 4).getPersistentDataContainer();
        var key = Objects.requireNonNull(NamespacedKey.fromString("harbor:island_starter"));
        if (data.has(key)) return;
        new Site(world, cx, y, cz).build(style);
        data.set(key, PersistentDataType.STRING, plot.theme());
    }

    private record Site(World world, int x, int y, int z) {
        void put(int u, int h, int v, Material m) {
            var block = world.getBlockAt(x + u, y + h, z + v);
            if (block.getType().isAir() || block.getType() == Material.WATER)
                block.setType(m, false);
        }

        void build(IslandStyle style) {
            switch (style) {
                case PALM, CHERRY, SNOW -> tree(style);
                case FISHER -> {
                    for (int u = -7; u <= -2; u++)
                        for (int v = -6; v <= -2; v++) {
                            put(u, 1, v, Material.SPRUCE_PLANKS);
                            if ((u == -7 || u == -2) && (v == -6 || v == -2))
                                for (int i = 2; i < 5; i++) put(u, i, v, Material.SPRUCE_LOG);
                            put(u, 5, v, u % 2 == 0 ? Material.CYAN_WOOL : Material.WHITE_WOOL);
                        }
                    put(-6, 2, -5, Material.CRAFTING_TABLE);
                    put(-5, 2, -5, Material.LANTERN);
                    put(-3, 2, -5, Material.BARREL);
                    put(-4, 1, -1, Material.SPRUCE_SLAB);
                }
                case CORAL -> {
                    Material[] reef = {
                        Material.TUBE_CORAL_BLOCK,
                        Material.FIRE_CORAL_BLOCK,
                        Material.BRAIN_CORAL_BLOCK,
                        Material.HORN_CORAL_BLOCK
                    };
                    for (int u = -13; u <= -6; u++)
                        for (int v = -13; v <= -4; v++) {
                            int floor = IslandLayout.height(u, v, x + u, z + v);
                            if (floor > -5 || floor < -10 || (u + v) % 3 == 0) continue;
                            for (int i = floor + 1; i <= -4; i++)
                                put(
                                        u,
                                        i,
                                        v,
                                        i == -4 ? reef[Math.floorMod(u - v, 4)] : Material.CALCITE);
                        }
                }
                case PIRATE -> {
                    for (int v = 6; v <= 14; v++) {
                        int width = Math.min(2, Math.min(v - 6, 14 - v));
                        for (int u = -9 - width; u <= -9 + width; u++) {
                            put(u, -2, v, Material.DARK_OAK_PLANKS);
                            put(u, -1, v, Material.DARK_OAK_PLANKS);
                            if (Math.abs(u + 9) == width) put(u, 0, v, Material.DARK_OAK_SLAB);
                        }
                    }
                    for (int i = 0; i <= 7; i++) put(-9, i, 10, Material.SPRUCE_LOG);
                    for (int i = 2; i <= 5; i++)
                        for (int a = -2; a <= 2; a++)
                            put(
                                    -9 + a,
                                    i,
                                    i == 3 ? 8 : 9,
                                    Math.abs(a) + Math.abs(i - 4) <= 1
                                            ? Material.WHITE_WOOL
                                            : Material.BLACK_WOOL);
                    put(-8, 7, 10, Material.RED_WOOL);
                    put(-7, 7, 10, Material.RED_WOOL);
                    put(-9, 1, 14, Material.LANTERN);
                }
            }
        }

        void tree(IslandStyle style) {
            boolean palm = style == PALM;
            boolean snow = style == SNOW;
            Material trunk =
                    palm ? Material.JUNGLE_LOG : snow ? Material.SPRUCE_LOG : Material.CHERRY_LOG;
            Material leaf =
                    palm
                            ? Material.JUNGLE_LEAVES
                            : snow ? Material.SPRUCE_LEAVES : Material.CHERRY_LEAVES;
            for (int i = 1; i <= 6; i++) put(palm && i < 4 ? -6 : -5, i, -5, trunk);
            if (palm) put(-6, 4, -5, trunk);
            for (int a = -3; a <= 3; a++)
                for (int b = -3; b <= 3; b++) {
                    int d = Math.abs(a) + Math.abs(b);
                    if (snow && d <= 3) put(-5 + a, 1, -5 + b, Material.SNOW);
                    if (palm) {
                        if (a * b == 0 || (Math.abs(a) == Math.abs(b) && d <= 4))
                            put(-5 + a, d == 0 ? 7 : d <= 2 ? 6 : 5, -5 + b, leaf);
                    } else
                        for (int i = 3; i <= 7; i++) {
                            if (d <= (snow ? (8 - i) / 2 : (i == 3 || i == 7 ? 1 : 3)))
                                put(-5 + a, i, -5 + b, leaf);
                        }
                }
        }
    }
}
