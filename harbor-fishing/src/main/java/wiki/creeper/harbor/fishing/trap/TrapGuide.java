package wiki.creeper.harbor.fishing.trap;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.ShadowColor;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Levelled;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.fishing.session.FishingManager;

/**
 * A private marker while holding a trap. Right-click starts directions without changing quest
 * state.
 */
final class TrapGuide {
    private final Plugin plugin;
    private final HarborApi api;
    private final FishingManager fishing;
    private final TrapManager traps;
    private final TrapViews views;
    private final Map<UUID, Marker> markers = new HashMap<>();
    private final Set<UUID> navigating = new HashSet<>();

    TrapGuide(
            Plugin plugin,
            HarborApi api,
            FishingManager fishing,
            TrapManager traps,
            TrapViews views) {
        this.plugin = plugin;
        this.api = api;
        this.fishing = fishing;
        this.traps = traps;
        this.views = views;
    }

    private record Marker(Block water, ItemDisplay display, Interaction hit) {
        void remove() {
            hit.remove();
            display.remove();
        }
    }

    void clear(UUID owner) {
        navigating.remove(owner);
        hide(owner);
    }

    private void hide(UUID owner) {
        Marker marker = markers.remove(owner);
        if (marker != null) marker.remove();
    }

    void shutdown() {
        markers.values().forEach(Marker::remove);
        markers.clear();
        navigating.clear();
    }

    void start(Player player) {
        navigating.add(player.getUniqueId());
        refresh(player);
    }

    void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            var stack = player.getInventory().getItemInMainHand();
            if (player.getGameMode() != GameMode.SPECTATOR
                    && stack.getType() == Material.BARREL
                    && traps.fishingItem(stack)
                            .filter(d -> d.type() == ItemDef.Type.TRAP)
                            .isPresent()) {
                refresh(player);
            } else clear(player.getUniqueId());
        }
    }

    private void refresh(Player player) {
        UUID owner = player.getUniqueId();
        Location at = player.getLocation();
        if (at == null) {
            clear(owner);
            return;
        }
        World world = player.getWorld();
        var region = fishing.regionAt(at).orElse(null);
        var buoy =
                region == null
                        ? null
                        : TrapBlocks.nearest(
                                region.trapZone(),
                                at.getX(),
                                at.getZ(),
                                Double.POSITIVE_INFINITY,
                                p ->
                                        !views.occupied(
                                                owner,
                                                world.getName(),
                                                (int) Math.floor(p.x()),
                                                (int) Math.floor(p.z())));
        if (buoy == null) {
            if (navigating.contains(owner))
                api.ui().actionBar(player, api.messages().get("fishing.trap.not_zone"));
            clear(owner);
            return;
        }
        int x = (int) Math.floor(buoy.x()), z = (int) Math.floor(buoy.z());
        double dx = buoy.x() - at.getX(), dz = buoy.z() - at.getZ();
        double distance = Math.hypot(dx, dz);
        var balance = traps.balance();
        if (distance <= balance.balance().number("fishing.trap.buoy_view_m", 48)
                && world.isChunkLoaded(x >> 4, z >> 4)) {
            show(player, world, x, z);
        } else hide(owner);
        if (!navigating.contains(owner)) return;
        Component text =
                ClickHints.text(
                        "통발 부표  X "
                                + x
                                + "  Z "
                                + z
                                + "  ·  "
                                + Math.round(distance)
                                + "m  ·  부표 또는 수면 우클릭",
                        NamedTextColor.AQUA);
        if (distance > balance.trapBuoyRadius()) {
            text =
                    arrow(
                            text,
                            direction(dx, dz, at.getYaw()),
                            ItemModels.enabled(balance.balance()));
        }
        api.ui().actionBar(player, text);
    }

    static int direction(double dx, double dz, double yaw) {
        return Math.floorMod(Math.round((Math.toDegrees(Math.atan2(-dx, dz)) - yaw) / 45.0), 8);
    }

    /** Same zero-width overlay and eight clockwise frames as the quest waypoint font. */
    static Component arrow(Component text, int direction, boolean pack) {
        if (!pack)
            return Component.text(
                            "↑↗→↘↓↙←↖".substring(direction, direction + 1) + " ",
                            NamedTextColor.AQUA)
                    .append(text);
        int lead = Math.round(GlyphText.width(text) / 2f) - 8;
        String glyphs =
                GlyphText.space(lead)
                        + (char) (0xe220 + (direction + 3) % 8)
                        + GlyphText.space(-lead - 17);
        return Component.empty()
                .append(
                        Component.text(glyphs, NamedTextColor.WHITE)
                                .font(GlyphText.SPACE_FONT)
                                .shadowColor(ShadowColor.none()))
                .append(text);
    }

    private static boolean surface(Block block) {
        return block.getType() == Material.WATER
                && block.getBlockData() instanceof Levelled level
                && level.getLevel() == 0
                && block.getRelative(0, 1, 0).getType().isAir();
    }

    private void show(Player player, World world, int x, int z) {
        UUID owner = player.getUniqueId();
        Marker old = markers.get(owner);
        if (old != null
                && old.water.getWorld().equals(world)
                && old.water.getX() == x
                && old.water.getZ() == z
                && old.display.isValid()
                && old.hit.isValid()
                && surface(old.water)) return;
        hide(owner);
        // The Nether fishing pool is below the roof. Only inspect an already loaded column.
        int top = Math.min(world.getHighestBlockYAt(x, z), world.getMaxHeight() - 2);
        for (int y = top; y >= world.getMinHeight(); y--) {
            Block water = world.getBlockAt(x, y, z);
            if (!surface(water)) continue;
            Location base = water.getLocation().add(.5, 1, .5);
            ItemStack look = new ItemStack(Material.LANTERN);
            ItemModels.apply(look, "harbor:decor/buoy", api.content().snapshot());
            ItemDisplay display =
                    world.spawn(
                            base.clone().add(0, .5, 0),
                            ItemDisplay.class,
                            d -> {
                                d.setPersistent(false);
                                d.setVisibleByDefault(false);
                                d.setItemStack(look);
                                d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                                d.setGlowing(true);
                            });
            Interaction hit =
                    world.spawn(
                            base,
                            Interaction.class,
                            h -> {
                                h.setPersistent(false);
                                h.setVisibleByDefault(false);
                                h.setInteractionWidth(.8f);
                                h.setInteractionHeight(1f);
                            });
            markers.put(owner, new Marker(water, display, hit));
            player.showEntity(plugin, display);
            player.showEntity(plugin, hit);
            return;
        }
    }

    @Nullable Block clicked(Player player, Entity entity) {
        Marker marker = markers.get(player.getUniqueId());
        if (marker == null
                || !marker.hit.equals(entity)
                || !entity.isValid()
                || !player.getWorld().equals(entity.getWorld())
                || !surface(marker.water)) return null;
        return marker.water;
    }
}
