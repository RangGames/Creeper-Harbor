package wiki.creeper.harbor.world.housing;

import java.util.List;
import java.util.Random;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.Biome;
import org.bukkit.generator.BiomeProvider;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.generator.WorldInfo;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.config.ServerRole;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.WorldBalance;

/**
 * Loads or creates the housing world (balance.yml {@code world.housing.world}) on the server that
 * hosts it: the server named by {@code world.housing.server}, or, when that is unset, every main
 * server (single main server setups). Without this the world never exists and /부두 answers "that
 * region is not open".
 *
 * <p>The immutable ocean generator is independent of the database and of chunk load order.
 */
final class HousingWorld {

    private HousingWorld() {}

    /** Whether this server hosts the housing world. */
    static boolean hostedHere(WorldKit kit) {
        String server = kit.balance().b().string("world.housing.server").orElse(null);
        if (server == null || server.isBlank()) {
            return kit.api().infra().role() == ServerRole.MAIN;
        }
        return server.equals(kit.api().infra().serverId());
    }

    /** Loads the world if this server hosts it (main thread, at enable). */
    static @Nullable World ensure(WorldKit kit) {
        WorldBalance b = kit.balance();
        String name = b.housingWorld();
        World existing = kit.bukkitWorld(name);
        if (existing != null || !hostedHere(kit)) {
            return existing;
        }
        // Resolve the terrain code here. Pending chunk workers can finish after the plugin JAR
        // has been closed, when lazy loading of generator helpers no longer works.
        IslandLayout layout = new IslandLayout(b.housingCell(), b.housingFloorY());
        World world =
                new WorldCreator(name)
                        .environment(World.Environment.NORMAL)
                        // Purpur 26.4 skips Bukkit noise callbacks with a noise-based delegate.
                        .type(org.bukkit.WorldType.FLAT)
                        .generateStructures(false)
                        .generator(new Generator(layout))
                        .biomeProvider(new SingleBiome())
                        .createWorld();
        if (world == null) {
            kit.log().error("하우징 월드 {}를 만들지 못했습니다", name);
            return null;
        }
        world.setGameRule(GameRules.SPAWN_MONSTERS, false);
        world.setGameRule(GameRules.SPAWN_PATROLS, false);
        world.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        world.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        kit.log().info("하우징 월드 {}를 불러왔습니다", name);
        return world;
    }

    private static final class Generator extends ChunkGenerator {
        private final IslandLayout layout;

        Generator(IslandLayout layout) {
            this.layout = layout;
        }

        @Override
        public void generateNoise(
                WorldInfo info, Random random, int chunkX, int chunkZ, ChunkData data) {
            int top = layout.floorY();
            int bottom = top - 20;
            for (int dx = 0; dx < 16; dx++) {
                for (int dz = 0; dz < 16; dz++) {
                    int x = chunkX * 16 + dx, z = chunkZ * 16 + dz;
                    int u = layout.local(x), v = layout.local(z);
                    int height = IslandLayout.height(u, v, x, z);
                    int surface = top + height;
                    data.setBlock(dx, bottom, dz, Material.BEDROCK);
                    data.setRegion(dx, bottom + 1, dz, dx + 1, surface - 2, dz + 1, Material.STONE);
                    data.setRegion(
                            dx,
                            surface - 2,
                            dz,
                            dx + 1,
                            surface,
                            dz + 1,
                            height == 0 ? Material.DIRT : Material.SANDSTONE);
                    data.setBlock(
                            dx, surface, dz, height == 0 ? Material.GRASS_BLOCK : Material.SAND);
                    if (height < -2)
                        data.setRegion(
                                dx, surface + 1, dz, dx + 1, top - 1, dz + 1, Material.WATER);
                    if (IslandLayout.pier(u, v)) {
                        data.setBlock(dx, top, dz, Material.SPRUCE_PLANKS);
                        if (Math.abs(u) == 2 && (v == 6 || v == 10 || v == 14)) {
                            data.setRegion(
                                    dx,
                                    Math.min(surface, top - 1),
                                    dz,
                                    dx + 1,
                                    top + 2,
                                    dz + 1,
                                    Material.STRIPPED_SPRUCE_LOG);
                            data.setBlock(dx, top + 2, dz, Material.LANTERN);
                        }
                    }
                }
            }
        }

        @Override
        public Location getFixedSpawnLocation(World world, Random random) {
            double center = layout.cell() / 2.0;
            return new Location(world, center + 0.5, layout.floorY() + 1, center + 12.5, 180, 0);
        }
    }

    /** One temperate biome everywhere (no snow or ice on the water). */
    private static final class SingleBiome extends BiomeProvider {

        @Override
        public Biome getBiome(WorldInfo info, int x, int y, int z) {
            return Biome.WARM_OCEAN;
        }

        @Override
        public List<Biome> getBiomes(WorldInfo info) {
            return List.of(Biome.WARM_OCEAN);
        }
    }
}
