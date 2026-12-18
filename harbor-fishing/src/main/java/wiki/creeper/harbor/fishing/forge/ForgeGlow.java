package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import org.bukkit.Bukkit;
import org.bukkit.Color;
import org.bukkit.GameMode;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.MainHand;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.StarterTools;

/** A small moving highlight along the held tool, independent of the rod skin. */
public record ForgeGlow(HarborApi api) {
    private static final int[] COLORS = {
        0xAAAAAA, 0xCCF3FF, 0x75FFCA, 0x18ECFF, 0x488DFF, 0xA16BFF, 0xF752FF, 0xFF4386, 0xFF442E,
        0xFF982B, 0xFFDF50
    };
    private static final String[] NAMES = {
        "없음", "은빛", "비취빛", "청록빛", "푸른빛", "보랏빛", "자홍빛", "장밋빛", "진홍빛", "주황빛", "황금빛"
    };

    static Component label(int level) {
        return Component.text("+" + level + " · " + NAMES[level], TextColor.color(COLORS[level]));
    }

    static void markNet(ItemStack net, Component baseName, int level) {
        ForgeRod.set(net, level, 0, 0);
        net.setData(
                DataComponentTypes.ITEM_NAME,
                baseName.append(Component.space()).append(label(level)));
        net.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
    }

    public void tick() {
        int tick = Bukkit.getCurrentTick();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (p.isDead() || p.isInvisible() || p.getGameMode() == GameMode.SPECTATOR) continue;
            var held = p.getInventory().getItemInMainHand();
            boolean rod = held.getType() == Material.FISHING_ROD;
            if (!rod && held.getType() != Material.STICK) continue;
            int level = ForgeRod.level(held);
            if (level == 0
                    || !(api.items().read(held).orElse(null) instanceof HarborItem.Plain item)
                    || (!rod && !StarterTools.NET.equals(item.id()))) continue;
            shine(p, level, rod, tick);
        }
    }

    private static void shine(Player p, int level, boolean rod, int tick) {
        var hand = p.getEyeLocation();
        hand.setPitch(Math.clamp(hand.getPitch(), -40f, 55f));
        var forward = hand.getDirection();
        double yaw = Math.toRadians(hand.getYaw());
        var right = new Vector(-Math.cos(yaw), 0, -Math.sin(yaw));
        var up = right.clone().crossProduct(forward);
        hand.add(right.clone().multiply(p.getMainHand() == MainHand.RIGHT ? .37 : -.37))
                .add(forward.clone().multiply(.42))
                .subtract(0, .58, 0);
        var axis = forward.clone().multiply(.78).add(up.clone().multiply(.63));
        var normal = right.clone().crossProduct(axis);
        var viewers = p.getWorld().getNearbyPlayers(hand, 18, v -> v.equals(p) || v.canSee(p));
        if (viewers.isEmpty()) return;
        var dust = new Particle.DustOptions(Color.fromRGB(COLORS[level]), .45f + .055f * level);
        int points = 1 + level / 3;
        double phase = Math.floorMod(tick, 40) / 40.0;
        for (int i = 0; i < points; i++) {
            double t = (phase + (double) i / points) % 1;
            double angle = 2 * Math.PI * (t + phase);
            double radius = .018 + .006 * level;
            var at =
                    hand.clone()
                            .add(axis.clone().multiply((.16 + .84 * t) * (rod ? 1.04 : .72)))
                            .add(right.clone().multiply(radius * Math.cos(angle)))
                            .add(normal.clone().multiply(radius * Math.sin(angle)));
            for (var v : viewers) v.spawnParticle(Particle.DUST, at, 1, .012, .012, .012, 0, dust);
        }
        if (level >= 5 && (tick / 4) % (level == 10 ? 1 : level >= 8 ? 2 : 4) == 0) {
            var tip = hand.add(axis.multiply(rod ? 1.04 : .72));
            for (var v : viewers)
                v.spawnParticle(Particle.END_ROD, tip, level == 10 ? 2 : 1, .04, .04, .04, .008);
        }
    }
}
