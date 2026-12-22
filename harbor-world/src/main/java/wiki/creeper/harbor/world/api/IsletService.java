package wiki.creeper.harbor.world.api;

import java.util.List;
import java.util.Optional;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.RegionId;

/** Main-thread chart and timed harvesting hooks for temporary sea islands. */
public interface IsletService {
    record Mark(int x, int z, boolean discovered) {}

    List<Mark> marks(Player player, RegionId region);

    void open(Player player);

    boolean contains(Block block);

    boolean canGather(Player player, Block block);

    Optional<ItemStack> harvest(Player player, Block block);
}
