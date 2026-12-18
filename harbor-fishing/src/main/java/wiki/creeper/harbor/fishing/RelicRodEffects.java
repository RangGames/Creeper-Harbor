package wiki.creeper.harbor.fishing;

import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.inventory.MainHand;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.fishing.forge.ForgeGlow;

/** Small ambient accents. Torch rods animate in the pack instead. */
record RelicRodEffects(HarborApi api) {
    void tick() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            if (player.isDead()
                    || player.isInvisible()
                    || player.getGameMode() == GameMode.SPECTATOR) continue;
            var held = player.getInventory().getItemInMainHand();
            // Mail and container transfers may replace the held stack without a slot event.
            if ((held.getType() == Material.STICK || held.getType() == Material.FISHING_ROD)
                    && ForgeGlow.sync(held)) player.getInventory().setItemInMainHand(held);
            if (held.getType() != Material.FISHING_ROD
                    || !(api.items().read(held).orElse(null) instanceof HarborItem.Plain item))
                continue;
            var profile = api.players().get(player.getUniqueId());
            if (profile.isPresent()) {
                switch (wiki.creeper.harbor.fishing.forge.Forge.style(profile.get())) {
                    case 1 -> emit(player, Particle.SPLASH);
                    case 2 -> emit(player, Particle.CHERRY_LEAVES);
                    case 3 -> emit(player, Particle.END_ROD);
                    default -> {}
                }
            }
            Particle particle =
                    switch (item.id().id().toString()) {
                        case "harbor:item/rod/relic_harbor" -> Particle.FALLING_WATER;
                        case "harbor:item/rod/relic_swamp" -> Particle.FIREFLY;
                        case "harbor:item/rod/relic_coral_isles" -> Particle.CHERRY_LEAVES;
                        case "harbor:item/rod/relic_frost_fjord" -> Particle.SNOWFLAKE;
                        case "harbor:item/rod/relic_void_sea" -> Particle.REVERSE_PORTAL;
                        default -> null;
                    };
            if (particle != null) emit(player, particle);
        }
    }

    private static void emit(Player player, Particle particle) {
        // Ambient style accents stay below the waist, away from the owner's camera.
        var at = player.getLocation();
        if (at == null) return;
        double yaw = Math.toRadians(player.getBodyYaw());
        double side = player.getMainHand() == MainHand.RIGHT ? .43 : -.43;
        at.add(-Math.cos(yaw) * side, .42, -Math.sin(yaw) * side);
        for (Player viewer : player.getWorld().getNearbyPlayers(at, 16)) {
            if (!viewer.equals(player) && viewer.canSee(player)) {
                viewer.spawnParticle(particle, at, 1, .025, .025, .025, .005);
            }
        }
    }
}
