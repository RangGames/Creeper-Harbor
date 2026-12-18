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
        HOLD,
        SWING,
        CONTACT,
        STRIKE,
        REBOUND,
        SPARKS,
        RETREAT,
        WAIT,
        WIN,
        BREAK,
        POUR,
        SPLASH,
        STEAM,
        KEEP,
        GRIND,
        POWDER
    }

    // Both displays use the same timing. Only the last blow gets the heavier windup.
    record Frame(Cue cue, int ticks, Material center, int amount, boolean heavy) {
        Frame(Cue cue, int ticks, Material center) {
            this(cue, ticks, center, 1, false);
        }

        Frame(Cue cue, int ticks, Material center, boolean heavy) {
            this(cue, ticks, center, 1, heavy);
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
                case LIFT, HOLD, SWING, CONTACT -> {
                    cells.put((cue == Cue.LIFT || cue == Cue.HOLD) ? 4 : 13, Material.MACE);
                    cells.put(40, Material.BLAST_FURNACE);
                    pair(cells, 30, Material.MAGMA_BLOCK);
                    pair(
                            cells,
                            (cue == Cue.LIFT || cue == Cue.HOLD) ? 20 : 21,
                            Material.FIRE_CHARGE);
                }
                case STRIKE -> {
                    pair(cells, 21, Material.GLOWSTONE);
                    pair(cells, 12, Material.GLOWSTONE_DUST);
                    pair(cells, 30, Material.SHROOMLIGHT);
                    cells.put(40, Material.MAGMA_BLOCK);
                }
                case REBOUND, SPARKS -> {
                    cells.put(13, Material.MACE);
                    pair(cells, 20, Material.FIRE_CHARGE);
                    pair(cells, 11, Material.BLAZE_POWDER);
                    pair(cells, 29, Material.GOLD_NUGGET);
                    pair(cells, 3, Material.GLOWSTONE_DUST);
                }
                case RETREAT -> cells.put(3, Material.MACE);
                case WAIT -> {}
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
        // At 20 TPS: strike on ticks 19/37 or 17/31/51, reveal on 49 or 67.
        boolean high = step >= 10;
        frames.add(new Frame(Cue.HEAT, 4, ore));
        int[] lifts = high ? new int[] {7, 3, 9} : new int[] {9, 7};
        for (int i = 0; i < lifts.length; i++) {
            boolean last = i == lifts.length - 1;
            frames.add(new Frame(Cue.LIFT, lifts[i], ore, last));
            frames.add(new Frame(Cue.HOLD, 3, ore, last));
            frames.add(new Frame(Cue.SWING, 2, ore, last));
            frames.add(new Frame(Cue.CONTACT, 1, ore, last));
            frames.add(new Frame(Cue.STRIKE, 1, Material.MACE, last));
            frames.add(new Frame(Cue.REBOUND, 2, ore, last));
            frames.add(new Frame(Cue.SPARKS, 2, ore, last));
        }
        frames.add(new Frame(Cue.RETREAT, 5, ore));
        frames.add(new Frame(Cue.WAIT, high ? 6 : 2, ore));
        frames.add(
                won
                        ? new Frame(Cue.WIN, 22, result)
                        : new Frame(Cue.BREAK, 22, Material.FLINT, step + 1, false));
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
