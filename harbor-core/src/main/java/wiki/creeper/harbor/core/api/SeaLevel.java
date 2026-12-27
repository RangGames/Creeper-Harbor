package wiki.creeper.harbor.core.api;

import org.bukkit.World;
import wiki.creeper.harbor.common.content.type.Balance;

/** Air block directly above open water. Imported worlds can have an unrelated generator level. */
public final class SeaLevel {
    private SeaLevel() {}

    public static int aboveWater(World world, Balance balance) {
        String name = balance.string("world_alias." + world.getName()).orElse(world.getName());
        int fallback = name.equals("harbor_main") ? 29 : world.getSeaLevel();
        return balance.integer("world.sea_level." + name, fallback);
    }

    public static double surface(World world, Balance balance) {
        return aboveWater(world, balance) - 0.11;
    }
}
