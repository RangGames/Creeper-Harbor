package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.entity.LookAnchor;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Color;
import org.bukkit.FluidCollisionMode;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.inventory.ItemStack;
import org.bukkit.plugin.Plugin;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.fishing.Locs;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Frame;

/**
 * A private, short-lived smithy. The anvil never modifies the world or opens a vanilla container.
 */
final class ForgeStage {
    private final Player player;
    private final Plugin plugin;
    private final Location focus;
    private final List<Display> props = new ArrayList<>();
    private final ItemStack result;
    private final Component label;
    private final boolean particles;
    private final ItemDisplay work;
    private final ItemDisplay hammer;
    private final boolean customHammer;

    // Positions in blocks relative to the player's feet (proposed). Prefer the current heading.
    static Location target(Location feet, float yaw, double distance) {
        double angle = Math.toRadians(yaw);
        var at = feet.clone().add(-Math.sin(angle) * distance, 1.32, Math.cos(angle) * distance);
        at.setYaw(yaw);
        at.setPitch(0);
        return at;
    }

    static @Nullable Location find(Player player, boolean camera) {
        var eye = player.getEyeLocation();
        var world = player.getWorld();
        var feet = Locs.of(player);
        for (int offset : new int[] {0, 45, -45, 90, -90, 180}) {
            if (offset != 0 && !camera) break;
            for (double distance : new double[] {2.3, 1.65}) {
                var at = target(feet, eye.getYaw() + offset, distance);
                if (!world.isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                        || !at.getBlock().isPassable()
                        || !at.clone().subtract(0, .95, 0).getBlock().isPassable()) continue;
                var line = at.toVector().subtract(eye.toVector());
                if (!camera && eye.getDirection().angle(line) > .4) continue;
                if (world.rayTraceBlocks(eye, line, line.length(), FluidCollisionMode.NEVER, true)
                        != null) continue;
                return at;
            }
        }
        return null;
    }

    ForgeStage(
            Player player,
            Plugin plugin,
            Location focus,
            ItemStack before,
            ItemStack result,
            Component label,
            boolean particles) {
        this.player = player;
        this.plugin = plugin;
        this.focus = focus;
        this.result = result;
        this.label = label;
        this.particles = particles;
        try {
            // The 13.6-unit model spans one block, with its top just below the workpiece.
            item(ForgeMenu.stack(Material.ANVIL), pose(0, -.82f, 16f / 13.6f, 0));
            work = item(before, pose(0, 0, .56f, 0));
            ItemStack tool = ItemStack.of(Material.MACE);
            customHammer =
                    wiki.creeper.harbor.core.api.ItemModels.apply(tool, "harbor:forge/hammer");
            hammer =
                    item(
                            tool,
                            customHammer
                                    ? hammerPose(-.52f, .50f, 15)
                                    : pose(-.64f, .35f, .78f, -15));
        } catch (RuntimeException failure) {
            remove();
            throw failure;
        }
    }

    void face() {
        var eye = player.getEyeLocation();
        if (eye.getDirection().angle(focus.toVector().subtract(eye.toVector())) > .16) {
            player.lookAt(focus, LookAnchor.EYES);
        }
    }

    private <T extends Display> T spawn(Class<T> type, Location at, Consumer<T> setup) {
        T display =
                player.getWorld()
                        .spawn(
                                at,
                                type,
                                d -> {
                                    d.setPersistent(false);
                                    d.setVisibleByDefault(false);
                                    d.setBrightness(new Display.Brightness(15, 15));
                                    setup.accept(d);
                                });
        props.add(display);
        player.showEntity(plugin, display);
        return display;
    }

    private ItemDisplay item(ItemStack stack, Transformation pose) {
        return spawn(
                ItemDisplay.class,
                focus,
                d -> {
                    d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                    d.setItemStack(stack.clone());
                    d.setTransformation(pose);
                });
    }

    boolean watching() {
        var type = player.getOpenInventory().getTopInventory().getType();
        return !player.isDead()
                && (type == InventoryType.CRAFTING || type == InventoryType.CREATIVE)
                && player.getWorld().equals(focus.getWorld())
                && Locs.of(player).distanceSquared(focus) < 36
                && work.isValid();
    }

    void remove() {
        props.forEach(Display::remove);
        props.clear();
    }

    // Interpolate in local anvil space so the hammer contacts the same item at every yaw.
    private static Transformation pose(float x, float y, float scale, float roll) {
        return new Transformation(
                new Vector3f(x, y, 0),
                new Quaternionf().rotateZ((float) Math.toRadians(roll)),
                new Vector3f(scale),
                new Quaternionf());
    }

    // Turn the model's -Z handle axis into the swing plane after ItemDisplay's half turn.
    static Transformation hammerPose(float x, float y, float roll) {
        return new Transformation(
                new Vector3f(x, y, 0),
                new Quaternionf()
                        .rotateZ((float) Math.toRadians(roll))
                        .rotateY((float) Math.PI / 2),
                new Vector3f(1.2f),
                new Quaternionf());
    }

    private static void move(Display d, int ticks, Transformation pose) {
        d.setInterpolationDuration(ticks);
        d.setInterpolationDelay(0);
        d.setTransformation(pose);
    }

    void draw(Frame frame) {
        switch (frame.cue()) {
            case HEAT -> {
                sound("block.anvil.place", .65f, .85f);
                burst(Particle.FLAME, 10);
            }
            case LIFT -> {
                move(
                        hammer,
                        frame.stageTicks(),
                        customHammer ? hammerPose(-.59f, .84f, 52) : pose(-.63f, .84f, .8f, 38));
                move(work, 3, pose(0, 0, .56f, 0));
                burst(Particle.SMALL_FLAME, 8);
            }
            case SWING ->
                    move(
                            hammer,
                            frame.stageTicks(),
                            customHammer
                                    ? hammerPose(-.2775f, .41f, 0)
                                    : pose(-.15f, .09f, .8f, -82));
            case STRIKE -> {
                move(work, 1, pose(0, -.1f, .43f, -10));
                move(
                        hammer,
                        2,
                        customHammer ? hammerPose(-.44f, .53f, 18) : pose(-.44f, .44f, .78f, -10));
                if (particles) {
                    burst(Particle.LAVA, 5);
                    for (int i = 0; i < 16; i++) {
                        double angle = i * Math.PI / 8;
                        player.spawnParticle(
                                Particle.ELECTRIC_SPARK,
                                focus,
                                0,
                                Math.sin(angle),
                                .25 + .25 * (i % 3),
                                Math.cos(angle),
                                .17);
                    }
                }
            }
            case SPARKS, CRACK -> move(work, 2, pose(0, .04f, .59f, 6));
            case WIN, BREAK -> {
                boolean won = frame.glint();
                hammer.remove();
                work.setItemStack(result.clone());
                work.setGlowColorOverride(won ? Color.YELLOW : Color.RED);
                work.setGlowing(true);
                move(work, 6, pose(0, .22f, .72f, 0));
                spawn(
                        TextDisplay.class,
                        focus.clone().add(0, .7, 0),
                        d -> {
                            d.setBillboard(Display.Billboard.CENTER);
                            d.setShadowed(true);
                            d.text(label);
                        });
                burst(won ? Particle.TOTEM_OF_UNDYING : Particle.CRIT, 20);
            }
            default -> throw new IllegalArgumentException("Only hammer strikes have a world stage");
        }
    }

    void burst(Particle type, int count) {
        if (particles) player.spawnParticle(type, focus, count, .12, .13, .12, .055);
    }

    void sound(String name, float volume, float pitch) {
        player.playSound(focus, "minecraft:" + name, volume, pitch);
    }
}
