package wiki.creeper.harbor.shop.cosmetic;

import java.util.EnumSet;
import java.util.Set;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.block.data.Waterlogged;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.shop.content.ShopSettings;
import wiki.creeper.harbor.shop.util.Locs;

/** Ground / water surface lookups and heading math for {@link PetManager} (proposed). */
final class PetTerrain {

    private PetTerrain() {}

    /** Blocks that count as water for floating (besides water itself and waterlogged blocks). */
    static final Set<Material> WATER_PLANTS =
            EnumSet.of(
                    Material.KELP,
                    Material.KELP_PLANT,
                    Material.SEAGRASS,
                    Material.TALL_SEAGRASS,
                    Material.BUBBLE_COLUMN);

    /**
     * Ground or water surface height at x/z, searched around refY: {y, 1 if water}. Deep underwater
     * (no surface within 12 blocks) or over a drop with nothing below, refY is used.
     */
    static double[] surface(World world, double x, double z, double refY) {
        int bx = (int) Math.floor(x);
        int bz = (int) Math.floor(z);
        int y = (int) Math.floor(refY + 0.5);
        Block start = world.getBlockAt(bx, y, bz);
        if (water(start)) {
            for (int up = 1; up <= 12; up++) {
                if (!water(world.getBlockAt(bx, y + up, bz))) {
                    return new double[] {y + up - 1 + 0.9, 1};
                }
            }
            return new double[] {refY, 0};
        }
        if (!start.isPassable()) {
            for (int up = 1; up <= 3; up++) {
                Block b = world.getBlockAt(bx, y + up, bz);
                if (water(b)) {
                    return surface(world, x, z, y + up);
                }
                if (b.isPassable()) {
                    return new double[] {top(world.getBlockAt(bx, y + up - 1, bz)), 0};
                }
            }
            return new double[] {y + 4, 0};
        }
        for (int down = 1; down <= 8; down++) {
            Block b = world.getBlockAt(bx, y - down, bz);
            if (water(b)) {
                return new double[] {y - down + 0.9, 1};
            }
            if (!b.isPassable()) {
                return new double[] {top(b), 0};
            }
        }
        return new double[] {refY, 0};
    }

    static double top(Block block) {
        double maxY = block.getBoundingBox().getMaxY();
        return maxY > block.getY() ? maxY : block.getY() + 1.0;
    }

    static boolean water(Block block) {
        Material type = block.getType();
        if (type == Material.WATER || WATER_PLANTS.contains(type)) {
            return true;
        }
        return block.getBlockData() instanceof Waterlogged w && w.isWaterlogged();
    }

    /** Behind the owner's body, a little to the side (spawn and catch-up point). */
    static Location besideOwner(Player player, ShopSettings.Pet cfg) {
        Location base = Locs.of(player);
        float bodyYaw = player.getBodyYaw();
        Vector back = yawVector(bodyYaw).multiply(-cfg.followDistance());
        Vector side = new Vector(-back.getZ(), 0, back.getX()).normalize().multiply(0.6);
        Location at = base.clone().add(back).add(side);
        at.setYaw(bodyYaw);
        at.setPitch(0);
        return at;
    }

    /** The pet's seat on the bow of the owner's boat (or other vehicle). */
    static Location perchPoint(Entity vehicle, ShopSettings.Pet cfg, double height) {
        Location v = Locs.of(vehicle);
        Vector forward = yawVector(v.getYaw()).multiply(cfg.perchForward());
        Location at = v.clone().add(forward).add(0, height, 0);
        at.setPitch(0);
        return at;
    }

    static Vector yawVector(float yaw) {
        double rad = Math.toRadians(yaw);
        return new Vector(-Math.sin(rad), 0, Math.cos(rad));
    }

    static float yawOf(double dx, double dz) {
        return (float) Math.toDegrees(Math.atan2(-dx, dz));
    }

    static float wrap(float degrees) {
        float d = degrees % 360f;
        if (d >= 180f) {
            d -= 360f;
        } else if (d < -180f) {
            d += 360f;
        }
        return d;
    }

    static float turn(float from, float to, float maxStep) {
        float d = wrap(to - from);
        return from + Math.max(-maxStep, Math.min(maxStep, d));
    }
}
