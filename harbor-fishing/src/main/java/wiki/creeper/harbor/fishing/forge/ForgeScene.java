package wiki.creeper.harbor.fishing.forge;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.Material;

/** Presentation only. A scene receives the settled outcome and never rolls or spends anything. */
final class ForgeScene {
    private ForgeScene() {}

    enum Cue {
        LOAD,
        HEAT,
        LIFT,
        SWING,
        STRIKE,
        SPARKS,
        WIN,
        CRACK,
        BREAK,
        POUR,
        SPLASH,
        STEAM,
        KEEP,
        GRIND,
        POWDER
    }

    // Frame durations in server ticks (proposed). Keep repeated low-tier strikes under a second.
    record Frame(Cue cue, int ticks, Material center, int amount) {
        Frame(Cue cue, int ticks, Material center) {
            this(cue, ticks, center, 1);
        }

        int stageTicks() {
            return switch (cue) {
                case HEAT -> 6;
                case LIFT -> 5;
                case SWING -> 3;
                case WIN, BREAK -> 14;
                default -> ticks;
            };
        }

        boolean glint() {
            return cue == Cue.WIN || cue == Cue.KEEP || cue == Cue.POWDER;
        }

        Map<Integer, Material> slots() {
            Map<Integer, Material> cells = new HashMap<>();
            cells.put(22, center);
            cells.put(31, Material.ANVIL);
            switch (cue) {
                case LOAD -> {
                    cells.put(4, Material.HOPPER);
                    cells.put(13, Material.COBBLESTONE);
                    cells.put(31, Material.BLAST_FURNACE);
                }
                case HEAT -> {
                    cells.put(40, Material.BLAST_FURNACE);
                    pair(cells, 30, Material.MAGMA_BLOCK);
                    pair(cells, 20, Material.FIRE_CHARGE);
                    pair(cells, 12, Material.BLAZE_POWDER);
                }
                case LIFT, SWING -> {
                    cells.put(cue == Cue.LIFT ? 4 : 13, Material.MACE);
                    cells.put(40, Material.BLAST_FURNACE);
                    pair(cells, 30, Material.MAGMA_BLOCK);
                    pair(cells, cue == Cue.LIFT ? 20 : 21, Material.FIRE_CHARGE);
                }
                case STRIKE -> {
                    pair(cells, 21, Material.GLOWSTONE);
                    pair(cells, 12, Material.GLOWSTONE_DUST);
                    pair(cells, 30, Material.SHROOMLIGHT);
                    cells.put(40, Material.MAGMA_BLOCK);
                }
                case SPARKS, CRACK -> {
                    boolean cracked = cue == Cue.CRACK;
                    cells.put(31, cracked ? Material.CHIPPED_ANVIL : Material.ANVIL);
                    pair(cells, 20, cracked ? Material.COAL : Material.FIRE_CHARGE);
                    pair(cells, 11, cracked ? Material.CHARCOAL : Material.BLAZE_POWDER);
                    pair(cells, 29, cracked ? Material.GRAY_DYE : Material.GOLD_NUGGET);
                    pair(cells, 3, cracked ? Material.GUNPOWDER : Material.GLOWSTONE_DUST);
                }
                case WIN, KEEP -> {
                    Material light =
                            cue == Cue.WIN
                                    ? Material.YELLOW_STAINED_GLASS_PANE
                                    : Material.LIGHT_BLUE_STAINED_GLASS_PANE;
                    pair(cells, 21, light);
                    pair(cells, 12, light);
                    pair(cells, 30, light);
                    cells.put(13, cue == Cue.WIN ? Material.NETHER_STAR : Material.ICE);
                    pair(cells, 10, Material.END_CRYSTAL);
                    pair(cells, 28, Material.AMETHYST_SHARD);
                }
                case BREAK -> {
                    cells.put(31, Material.DAMAGED_ANVIL);
                    pair(cells, 19, Material.FLINT);
                    pair(cells, 28, Material.CHARCOAL);
                    pair(cells, 38, Material.GUNPOWDER);
                    pair(cells, 11, Material.GRAY_DYE);
                }
                case POUR, SPLASH, STEAM -> {
                    cells.put(31, Material.CAULDRON);
                    if (cue == Cue.POUR) {
                        cells.put(4, Material.WATER_BUCKET);
                        cells.put(13, Material.LIGHT_BLUE_STAINED_GLASS_PANE);
                        pair(cells, 30, Material.MAGMA_BLOCK);
                    } else if (cue == Cue.SPLASH) {
                        pair(cells, 30, Material.BLUE_STAINED_GLASS_PANE);
                        pair(cells, 21, Material.CYAN_STAINED_GLASS_PANE);
                        pair(cells, 12, Material.LIGHT_BLUE_DYE);
                        pair(cells, 20, Material.LIGHT_BLUE_STAINED_GLASS_PANE);
                    } else {
                        pair(cells, 20, Material.LIGHT_BLUE_DYE);
                        pair(cells, 11, Material.WHITE_DYE);
                        pair(cells, 3, Material.WHITE_STAINED_GLASS_PANE);
                        cells.put(13, Material.BONE_MEAL);
                    }
                }
                case GRIND -> {
                    cells.put(31, Material.GRINDSTONE);
                    pair(cells, 21, Material.IRON_NUGGET);
                    pair(cells, 30, Material.GLOWSTONE_DUST);
                }
                case POWDER -> {
                    cells.put(31, Material.GRINDSTONE);
                    pair(cells, 20, Material.GLOWSTONE_DUST);
                    pair(cells, 12, Material.AMETHYST_SHARD);
                    pair(cells, 29, Material.QUARTZ);
                }
            }
            return cells;
        }

        private static void pair(Map<Integer, Material> cells, int left, Material material) {
            cells.put(left, material);
            cells.put(left + 8 - 2 * (left % 9), material);
        }
    }

    static List<Frame> load() {
        return List.of(
                new Frame(Cue.LOAD, 3, Material.BLAST_FURNACE),
                new Frame(Cue.HEAT, 5, Material.COBBLESTONE));
    }

    static List<Frame> hammer(int step, Material ore, Material result, boolean won) {
        List<Frame> frames = new ArrayList<>();
        frames.add(new Frame(Cue.HEAT, 3, ore));
        int hits = step >= 10 ? 3 : step >= 5 ? 2 : 1;
        for (int i = 0; i < hits; i++) {
            frames.add(new Frame(Cue.LIFT, 3, ore));
            frames.add(new Frame(Cue.SWING, 2, ore));
            frames.add(new Frame(Cue.STRIKE, 2, Material.MACE));
            frames.add(new Frame(won || i < hits - 1 ? Cue.SPARKS : Cue.CRACK, 2, ore));
        }
        frames.add(
                won
                        ? new Frame(Cue.WIN, 6, result)
                        : new Frame(Cue.BREAK, 6, Material.FLINT, step + 1));
        return frames;
    }

    static List<Frame> quench(Material ore, boolean keep) {
        List<Frame> frames = new ArrayList<>();
        frames.add(new Frame(Cue.POUR, 4, ore));
        frames.add(new Frame(Cue.SPLASH, 3, ore));
        frames.add(new Frame(Cue.STEAM, 4, ore));
        if (keep) frames.add(new Frame(Cue.KEEP, 6, ore));
        else frames.addAll(crush(ore));
        return frames;
    }

    static List<Frame> crush(Material ore) {
        return List.of(
                new Frame(Cue.GRIND, 4, ore), new Frame(Cue.POWDER, 6, Material.GLOWSTONE_DUST));
    }
}
