package wiki.creeper.harbor.boss.instance;

import java.util.List;
import java.util.Random;
import org.bukkit.Bukkit;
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
import org.slf4j.Logger;

/**
 * The raid world of a server that hosts instances (an instance server, or the main server with
 * balance.yml boss.instance.local; proposed): open deep sea everywhere, so every arena cell is the
 * same water and the arena structure of the boss is all there is to stand on. The surface (top
 * water block) is at {@link #SURFACE}, the y of the arena slots in bosses/raid.yml.
 */
public final class InstanceWorld {

    /** Top water block. */
    public static final int SURFACE = 62;

    /** Top block of the sea floor. */
    private static final int FLOOR = 30;

    private InstanceWorld() {}

    /** Loads or creates the world (main thread). */
    public static @Nullable World ensure(String name, Logger log) {
        World existing = Bukkit.getWorld(name);
        if (existing != null) {
            return existing;
        }
        World world =
                new WorldCreator(name)
                        .environment(World.Environment.NORMAL)
                        // Purpur 26.4 needs a flat delegate to run the custom noise generator.
                        .type(org.bukkit.WorldType.FLAT)
                        .generateStructures(false)
                        .generator(new Sea())
                        .biomeProvider(new DeepOcean())
                        .createWorld();
        if (world == null) {
            log.error("레이드 월드 {}를 만들지 못했습니다", name);
            return null;
        }
        world.setGameRule(GameRules.SPAWN_MONSTERS, false);
        world.setGameRule(GameRules.SPAWN_PATROLS, false);
        world.setGameRule(GameRules.SPAWN_PHANTOMS, false);
        world.setGameRule(GameRules.SPAWN_WANDERING_TRADERS, false);
        world.setGameRule(GameRules.SPAWN_MOBS, false);
        world.setGameRule(GameRules.ADVANCE_TIME, false);
        world.setGameRule(GameRules.ADVANCE_WEATHER, false);
        world.setTime(18000);
        log.info("레이드 월드 {}를 불러왔습니다 (수면 y {})", name, SURFACE);
        return world;
    }

    /** Flat sea: bedrock, a deepslate and gravel floor, water up to the surface. */
    private static final class Sea extends ChunkGenerator {

        @Override
        public void generateNoise(WorldInfo info, Random random, int x, int z, ChunkData chunk) {
            int min = chunk.getMinHeight();
            chunk.setRegion(0, min, 0, 16, min + 1, 16, Material.BEDROCK);
            chunk.setRegion(0, min + 1, 0, 16, FLOOR - 2, 16, Material.DEEPSLATE);
            chunk.setRegion(0, FLOOR - 2, 0, 16, FLOOR + 1, 16, Material.GRAVEL);
            chunk.setRegion(0, FLOOR + 1, 0, 16, SURFACE + 1, 16, Material.WATER);
        }

        @Override
        public boolean shouldGenerateMobs() {
            return false;
        }

        @Override
        public boolean shouldGenerateStructures() {
            return false;
        }

        @Override
        public @Nullable Location getFixedSpawnLocation(World world, Random random) {
            return new Location(world, 0.5, SURFACE + 2, 0.5);
        }
    }

    /** Deep ocean everywhere (water color and fog). */
    private static final class DeepOcean extends BiomeProvider {

        @Override
        public Biome getBiome(WorldInfo info, int x, int y, int z) {
            return Biome.DEEP_OCEAN;
        }

        @Override
        public List<Biome> getBiomes(WorldInfo info) {
            return List.of(Biome.DEEP_OCEAN);
        }
    }
}
