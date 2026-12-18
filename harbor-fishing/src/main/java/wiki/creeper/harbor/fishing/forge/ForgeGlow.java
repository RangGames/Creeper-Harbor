package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.concurrent.ThreadLocalRandom;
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
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;

/** Small, short-lived forge particles in the body frame, independent of head rotation. */
public final class ForgeGlow {
    private ForgeGlow() {}

    private static int rgb(int level) {
        return level == 0 ? 0xAAAAAA : level <= 5 ? 0x75FFCA : 0xCCF3FF;
    }

    // Jitter the three boundaries of a four-tick budget without accumulating timing drift.
    static int sparkCount(int level, boolean busy, int tick, int entityId) {
        if (level == 0) return 0;
        int tier = level / 3;
        int budget = (2 + tier) * (busy ? (3 + tier) / 2 : 3 * (3 + tier));
        var random = new SplittableRandom(((long) entityId << 32) ^ (tick >>> 2));
        int previous = 0;
        for (int i = 0; i < 3; i++) {
            int next = (int) Math.round(budget * (i + 1 + random.nextDouble(-.27, .27)) / 4);
            if (i == (tick & 3)) return next - previous;
            previous = next;
        }
        return budget - previous;
    }

    // Space the rolls across batches so at most one accent flashes per tick.
    static float sparkSize(float roll, boolean moving, boolean busy) {
        if (busy) return .20f + .10f * roll;
        if (roll < .5f) return .20f + .20f * roll;
        if (roll < .85f) return .35f + (.15f / .35f) * (roll - .5f);
        return (moving ? .40f : .55f) + (roll - .85f);
    }

    // ENTITY_EFFECT is translucent. Encode size in alpha for the pack's particle shader.
    static Color sparkColor(int level, float size, boolean sky) {
        // Reserve 100..150 for the sky pass, retaining 20..70 for the original profile.
        int key = Math.round(100 * size) + (sky ? 80 : 0);
        return Color.fromARGB((key << 24) | rgb(level));
    }

    // Measure along a single axis through the palm, keeping the rim and upper guides clear.
    // The pressure rod spans model Y -4..12, the net spans 0..14, at 16 units per block.
    static double gripOffset(boolean rod, double t) {
        return rod ? -.55 + .94 * t : -.45 + .67 * t;
    }

    // ITEM rotates the arm forward 18 degrees before the third-person model transform.
    // The hand anchor sits 2 pixels ahead and 10 below the shoulder.
    private static final double ARM = Math.toRadians(18);
    private static final double ROD = ARM + Math.toRadians(16.83);
    private static final double PALM_FORWARD = (2 * Math.cos(ARM) + 10 * Math.sin(ARM)) / 16;
    private static final double PALM_RISE = (2 * Math.sin(ARM) + 10 * (1 - Math.cos(ARM))) / 16;

    static double gripHeight(double height, boolean sneaking, boolean rod, double along) {
        double palm = height - (sneaking ? .76 : 1.02) + PALM_RISE;
        return palm - (rod ? .075 : .077) + along * Math.sin(rod ? ROD : ARM);
    }

    static double gripForward(boolean rod, double along) {
        return PALM_FORWARD + along * Math.cos(rod ? ROD : ARM);
    }

    // Flatten only the net's vertical spread. The spell already rises as it brightens.
    static double normalOffset(boolean rod, double palm, double sine) {
        return (rod ? .052 + .042 * palm : .030 + .024 * palm) * sine;
    }

    // Shift the whole sampling pattern every tick. No gap or fixed point at the wrist.
    static double sampleAlong(boolean rod, int i, int samples, double phase, double jitter) {
        double t = phase + (i + jitter) / samples;
        return gripOffset(rod, t - Math.floor(t));
    }

    static int samples(int count, boolean busy) {
        return busy ? 1 : Math.min(3, 1 + count / 6);
    }

    // Stagger distant tools by viewer and owner. Near tools alternate four and five motes.
    static int remoteCount(double distanceSquared, int phase) {
        if (distanceSquared > 144) return 0;
        if (distanceSquared > 36) return (phase & 3) == 0 ? 3 : 0;
        return 4 + (phase & 1);
    }

    private static final TextColor LEVEL_COLOR = TextColor.color(0xCCF3FF);
    private static final java.util.regex.Pattern SUFFIX =
            java.util.regex.Pattern.compile("[+][0-9]+(?: · .*)?");

    static Component label(int level) {
        return Component.text("+" + level, LEVEL_COLOR);
    }

    static Component forgedName(Component name, int level) {
        var next = label(level);
        var parts = name.children();
        if (!parts.isEmpty()
                && parts.getLast() instanceof net.kyori.adventure.text.TextComponent tail
                && SUFFIX.matcher(tail.content()).matches()) {
            if (tail.equals(next)) return name;
            var updated = new ArrayList<>(parts);
            updated.set(updated.size() - 1, next);
            return name.children(updated);
        }
        return name.append(Component.space()).append(next);
    }

    static void markNet(HarborApi api, ItemStack net, Component baseName, int level) {
        ForgeRod.set(net, level, 0, 0);
        api.items().refreshWeapon(net);
        net.setData(DataComponentTypes.ITEM_NAME, forgedName(baseName, level));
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
        if (tool.getType() == Material.STICK || tool.getType() == Material.FISHING_ROD) {
            var name = tool.getData(DataComponentTypes.ITEM_NAME);
            if (name != null) {
                var updated = forgedName(name, level);
                if (!updated.equals(name)) {
                    tool.setData(DataComponentTypes.ITEM_NAME, updated);
                    changed = true;
                }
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
            var p = online.get(Math.floorMod(n + now, online.size()));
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
            shine(api.fx(), p, rod, level, now, busy, remaining);
        }
    }

    // Approximate the resting arm and each tool's third-person display transform.
    // The server cannot read the client's animated wrist or active camera.
    private static void shine(
            FxService fx,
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
        // Spell particles live longer than dust. Keep the visible density and limit trails.
        int count = (sparkCount(level, busy, tick, p.getEntityId()) + 1) / 2;
        if (count == 0) return;
        var rng = ThreadLocalRandom.current();
        int samples = samples(count * 2, busy);
        double phase = (Math.floorMod(tick + p.getEntityId(), 89) * 34 % 89) / 89.0;

        var input = p.getCurrentInput();
        boolean moving =
                p.isFlying()
                        || p.isSprinting()
                        || input.isForward()
                        || input.isBackward()
                        || input.isLeft()
                        || input.isRight()
                        || input.isJump();
        float sizePhase = rng.nextFloat();
        double height = p.getHeight();
        boolean sneaking = p.isSneaking();
        boolean sky = fx.enabled(p, FxOption.SKY);
        for (int i = 0; i < samples; i++) {
            double along = sampleAlong(rod, i, samples, phase, rng.nextDouble(-.31, .31));
            // Widen the envelope over the fist without skipping any part of the shaft.
            double palm = Math.max(0, 1 - Math.abs(along) / .23);
            double angle = rng.nextDouble(2 * Math.PI);
            double radius = rod ? .052 + .042 * palm : .046 + .035 * palm;
            double side = hand * (.365 + (rod ? .066 : .038) * palm + radius * Math.cos(angle));
            double radial = normalOffset(rod, palm, Math.sin(angle));
            double forward = gripForward(rod, along) - radial * Math.sin(rod ? ROD : ARM);
            double up =
                    gripHeight(height, sneaking, rod, along) + radial * Math.cos(rod ? ROD : ARM);
            var at = base.clone().add(-cos * side - sin * forward, up, cos * forward - sin * side);
            float roll = (sizePhase + (float) i / samples) % 1f;
            float size = sparkSize(roll, moving, busy);
            var near = sparkColor(level, size, sky);
            int amount = count / samples + (i < count % samples ? 1 : 0);
            p.spawnParticle(
                    Particle.ENTITY_EFFECT,
                    at,
                    amount,
                    rod ? .045 : .035,
                    rod ? .032 : .018,
                    rod ? .045 : .035,
                    0,
                    near);
            if (i == 0 && !busy) {
                showNearby(fx, p, base, at, rod, tick, remaining, level, size);
            }
        }
    }

    private static void showNearby(
            FxService fx,
            Player p,
            org.bukkit.Location base,
            org.bukkit.Location at,
            boolean rod,
            int tick,
            Map<Player, Integer> remaining,
            int level,
            float size) {
        for (var v : p.getWorld().getNearbyPlayers(base, 12)) {
            if (v.equals(p)) continue;
            int left = remaining.getOrDefault(v, 2);
            if (left == 0 || !v.canSee(p)) continue;
            var location = v.getLocation();
            if (location == null) continue;
            double d = location.distanceSquared(base);
            int amount = remoteCount(d, tick + p.getEntityId() + v.getEntityId());
            if (amount == 0) continue;
            remaining.put(v, left - 1);
            v.spawnParticle(
                    Particle.ENTITY_EFFECT,
                    at,
                    amount,
                    rod ? .048 : .035,
                    rod ? .035 : .018,
                    rod ? .048 : .035,
                    0,
                    sparkColor(
                            level,
                            d < 4 ? size : Math.min(.70f, size + .09f + .01f * level),
                            fx.enabled(v, FxOption.SKY)));
        }
    }
}
