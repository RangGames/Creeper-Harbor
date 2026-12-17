package wiki.creeper.harbor.social.gather;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import wiki.creeper.harbor.social.gather.GatherRules.Kind;

/** Shared gathering cues. The pickup is a display, never a collectible entity. */
final class GatherEffects {
    private record Pickup(ItemDisplay display, Location from, int start, boolean rare) {}

    private final Map<UUID, Pickup> pickups = new HashMap<>();

    private static Location surface(Harvest harvest) {
        var block = harvest.site();
        return block.getLocation().add(.5, block.getType().isSolid() ? 1.07 : .55, .5);
    }

    private static java.util.List<Player> viewers(Player owner, Location at) {
        var viewers = new java.util.ArrayList<Player>();
        viewers.add(owner);
        for (Player other : owner.getWorld().getNearbyPlayers(at, 48)) {
            if (!other.equals(owner) && other.canSee(owner)) viewers.add(other);
        }
        return viewers;
    }

    static void stroke(Player player, Harvest harvest, float progress) {
        Location at = surface(harvest);
        float pitch = .85f + .5f * progress;
        if (progress > 0) player.swingMainHand();
        Sound sound =
                switch (harvest.kind()) {
                    case GRASS -> Sound.BLOCK_GRASS_HIT;
                    case LEAF -> Sound.BLOCK_AZALEA_LEAVES_HIT;
                    case DIVE -> Sound.BLOCK_BUBBLE_COLUMN_BUBBLE_POP;
                    case FLAT -> Sound.BLOCK_MUD_HIT;
                };
        player.playSound(at, sound, .7f, pitch);
        if (harvest.kind() == Kind.DIVE) {
            for (Player viewer : viewers(player, at))
                viewer.spawnParticle(Particle.BUBBLE, at, 9, .2, .1, .2, .045);
        } else {
            var debris =
                    switch (harvest.kind()) {
                        case FLAT -> Material.MUD.createBlockData();
                        case GRASS -> Material.GRASS_BLOCK.createBlockData();
                        default -> harvest.site().getBlockData();
                    };
            for (Player viewer : viewers(player, at)) {
                viewer.spawnParticle(Particle.BLOCK, at, 9, .22, .08, .22, .08, debris);
                viewer.spawnParticle(
                        harvest.kind() == Kind.FLAT ? Particle.SPLASH : Particle.HAPPY_VILLAGER,
                        at,
                        3,
                        .23,
                        .1,
                        .23,
                        .04);
            }
        }
        player.playSound(at, Sound.ITEM_BRUSH_BRUSHING_GENERIC, .35f, pitch);
    }

    void success(Plugin plugin, Player player, Harvest harvest, ItemStack item, boolean rare) {
        clear(player.getUniqueId());
        Location at = surface(harvest);
        player.playSound(at, Sound.BLOCK_NOTE_BLOCK_PLING, .5f, rare ? 1.5f : 1.12f);
        var audience = viewers(player, at);
        if (rare) {
            player.playSound(at, Sound.BLOCK_AMETHYST_BLOCK_CHIME, .85f, 1.45f);
            for (Player viewer : audience)
                viewer.spawnParticle(Particle.FIREWORK, at, 14, .16, .14, .16, .12);
        }
        var dust = new Particle.DustOptions(Color.fromRGB(rare ? 0xffd351 : 0xb6ef72), .85f);
        for (Player viewer : audience)
            for (int i = 0; i < 14; i++) {
                double angle = Math.PI * i / 7;
                viewer.spawnParticle(
                        Particle.DUST,
                        at.clone().add(.42 * Math.cos(angle), .12, .42 * Math.sin(angle)),
                        1,
                        dust);
            }
        ItemDisplay display =
                at.getWorld()
                        .spawn(
                                at,
                                ItemDisplay.class,
                                d -> {
                                    d.setVisibleByDefault(false);
                                    d.setPersistent(false);
                                    d.setBrightness(new Display.Brightness(15, 15));
                                    d.setBillboard(Display.Billboard.CENTER);
                                    d.setItemDisplayTransform(
                                            ItemDisplay.ItemDisplayTransform.GROUND);
                                    d.setItemStack(item);
                                    d.setTeleportDuration(2);
                                });
        for (Player viewer : audience) viewer.showEntity(plugin, display);
        pickups.put(player.getUniqueId(), new Pickup(display, at, Bukkit.getCurrentTick(), rare));
    }

    void tick() {
        if (pickups.isEmpty()) return;
        pickups.entrySet()
                .removeIf(
                        entry -> {
                            Pickup pickup = entry.getValue();
                            var d = pickup.display();
                            Player player = Bukkit.getPlayer(entry.getKey());
                            if (player == null
                                    || !d.isValid()
                                    || !player.getWorld().equals(pickup.from().getWorld())) {
                                d.remove();
                                return true;
                            }
                            int age = Bukkit.getCurrentTick() - pickup.start();
                            if (age >= 14) {
                                d.remove();
                                player.playSound(
                                        player.getEyeLocation(),
                                        Sound.ENTITY_ITEM_PICKUP,
                                        .55f,
                                        pickup.rare() ? 1.55f : 1.2f);
                                return true;
                            }
                            double t = age / 14.0;
                            var from = pickup.from();
                            var to = player.getEyeLocation().subtract(0, .5, 0);
                            var point =
                                    from.clone()
                                            .add(
                                                    to.toVector()
                                                            .subtract(from.toVector())
                                                            .multiply(t * t))
                                            .add(0, 3.4 * t * (1 - t), 0);
                            if (!d.teleport(point)) {
                                d.remove();
                                return true;
                            }
                            for (Player viewer : d.getTrackedBy())
                                viewer.spawnParticle(
                                        pickup.rare() ? Particle.WAX_ON : Particle.END_ROD,
                                        point,
                                        2,
                                        .05,
                                        .05,
                                        .05,
                                        .005);
                            return false;
                        });
    }

    void clear(UUID id) {
        var pickup = pickups.remove(id);
        if (pickup != null) pickup.display().remove();
    }

    void close() {
        pickups.values().forEach(p -> p.display().remove());
        pickups.clear();
    }
}
