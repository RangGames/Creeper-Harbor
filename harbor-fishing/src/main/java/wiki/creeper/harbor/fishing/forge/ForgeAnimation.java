package wiki.creeper.harbor.fishing.forge;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.TooltipDisplay;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Frame;

/** Plays settled actions on a shared anvil or, in tight spaces, in the existing protected menu. */
final class ForgeAnimation {
    private final Forge forge;
    private final Player player;
    private final Menu menu;
    private final Iterator<Frame> frames;
    private final Consumer<Boolean> finish;
    private final boolean particles;
    private Map<Integer, Material> previous = Map.of();
    private @Nullable ForgeStage stage;

    ForgeAnimation(
            Forge forge, Player player, Menu menu, List<Frame> frames, Consumer<Boolean> finish) {
        this.forge = forge;
        this.player = player;
        this.menu = menu;
        this.frames = frames.iterator();
        this.finish = finish;
        particles = (forge.api.fx().options(player) & FxOption.PARTICLES.bit()) != 0;
    }

    void strike(ItemStack before, ItemStack result, Component label) {
        if (menu.showing(player)) {
            boolean camera = (forge.api.fx().options(player) & FxOption.CAMERA.bit()) != 0;
            try {
                var focus = ForgeStage.find(player, camera);
                if (focus != null) {
                    var scene =
                            new ForgeStage(player, forge, focus, before, result, label, particles);
                    stage = scene;
                    forge.stages.put(player.getUniqueId(), scene);
                    player.closeInventory();
                    if (camera) scene.face();
                }
            } catch (RuntimeException error) {
                forge.plugin.getSLF4JLogger().warn("Could not present the forge stage", error);
            }
        }
        if (stage == null) play();
        else advance();
    }

    void play() {
        if (menu.showing(player)) {
            // Remove old handlers, including navigation and confirmation, before the first frame.
            for (int slot = 0; slot < menu.getInventory().getSize(); slot++) menu.clear(slot);
        }
        advance();
    }

    private void advance() {
        var scene = stage;
        var id = player.getUniqueId();
        if (scene != null && forge.stages.get(id) != scene) return;
        boolean online = player.isOnline() && !forge.api.players().frozen(id);
        boolean watching = online && (scene == null ? menu.showing(player) : scene.watching());
        if (watching && frames.hasNext()) {
            try {
                Frame frame = frames.next();
                if (scene == null) draw(frame);
                else scene.draw(frame);
                soundAndParticles(frame);
                var _ = forge.tasks.later(frame.ticks(), this::advance);
                return;
            } catch (RuntimeException error) {
                forge.plugin.getSLF4JLogger().warn("Forge animation interrupted", error);
            }
        }
        if (scene != null) {
            forge.stages.remove(id, scene);
            scene.remove();
        }
        if (online) finish.accept(watching);
    }

    private void draw(Frame frame) {
        var cells = frame.slots();
        var inventory = menu.getInventory();
        for (int slot : previous.keySet()) {
            if (!cells.containsKey(slot)) inventory.setItem(slot, null);
        }
        cells.forEach(
                (slot, material) -> {
                    if (slot != 22 && previous.get(slot) == material) return;
                    boolean prop =
                            switch (material) {
                                case ANVIL, CHIPPED_ANVIL, DAMAGED_ANVIL, MACE, FLINT -> true;
                                default -> false;
                            };
                    ItemStack item =
                            slot == 22 || prop ? ForgeMenu.stack(material) : ItemStack.of(material);
                    item.setData(
                            DataComponentTypes.TOOLTIP_DISPLAY,
                            TooltipDisplay.tooltipDisplay().hideTooltip(true).build());
                    if (slot == 22) {
                        item.setAmount(frame.amount());
                        if (frame.glint())
                            item.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
                    }
                    inventory.setItem(slot, item);
                });
        previous = cells;
    }

    // Sound mix and particle counts are presentation values (proposed).
    private void soundAndParticles(Frame frame) {
        boolean heavy = frame.heavy();
        switch (frame.cue()) {
            case LOAD -> sound("block.stone.place", .7f, .8f);
            case HEAT -> {
                sound("item.firecharge.use", .5f, .85f);
                burst(Particle.FLAME, 6);
            }
            case LIFT -> sound("item.armor.equip_iron", .5f, .85f);
            case HOLD, CONTACT, WIN, BREAK -> {}
            case SWING ->
                    sound("entity.player.attack.sweep", heavy ? .85f : .65f, heavy ? .83f : 1.02f);
            case STRIKE -> {
                sound("block.anvil.land", .66f, .96f);
                sound("block.smithing_table.use", .65f, 1.15f);
                burst(Particle.CRIT, 8);
            }
            case THUD -> {
                sound("block.anvil.land", .58f, .55f);
                sound("block.note_block.basedrum", 1f, .55f);
                sound("entity.generic.explode", .38f, .55f);
            }
            case REBOUND -> {
                if (!heavy) sound("block.chain.hit", .36f, 1.24f);
            }
            case SPARKS -> burst(Particle.SMALL_FLAME, 4);
            case WIN_HIT -> {
                sound("block.anvil.land", .68f, .85f);
                sound("entity.firework_rocket.blast", .82f, 1.2f);
                sound("block.amethyst_block.chime", .8f, 1.3f);
                if (stage == null) burst(Particle.FIREWORK, 16);
            }
            case BREAK_HIT -> {
                // A single dry fracture at the listener, with no competing anvil transient.
                String key = "harbor:forge.fracture";
                var options = HarborSounds.Options.fallback("minecraft:entity.item.break");
                HarborSounds.play(player, key, options);
                if (stage != null) stage.fracture(key, options);
                burst(Particle.SMOKE, 9);
            }
            case POUR -> sound("item.bucket.empty", .8f, 1.1f);
            case SPLASH -> {
                sound("block.fire.extinguish", .8f, 1.2f);
                burst(Particle.SPLASH, 18);
            }
            case STEAM -> burst(Particle.CLOUD, 6);
            case KEEP -> {
                sound("block.amethyst_block.chime", 1, 1.6f);
                burst(Particle.END_ROD, 5);
            }
            case GRIND -> sound("block.grindstone.use", .75f, 1);
            case POWDER -> {
                sound("entity.experience_orb.pickup", .7f, 1.15f);
                burst(Particle.CRIT, 6);
            }
        }
    }

    private void sound(String name, float volume, float pitch) {
        if (stage != null) stage.sound(name, volume, pitch);
        else player.playSound(player.getEyeLocation(), "minecraft:" + name, volume, pitch);
    }

    private void burst(Particle type, int count) {
        if (stage != null) {
            stage.burst(type, count);
            return;
        }
        if (!particles) return;
        // Offset both plumes from the menu center even when looking straight up or down.
        var eye = player.getEyeLocation();
        double yaw = Math.toRadians(eye.getYaw());
        var center = eye.add(eye.getDirection().multiply(1.5));
        for (double side : new double[] {-1.1, 1.1}) {
            var at = center.clone().add(side * Math.cos(yaw), 0, side * Math.sin(yaw));
            player.spawnParticle(type, at, count, .11, .18, .11, .035);
        }
    }
}
