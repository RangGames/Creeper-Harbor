package wiki.creeper.harbor.world.housing;

import java.util.Optional;
import org.bukkit.Material;
import org.bukkit.block.Block;
import org.bukkit.block.data.Bisected;
import org.bukkit.block.data.type.Bed;
import org.bukkit.block.data.type.Door;
import org.bukkit.block.data.type.Slab;
import org.bukkit.block.data.type.Snow;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.DecorDef;

/** Only a matching, plain catalogue block can become stock. Never convert loose item entities. */
final class DockMaterials {
    private DockMaterials() {}

    static Optional<DecorDef> lookup(WorldKit kit, Material material) {
        if (!material.isBlock() || !material.isItem()) return Optional.empty();
        String name = material.getKey().getKey();
        return kit.api()
                .content()
                .snapshot()
                .get(DecorDef.TYPE, HarborId.parse("decor/" + name))
                .filter(d -> matches(d, name));
    }

    static boolean matches(DecorDef d, String name) {
        return d.kind() == DecorDef.Kind.BLOCK
                && d.block() == null
                && d.model() == null
                && d.reputationMin() == 0
                && ("minecraft:" + name).equals(d.material());
    }

    // Core checks build permission with a no-drop break at a real furniture anchor.
    // This is not a harvest and must never clear tags or credit an underlying block.
    static boolean furnitureCheck(WorldKit kit, org.bukkit.event.block.BlockBreakEvent event) {
        if (event.isDropItems()) return false;
        Block b = event.getBlock();
        return kit.api()
                .furniture()
                .furnitureAt(b.getLocation())
                .filter(piece -> piece.location().getBlock().equals(b))
                .isPresent();
    }

    /** Both halves point to the single paid placement. */
    static Block anchor(Block b) {
        var data = b.getBlockData();
        if (data instanceof Door door && door.getHalf() == Bisected.Half.TOP)
            return b.getRelative(0, -1, 0);
        if (data instanceof Bed bed && bed.getPart() == Bed.Part.HEAD)
            return b.getRelative(bed.getFacing().getOppositeFace());
        return b;
    }

    static int units(Block b) {
        var data = b.getBlockData();
        if (data instanceof Slab slab && slab.getType() == Slab.Type.DOUBLE) return 2;
        if (data instanceof Snow snow) return snow.getLayers();
        return 1;
    }
}
