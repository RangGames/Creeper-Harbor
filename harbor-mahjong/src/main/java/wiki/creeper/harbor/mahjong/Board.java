package wiki.creeper.harbor.mahjong;

import java.util.BitSet;
import java.util.Random;
import org.bukkit.Bukkit;
import org.bukkit.GameRules;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.WorldCreator;
import org.bukkit.block.data.BlockData;
import org.bukkit.generator.ChunkGenerator;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.mahjong.engine.Screen;

/**
 * The panels the shader reads, in a void world of their own: one 64×17 slab of concrete per seated
 * player, high above the clouds with a layer of light blocks under it, seen from a camera 36 blocks
 * below looking straight up (the geometry of the original map). Row 0 holds the 8 calibration
 * colors; each byte of the {@link Screen} is three cells of octal digits, low digit first.
 */
final class Board {

    static final String WORLD = "harbor_mahjong";

    /** Board height: the top of the build limit, far above the clouds. */
    static final int TOP = 319;

    /** Slots are this far apart, beyond the view distance of each other. */
    static final int SPACING = 256;

    static final int WIDTH = 64;
    static final int ROWS = 16;

    private static final Material[] DIGITS = {
        Material.WHITE_CONCRETE,
        Material.CYAN_CONCRETE,
        Material.MAGENTA_CONCRETE,
        Material.BLUE_CONCRETE,
        Material.YELLOW_CONCRETE,
        Material.LIME_CONCRETE,
        Material.RED_CONCRETE,
        Material.BLACK_CONCRETE
    };

    private final Plugin plugin;
    private final BlockData[] digits = new BlockData[8];
    private final BlockData light = Bukkit.createBlockData("minecraft:light[level=15]");
    private final BitSet used = new BitSet();
    private @Nullable World world;

    Board(Plugin plugin) {
        this.plugin = plugin;
        for (int i = 0; i < 8; i++) {
            digits[i] = DIGITS[i].createBlockData();
        }
    }

    /** Loads or creates the world (main thread). */
    @Nullable World world() {
        World w = world;
        if (w != null) {
            return w;
        }
        w = Bukkit.getWorld(WORLD);
        if (w == null) {
            w =
                    new WorldCreator(WORLD)
                            .environment(World.Environment.NORMAL)
                            .generateStructures(false)
                            .generator(new Empty())
                            .createWorld();
            if (w == null) {
                return null;
            }
        }
        w.setGameRule(GameRules.SPAWN_MOBS, false);
        w.setGameRule(GameRules.ADVANCE_TIME, false);
        w.setGameRule(GameRules.ADVANCE_WEATHER, false);
        w.setTime(6000);
        w.setStorm(false);
        w.setAutoSave(false);
        world = w;
        return w;
    }

    /** Takes a free slot and lays out its board. -1 when the world is missing. */
    int claim() {
        World w = world();
        if (w == null) {
            return -1;
        }
        int slot = used.nextClearBit(0);
        used.set(slot);
        int x0 = slot * SPACING;
        for (int cx = x0 >> 4; cx <= (x0 + WIDTH - 1) >> 4; cx++) {
            for (int cz = 0; cz <= ROWS >> 4; cz++) {
                w.addPluginChunkTicket(cx, cz, plugin);
            }
        }
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z <= ROWS; z++) {
                w.getBlockAt(x0 + x, TOP - 1, z).setBlockData(light, false);
                BlockData cell = z == ROWS ? digits[x / 8] : digits[0];
                w.getBlockAt(x0 + x, TOP, z).setBlockData(cell, false);
            }
        }
        // Light at the camera too (as the original): in the board's shade the client darkens the
        // screen corners (vignette), which would spoil the signal pixels the menu blur reads
        cameraLight(w, slot, light);
        return slot;
    }

    /** Clears a slot's board and frees it. */
    void release(int slot) {
        World w = world;
        if (w == null || slot < 0) {
            return;
        }
        int x0 = slot * SPACING;
        BlockData air = Material.AIR.createBlockData();
        for (int x = 0; x < WIDTH; x++) {
            for (int z = 0; z <= ROWS; z++) {
                w.getBlockAt(x0 + x, TOP - 1, z).setBlockData(air, false);
                w.getBlockAt(x0 + x, TOP, z).setBlockData(air, false);
            }
        }
        cameraLight(w, slot, air);
        for (int cx = x0 >> 4; cx <= (x0 + WIDTH - 1) >> 4; cx++) {
            for (int cz = 0; cz <= ROWS >> 4; cz++) {
                w.removePluginChunkTicket(cx, cz, plugin);
            }
        }
        used.clear(slot);
    }

    /** The three blocks around the camera (below, at, above). */
    private void cameraLight(World w, int slot, BlockData data) {
        Location cam = camera(slot);
        for (int dy = -1; dy <= 1; dy++) {
            w.getBlockAt(cam.getBlockX(), cam.getBlockY() + dy, cam.getBlockZ())
                    .setBlockData(data, false);
        }
    }

    /** Where the camera of a slot sits (looking straight up at the board). */
    Location camera(int slot) {
        World w = world;
        if (w == null) {
            throw new IllegalStateException("mahjong world not loaded");
        }
        return new Location(
                w, slot * SPACING + WIDTH / 2.0, TOP - 36, (ROWS + 1) / 2.0, 180f, -90f);
    }

    /** Writes the bytes that differ from {@code shown} (all of them when null). */
    void write(int slot, byte @Nullable [] shown, byte[] next) {
        World w = world;
        if (w == null) {
            return;
        }
        int x0 = slot * SPACING;
        for (int i = 0; i < next.length; i++) {
            int b = next[i] & 255;
            int changed = shown == null ? 255 : (shown[i] ^ b) & 255;
            if (changed == 0) continue;
            for (int d = 0; d < 3; d++) {
                // One byte spans three concrete blocks. Only rewrite changed octal digits.
                if ((changed & (7 << (3 * d))) == 0) continue;
                int cell = 3 * i + d;
                int digit = (b >> (3 * d)) & 7;
                int x = x0 + cell % WIDTH;
                int z = ROWS - 1 - cell / WIDTH;
                w.getBlockAt(x, TOP, z).setBlockData(digits[digit], false);
            }
        }
    }

    /** Nothing but void. */
    private static final class Empty extends ChunkGenerator {

        @Override
        public boolean shouldGenerateNoise() {
            return false;
        }

        @Override
        public boolean shouldGenerateSurface() {
            return false;
        }

        @Override
        public boolean shouldGenerateCaves() {
            return false;
        }

        @Override
        public boolean shouldGenerateDecorations() {
            return false;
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
            return new Location(world, 0.5, 200, 0.5);
        }
    }
}
