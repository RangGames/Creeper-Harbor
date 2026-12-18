package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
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
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;

/** Small, short-lived forge particles in the body frame, independent of head rotation. */
public final class ForgeGlow {
    private ForgeGlow() {}

    private static int rgb(int level) {
        return level == 0 ? 0xAAAAAA : level <= 5 ? 0x75FFCA : 0xCCF3FF;
    }

    static int clusters(int level) {
        return level == 0 ? 0 : 2 + level / 3;
    }

    static int density(int level, boolean busy) {
        int full = 3 * (3 + level / 3);
        return busy ? full / 6 : full;
    }

    // The net grip spans both sides of the palm. Rod grips end near the reel.
    static double gripOffset(boolean rod, double t) {
        return rod ? -.14 + .32 * t : -.21 + .47 * t;
    }

    // Shared allowance per viewer, separate from their own tool.
    static int remoteClusters(double distanceSquared, int remaining, boolean busy) {
        if (busy || distanceSquared > 144) return 0;
        return Math.min(remaining, distanceSquared <= 36 ? 2 : 1);
    }

    static Component label(int level) {
        return Component.text("+" + level, TextColor.color(rgb(level)));
    }

    static void markNet(HarborApi api, ItemStack net, Component baseName, int level) {
        ForgeRod.set(net, level, 0, 0);
        api.items().refreshWeapon(net);
        net.setData(
                DataComponentTypes.ITEM_NAME,
                baseName.append(Component.space()).append(label(level)));
        net.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
    }

    /** Upgrade old stacks as they enter the inventory or hand. */
    public static boolean sync(ItemStack tool) {
        int level = ForgeRod.level(tool);
        if (level == 0) return false;
        boolean changed = false;
        var key = DataComponentTypes.CUSTOM_MODEL_DATA;
        var old = tool.getData(key);
        if (old != null
                && !old.strings().isEmpty()
                && old.strings().getFirst().startsWith("harbor:forge_")) {
            if (old.strings().size() == 1
                    && old.colors().size() <= 1
                    && old.flags().isEmpty()
                    && old.floats().isEmpty()) {
                tool.resetData(key);
            } else {
                var data =
                        CustomModelData.customModelData()
                                .addFloats(old.floats())
                                .addFlags(old.flags());
                data.addStrings(old.strings().subList(1, old.strings().size()));
                if (old.colors().size() > 1)
                    data.addColors(old.colors().subList(1, old.colors().size()));
                tool.setData(key, data.build());
            }
            changed = true;
        }
        // Replace only the suffix appended by earlier forge versions on existing nets.
        if (tool.getType() == Material.STICK) {
            var name = tool.getData(DataComponentTypes.ITEM_NAME);
            if (name != null
                    && !name.children().isEmpty()
                    && name.children().getLast()
                            instanceof net.kyori.adventure.text.TextComponent last
                    && last.content().startsWith("+" + level + " · ")) {
                changed = true;
                var children = new java.util.ArrayList<>(name.children());
                children.set(children.size() - 1, label(level));
                tool.setData(DataComponentTypes.ITEM_NAME, name.children(children));
            }
        }
        return changed;
    }

    public static void tick(HarborApi api) {
        int now = Bukkit.getCurrentTick();
        var online = new ArrayList<>(Bukkit.getOnlinePlayers());
        boolean busy = Bukkit.getTPS()[0] < 18.0;
        Map<Player, Integer> remaining = new HashMap<>();
        // Rotate priority so crowded areas do not always show the same tools.
        for (int n = 0; n < online.size(); n++) {
            var p = online.get(Math.floorMod(n + now / 4, online.size()));
            if (p.isDead()
                    || p.isInvisible()
                    || p.getGameMode() == GameMode.SPECTATOR
                    || p.isGliding()
                    || p.isSwimming()
                    || p.isSleeping()) continue;
            var tool = p.getInventory().getItemInMainHand();
            boolean rod = tool.getType() == Material.FISHING_ROD;
            if (!rod && tool.getType() != Material.STICK) continue;
            int level = ForgeRod.level(tool);
            if (level == 0
                    || !(api.items().read(tool).orElse(null) instanceof HarborItem.Plain item)
                    || (!rod && !RpgWeapon.isNet(item.id()))) continue;
            shine(p, rod, level, now, busy, remaining);
        }
    }

    // Approximate the resting arm and each tool's third-person display transform.
    // The server cannot read the client's animated wrist or active camera.
    private static void shine(
            Player p,
            boolean rod,
            int level,
            int tick,
            boolean busy,
            Map<Player, Integer> remaining) {
        var base = p.getLocation();
        if (base == null) return;

        double yaw = Math.toRadians(p.getBodyYaw());
        double sin = Math.sin(yaw), cos = Math.cos(yaw);
        double hand = p.getMainHand() == MainHand.RIGHT ? 1 : -1;
        double phase = Math.floorMod(tick + p.getEntityId(), 40) / 40.0;
        int points = clusters(level);
        Color tint = Color.fromRGB(rgb(level));
        var near = new Particle.DustOptions(tint, .19f);
        var far = new Particle.DustOptions(tint, .32f + .012f * level);
        double height = p.getHeight() - (p.isSneaking() ? .68 : .98);
        var positions = new org.bukkit.Location[points];
        for (int i = 0; i < points; i++) {
            double t = (phase + (double) i / points) % 1;
            double angle = 2 * Math.PI * t;
            double along = gripOffset(rod, t);
            double side = hand * (.375 + .028 * Math.cos(angle));
            double forward = .32 + along * (rod ? .82 : .95);
            double up = height + along * (rod ? .57 : .31) + .028 * Math.sin(angle);
            var at = base.clone().add(-cos * side - sin * forward, up, cos * forward - sin * side);
            positions[i] = at;
            // One packet per anchor. The client scatters the dust locally.
            p.spawnParticle(Particle.DUST, at, density(level, busy), .024, .032, .024, 0, near);
        }
        if (busy) return;
        for (var v : p.getWorld().getNearbyPlayers(base, 12)) {
            if (v.equals(p)) continue;
            int left = remaining.getOrDefault(v, 8);
            if (left == 0 || !v.canSee(p)) continue;
            var eye = v.getLocation();
            if (eye == null) continue;
            double d = eye.distanceSquared(base);
            if (d > 36 && ((tick / 4 + p.getEntityId()) & 1) != 0) continue;
            int count = remoteClusters(d, left, busy);
            if (count == 0) continue;
            remaining.put(v, left - count);
            for (int i = 0; i < count; i++) {
                var at = positions[i * points / count];
                v.spawnParticle(
                        Particle.DUST, at, d > 36 ? 6 : 9, .029, .036, .029, 0, d < 4 ? near : far);
            }
        }
    }
}
