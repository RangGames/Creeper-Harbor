package wiki.creeper.harbor.fishing.present;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;

/** Main-thread, private visual only. The catch has already been awarded. */
final class FishPickups {
    private record Flight(ItemDisplay display, Location from, int start) {}

    private final Map<UUID, Flight> active = new HashMap<>();
    private final Plugin plugin;

    FishPickups(Plugin plugin) {
        this.plugin = plugin;
    }

    void start(Player player, Location spot, ItemStack visual) {
        var world = player.getWorld();
        if (!player.isOnline()
                || !world.isChunkLoaded(spot.getBlockX() >> 4, spot.getBlockZ() >> 4)) return;
        Location from = spot.clone().add(0, .12, 0);
        var display =
                world.spawn(
                        from,
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setVisibleByDefault(false);
                            d.setBillboard(Display.Billboard.CENTER);
                            d.setBrightness(new Display.Brightness(15, 15));
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.GROUND);
                            d.setItemStack(visual);
                            d.setTeleportDuration(2);
                        });
        var previous =
                active.put(
                        player.getUniqueId(), new Flight(display, from, Bukkit.getCurrentTick()));
        if (previous != null) previous.display().remove();
        player.showEntity(plugin, display);
        player.spawnParticle(Particle.SPLASH, from, 8, .14, .06, .14, .04);
    }

    void tick() {
        if (active.isEmpty()) return;
        active.entrySet()
                .removeIf(
                        entry -> {
                            var player = Bukkit.getPlayer(entry.getKey());
                            var flight = entry.getValue();
                            var d = flight.display();
                            var from = flight.from();
                            int age = Bukkit.getCurrentTick() - flight.start();
                            if (player == null
                                    || player.isDead()
                                    || !d.isValid()
                                    || age >= 16
                                    || !player.getWorld().equals(from.getWorld())
                                    || player.getEyeLocation().distanceSquared(from) > 64 * 64) {
                                d.remove();
                                return true;
                            }
                            // Allow two ticks for client interpolation after reaching the hand.
                            double t = Math.min(1, age / 14.0);
                            var delta =
                                    CatchFlight.hand(player).toVector().subtract(from.toVector());
                            var at =
                                    from.clone()
                                            .add(delta.multiply(t * t))
                                            .add(0, 4.8 * t * (1 - t), 0);
                            if (!at.getWorld()
                                            .isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                                    || !d.teleport(at)) {
                                d.remove();
                                return true;
                            }
                            player.spawnParticle(Particle.END_ROD, at, 2, .04, .04, .04, .002);
                            return false;
                        });
    }

    void close() {
        for (var flight : active.values()) flight.display().remove();
        active.clear();
    }
}
