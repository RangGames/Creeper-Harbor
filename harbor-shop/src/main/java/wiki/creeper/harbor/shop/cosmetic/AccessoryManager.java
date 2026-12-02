package wiki.creeper.harbor.shop.cosmetic;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.entity.BlockDisplay;
import org.bukkit.entity.Display;
import org.bukkit.entity.Entity;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.bukkit.util.Vector;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.content.ShopSettings;

/**
 * Back decorations and balloons (cosmetic backpack / balloon, proposed; the HMCCosmetics slots of
 * the same names rebuilt on plain display entities). A backpack is an item display kept behind the
 * player's body every tick; a balloon is an item display that eases toward a point over the
 * player's right shoulder and bobs, tied to the player's hand by a thin stretched block display.
 * Displays are not passengers (passengers would block teleports) and not persistent. Hidden while
 * the pet hide conditions hold, in spectator mode or while invisible. Main thread only.
 */
public final class AccessoryManager implements Listener {

    private static final double STRING_WIDTH = 0.025;

    private static final class Worn {
        @Nullable HarborId backpackId;
        @Nullable ItemDisplay backpack;
        @Nullable HarborId balloonId;
        @Nullable ItemDisplay balloon;
        @Nullable BlockDisplay string;
        @Nullable Vector balloonPos;
    }

    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final Map<UUID, Worn> worn = new HashMap<>();
    private long tick;

    public AccessoryManager(ShopRuntime rt, CosmeticManager cosmetics) {
        this.rt = rt;
        this.cosmetics = cosmetics;
    }

    public void start() {
        var _ = rt.tasks().timer(20, 1, this::tick);
    }

    public void stop() {
        worn.values().forEach(AccessoryManager::clear);
        worn.clear();
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        Worn w = worn.remove(event.getPlayer().getUniqueId());
        if (w != null) {
            clear(w);
        }
    }

    private void tick() {
        tick++;
        ShopSettings.Accessory cfg = rt.settings().accessory();
        for (Player player : Bukkit.getOnlinePlayers()) {
            Worn w = worn.computeIfAbsent(player.getUniqueId(), k -> new Worn());
            boolean hidden =
                    player.getGameMode() == GameMode.SPECTATOR
                            || player.isInvisible()
                            || player.isDead()
                            || cosmetics.suppressed(player);
            updateBackpack(
                    player,
                    w,
                    hidden ? null : equipped(player, CosmeticDef.Category.BACKPACK),
                    cfg);
            updateBalloon(
                    player, w, hidden ? null : equipped(player, CosmeticDef.Category.BALLOON), cfg);
        }
    }

    private @Nullable CosmeticDef equipped(Player player, CosmeticDef.Category slot) {
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(slot);
        return id == null ? null : rt.cosmetic(id).filter(d -> d.model() != null).orElse(null);
    }

    // ------------------------------------------------------------------ backpack

    private void updateBackpack(
            Player player, Worn w, @Nullable CosmeticDef def, ShopSettings.Accessory cfg) {
        HarborId id = def == null ? null : def.id();
        ItemDisplay display = w.backpack;
        if (!Objects.equals(id, w.backpackId)
                || (display != null
                        && (!display.isValid() || !display.getWorld().equals(player.getWorld())))) {
            remove(display);
            w.backpack = null;
            w.backpackId = id;
            display = null;
        }
        if (def == null) {
            return;
        }
        float yaw = player.getBodyYaw();
        Vector forward = forward(yaw);
        double height = cfg.backpackHeight() - (player.isSneaking() ? 0.25 : 0);
        Location at =
                where(player).add(forward.clone().multiply(-cfg.backpackBack())).add(0, height, 0);
        at.setYaw(yaw + cfg.backpackYaw());
        at.setPitch(player.isSneaking() ? 25 : 0);
        if (display == null) {
            w.backpack = spawnItem(at, def);
            return;
        }
        display.teleport(at);
    }

    // ------------------------------------------------------------------ balloon

    private void updateBalloon(
            Player player, Worn w, @Nullable CosmeticDef def, ShopSettings.Accessory cfg) {
        HarborId id = def == null ? null : def.id();
        ItemDisplay display = w.balloon;
        boolean moved =
                display != null
                        && (!display.isValid()
                                || !display.getWorld().equals(player.getWorld())
                                || display.getLocation().distanceSquared(where(player)) > 256);
        if (!Objects.equals(id, w.balloonId) || moved) {
            remove(display);
            remove(w.string);
            w.balloon = null;
            w.string = null;
            w.balloonPos = null;
            w.balloonId = id;
            display = null;
        }
        if (def == null) {
            return;
        }
        float yaw = player.getBodyYaw();
        Vector forward = forward(yaw);
        Vector right = new Vector(-forward.getZ(), 0, forward.getX());
        Vector feet = where(player).toVector();
        Vector target =
                feet.clone()
                        .add(right.clone().multiply(cfg.balloonSide()))
                        .add(forward.clone().multiply(-0.3))
                        .add(new Vector(0, cfg.balloonHeight(), 0));
        Vector pos = w.balloonPos;
        pos =
                pos == null
                        ? target
                        : pos.add(target.clone().subtract(pos).multiply(cfg.balloonFollow()));
        w.balloonPos = pos;
        Vector shown = pos.clone().add(new Vector(0, 0.08 * Math.sin(tick / 10.0), 0));
        Location at = shown.toLocation(player.getWorld(), yaw, 0);
        if (display == null) {
            w.balloon = spawnItem(at, def);
        } else {
            display.teleport(at);
        }
        // String: from the right hand to the knot under the balloon
        Vector hand =
                feet.clone()
                        .add(right.clone().multiply(0.35))
                        .add(new Vector(0, player.isSneaking() ? 0.6 : 0.85, 0));
        Vector knot = shown.clone().add(new Vector(0, -0.3, 0));
        Vector dir = knot.clone().subtract(hand);
        float length = (float) dir.length();
        Quaternionf turn =
                new Quaternionf()
                        .rotationTo(
                                new Vector3f(0, 1, 0),
                                new Vector3f(
                                                (float) dir.getX(),
                                                (float) dir.getY(),
                                                (float) dir.getZ())
                                        .normalize());
        Transformation shape =
                new Transformation(
                        new Vector3f(),
                        turn,
                        new Vector3f((float) STRING_WIDTH, length, (float) STRING_WIDTH),
                        new Quaternionf());
        Location from = hand.toLocation(player.getWorld());
        BlockDisplay string = w.string;
        if (string == null || !string.isValid()) {
            w.string =
                    player.getWorld()
                            .spawn(
                                    from,
                                    BlockDisplay.class,
                                    d -> {
                                        d.setPersistent(false);
                                        d.setBlock(Material.WHITE_WOOL.createBlockData());
                                        d.setTeleportDuration(1);
                                        d.setInterpolationDuration(1);
                                        d.setTransformation(shape);
                                    });
        } else {
            string.teleport(from);
            string.setInterpolationDelay(0);
            string.setTransformation(shape);
        }
    }

    // ------------------------------------------------------------------ helpers

    /** Horizontal facing of a yaw (Minecraft: yaw 0 faces +Z). */
    private static Vector forward(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vector(-Math.sin(rad), 0, Math.cos(rad));
    }

    private static ItemDisplay spawnItem(Location at, CosmeticDef def) {
        ItemStack stack = new ItemStack(Material.PAPER);
        ItemModels.apply(stack, def.model());
        return at.getWorld()
                .spawn(
                        at,
                        ItemDisplay.class,
                        d -> {
                            d.setPersistent(false);
                            d.setItemStack(stack);
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.FIXED);
                            d.setBillboard(Display.Billboard.FIXED);
                            d.setTeleportDuration(1);
                        });
    }

    private static void remove(@Nullable Entity entity) {
        if (entity != null && entity.isValid()) {
            entity.remove();
        }
    }

    private static void clear(Worn w) {
        remove(w.backpack);
        remove(w.balloon);
        remove(w.string);
    }

    /** The player's location (never null for an online player). */
    private static Location where(Player player) {
        return java.util.Objects.requireNonNull(player.getLocation());
    }
}
