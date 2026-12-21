package wiki.creeper.harbor.fishing.forge;

import java.util.concurrent.ThreadLocalRandom;
import org.bukkit.Color;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.Particle;
import org.bukkit.entity.Display;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.util.Transformation;
import org.joml.Quaternionf;
import org.joml.Vector3f;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.fishing.forge.ForgeScene.Cue;

/** Owner-only scenery behind the shared tools. */
final class ForgeWorkshop {
    private final ItemDisplay wall;
    private final float width;

    ForgeWorkshop(ItemDisplay wall, float width) {
        this.wall = wall;
        this.width = width;
        wall.setTransformation(
                new Transformation(
                        new Vector3f(),
                        new Quaternionf(),
                        new Vector3f(width, width * 304 / 512, 1),
                        new Quaternionf()));
    }

    static @Nullable ItemStack texture(String suffix) {
        var stack = ItemStack.of(Material.PAPER);
        return ItemModels.apply(stack, "harbor:forge/workshop" + suffix) ? stack : null;
    }

    void draw(Player owner, Cue cue, boolean particles) {
        if (cue == Cue.WIN_HIT || cue == Cue.BREAK_HIT || cue == Cue.WIN) {
            var stack = texture(cue == Cue.WIN ? "_win" : "_flash");
            if (stack != null) wall.setItemStack(stack);
            wall.setBrightness(new Display.Brightness(15, 15));
        } else if (cue == Cue.BREAK) {
            var stack = texture("");
            if (stack != null) wall.setItemStack(stack);
            wall.setBrightness(new Display.Brightness(5, 0));
        } else if (cue == Cue.LIFT || cue == Cue.HEAT || cue == Cue.REBOUND) {
            wall.setBrightness(new Display.Brightness(cue == Cue.REBOUND ? 15 : 14, 10));
            if (!particles) return;
            var random = ThreadLocalRandom.current();
            Location at = wall.getLocation();
            var right = at.getDirection().crossProduct(new org.bukkit.util.Vector(0, 1, 0));
            at.subtract(at.getDirection().multiply(.12));
            for (int side : new int[] {-1, 1}) {
                var ember =
                        at.clone()
                                .add(
                                        right.clone()
                                                .multiply(
                                                        side
                                                                * width
                                                                * random.nextDouble(.23, .36)));
                ember.add(0, width * random.nextDouble(-.08, .06), 0);
                owner.spawnParticle(
                        Particle.DUST,
                        ember,
                        2,
                        .09,
                        .12,
                        .04,
                        0,
                        new Particle.DustOptions(Color.fromRGB(255, 128, 47), .42f));
            }
        }
    }
}
