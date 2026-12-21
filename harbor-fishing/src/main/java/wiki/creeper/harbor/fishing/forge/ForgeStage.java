package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.entity.LookAnchor;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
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
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.fishing.Locs;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Cue;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Frame;

/**
 * A short-lived smithy with private scenery and shared tools. The anvil never modifies the world or
 * opens a vanilla container.
 */
final class ForgeStage {
    private static final int RANGE = 12;
    private final Forge forge;
    private final Set<Player> nearby = new HashSet<>();
    private final @Nullable ForgeWorkshop workshop;
    private final Player player;
    private final Plugin plugin;
    private final Location focus;
    private final List<Display> props = new ArrayList<>();
    private final ItemStack result;
    private final Component label;
    private final boolean particles;
    private final ItemDisplay anvil;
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
            Forge forge,
            Location focus,
            ItemStack before,
            ItemStack result,
            Component label,
            boolean particles) {
        this.player = player;
        this.forge = forge;
        this.plugin = forge.plugin;
        this.focus = focus;
        this.result = result;
        this.label = label;
        this.particles = particles;
        try {
            // The 13.6-unit model spans one block, with its top just below the workpiece.
            anvil = item(ForgeMenu.stack(Material.ANVIL), pose(0, -.82f, 16f / 13.6f, 0));
            work = item(before, pose(0, 0, .56f, 0));
            ItemStack tool = ItemStack.of(Material.MACE);
            customHammer =
                    wiki.creeper.harbor.core.api.ItemModels.apply(tool, "harbor:forge/hammer");
            hammer = item(tool, swingPose(customHammer, 10));
            workshop = scenery();
        } catch (RuntimeException failure) {
            remove();
            throw failure;
        }
    }

    private @Nullable ForgeWorkshop scenery() {
        var stack = ForgeWorkshop.texture("");
        if (stack == null) return null;
        var at = focus.clone().add(focus.getDirection().multiply(.65));
        if (!at.getWorld().isChunkLoaded(at.getBlockX() >> 4, at.getBlockZ() >> 4)
                || !at.getBlock().isPassable()) return null;
        var wall =
                spawn(
                        ItemDisplay.class,
                        at,
                        d -> {
                            d.setItemDisplayTransform(ItemDisplay.ItemDisplayTransform.NONE);
                            d.setItemStack(stack);
                        });
        return new ForgeWorkshop(wall, (float) (at.distance(player.getEyeLocation()) * 2.65));
    }

    private void audience() {
        nearby.removeIf(
                viewer -> {
                    if (!viewer.isOnline()) return true;
                    if (viewer.getWorld().equals(focus.getWorld())
                            && viewer.canSee(player)
                            && Locs.of(viewer).distanceSquared(focus) <= RANGE * RANGE)
                        return false;
                    viewer.hideEntity(plugin, anvil);
                    viewer.hideEntity(plugin, hammer);
                    viewer.hideEntity(plugin, work);
                    return true;
                });
        for (var viewer : focus.getWorld().getNearbyPlayers(focus, RANGE)) {
            if (viewer.equals(player)
                    || nearby.contains(viewer)
                    || !viewer.canSee(player)
                    || Locs.of(viewer).distanceSquared(focus) > RANGE * RANGE) continue;
            viewer.showEntity(plugin, anvil);
            viewer.showEntity(plugin, hammer);
            viewer.showEntity(plugin, work);
            nearby.add(viewer);
        }
    }

    private boolean effects(Player viewer) {
        return (forge.api.fx().options(viewer) & FxOption.PARTICLES.bit()) != 0;
    }

    void fracture(String key, HarborSounds.Options options) {
        for (var viewer : nearby) HarborSounds.playAt(viewer, focus, key, options.withVolume(.8f));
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
                                    d.setBrightness(new Display.Brightness(10, 8));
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
        nearby.clear();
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

    // Rotate around the grip, 5 model units behind the origin. The head is 3.7 units forward.
    static Transformation swingPose(boolean custom, float degrees) {
        double rad = Math.toRadians(degrees);
        float x = -.6525f + .375f * (float) Math.cos(rad);
        float y = .50f + .375f * (float) Math.sin(rad);
        return custom ? hammerPose(x, y, degrees) : pose(x + .1275f, y - .41f, .8f, degrees - 82);
    }

    // Player-local sparks only: no firework entity, damage, or world lighting changes.
    private void impact(Cue cue) {
        for (var viewer : nearby) {
            if (!effects(viewer)) continue;
            if (cue == Cue.WIN_HIT) {
                viewer.spawnParticle(Particle.FIREWORK, focus, 24, .08, .05, .08, .14);
                viewer.spawnParticle(Particle.SMALL_FLAME, focus, 12, .08, .05, .08, .08);
            } else {
                viewer.spawnParticle(
                        cue == Cue.BREAK_HIT ? Particle.CRIT : Particle.ELECTRIC_SPARK,
                        focus,
                        10,
                        .08,
                        .04,
                        .08,
                        .09);
            }
        }
        if (!particles) return;
        boolean won = cue == Cue.WIN_HIT;
        boolean last = won || cue == Cue.BREAK_HIT;
        var contact = focus.clone().add(0, last ? .02 : .17, 0);
        if (last) player.spawnParticle(Particle.END_ROD, contact, 7, .045, .04, .045, .025);
        if (cue == Cue.BREAK_HIT) {
            player.spawnParticle(Particle.CRIT, contact, 14, .09, .04, .09, .095);
            return;
        }
        int rays = won ? 24 : 10;
        for (int i = 0; i < rays; i++) {
            double angle = 2 * Math.PI * i / rays;
            double speed = (won ? .24 : .105) * (1 - .1 * (i % 4));
            double x = Math.cos(angle), z = Math.sin(angle), y = .26 + .18 * (i % 5);
            player.spawnParticle(
                    won ? Particle.FIREWORK : Particle.ELECTRIC_SPARK, contact, 0, x, y, z, speed);
            if (won) {
                player.spawnParticle(Particle.SMALL_FLAME, contact, 0, x, y, z, speed * .75);
                if (i % 2 == 0)
                    player.spawnParticle(
                            Particle.DUST,
                            contact.clone().add(.21 * x, .1 * y, .21 * z),
                            1,
                            new Particle.DustOptions(
                                    i % 4 == 0 ? Color.ORANGE : Color.YELLOW, .85f));
            }
        }
        if (won) player.spawnParticle(Particle.LAVA, contact, 7, .085, .055, .085, 0);
    }

    private static void move(Display d, int ticks, Transformation pose) {
        d.setInterpolationDuration(ticks);
        d.setInterpolationDelay(0);
        d.setTransformation(pose);
    }

    void draw(Frame frame) {
        audience();
        if (workshop != null) workshop.draw(player, frame.cue(), particles);
        switch (frame.cue()) {
            case HEAT -> {
                sound("block.anvil.place", .65f, .85f);
                burst(Particle.FLAME, 10);
            }
            case LIFT -> {
                move(hammer, frame.ticks(), swingPose(customHammer, frame.heavy() ? 68 : 57));
                burst(Particle.SMALL_FLAME, 5);
            }
            case HOLD -> {}
            // Cover the last two thirds of the arc in one tick, then hold contact for one tick.
            case SWING -> move(hammer, 2, swingPose(customHammer, frame.heavy() ? 44 : 36));
            case CONTACT -> move(hammer, 1, swingPose(customHammer, 0));
            case STRIKE, THUD, WIN_HIT, BREAK_HIT -> {
                move(
                        hammer,
                        0,
                        customHammer ? hammerPose(-.2775f, .41f, 0) : pose(-.15f, .03f, .8f, -82));
                move(work, 0, pose(0, -.065f, .46f, 0));
                move(anvil, 0, pose(0, frame.heavy() ? -.88f : -.86f, 16f / 13.6f, 0));
                if (frame.cue() == Cue.WIN_HIT || frame.cue() == Cue.BREAK_HIT) {
                    work.setItemStack(result.clone());
                    work.setGlowColorOverride(Color.WHITE);
                    work.setGlowing(true);
                    work.setBrightness(new Display.Brightness(15, 15));
                    anvil.setBrightness(new Display.Brightness(15, 15));
                }
                impact(frame.cue());
            }
            case REBOUND -> {
                move(hammer, 2, swingPose(customHammer, frame.heavy() ? 26 : 20));
                move(anvil, 2, pose(0, -.82f, 16f / 13.6f, 0));
                move(work, 2, pose(0, .035f, .56f, 5));
            }
            case SPARKS -> {
                move(hammer, 2, swingPose(customHammer, 10));
                move(work, 2, pose(0, 0, .56f, 0));
            }
            case WIN, BREAK -> {
                hammer.remove();
                boolean won = frame.cue() == Cue.WIN;
                work.setGlowing(won);
                if (won) work.setGlowColorOverride(Color.YELLOW);
                else {
                    work.setBrightness(new Display.Brightness(2, 0));
                    anvil.setBrightness(new Display.Brightness(3, 1));
                }
                move(anvil, 2, pose(0, -.82f, 16f / 13.6f, 0));
                move(work, 6, won ? pose(0, .22f, .72f, 0) : pose(0, -.04f, .46f, -12));
                spawn(
                        TextDisplay.class,
                        focus.clone().add(0, .7, 0),
                        d -> {
                            d.setBillboard(Display.Billboard.CENTER);
                            d.setShadowed(true);
                            d.text(label);
                        });
            }
            default -> throw new IllegalArgumentException("Only hammer strikes have a world stage");
        }
    }

    void burst(Particle type, int count) {
        for (var viewer : nearby) {
            if (effects(viewer)) viewer.spawnParticle(type, focus, count, .12, .13, .12, .055);
        }
        if (particles) player.spawnParticle(type, focus, count, .12, .13, .12, .055);
    }

    void sound(String name, float volume, float pitch) {
        for (var viewer : nearby) viewer.playSound(focus, "minecraft:" + name, volume * .8f, pitch);
        player.playSound(focus, "minecraft:" + name, volume, pitch);
    }
}
