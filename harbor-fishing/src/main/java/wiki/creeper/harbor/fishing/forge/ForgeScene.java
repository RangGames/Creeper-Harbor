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
        THUD,
        WIN_HIT,
        BREAK_HIT,
        WIN,
        BREAK,
        POUR,
        SPLASH,
        STEAM,
        KEEP,
        GRIND,
        POWDER
    }

    // Both displays use the same timing. The final blow and the preceding high-tier thud get a
    // heavier windup.
    record Frame(Cue cue, int ticks, Material center, int amount, boolean heavy) {
        Frame(Cue cue, int ticks, Material center) {
            this(cue, ticks, center, 1, false);
        }

        Frame(Cue cue, int ticks, Material center, boolean heavy) {
            this(cue, ticks, center, 1, heavy);
        }

        boolean glint() {
            return cue == Cue.WIN_HIT
                    || cue == Cue.BREAK_HIT
                    || cue == Cue.WIN
                    || cue == Cue.KEEP
                    || cue == Cue.POWDER;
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
                case STRIKE, THUD -> {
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
                case WIN_HIT, BREAK_HIT -> {
                    pair(cells, 21, Material.GLOWSTONE);
                    pair(cells, 12, Material.FIRE_CHARGE);
                    pair(cells, 30, Material.SHROOMLIGHT);
                    cells.put(13, Material.NETHER_STAR);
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
        // Impact ticks 17, 31, 51. High tiers hold the third beat and resolve at 73.
        boolean high = step >= 10;
        frames.add(new Frame(Cue.HEAT, 4, ore));
        int[] lifts = high ? new int[] {7, 3, 9, 11} : new int[] {7, 3, 9};
        for (int i = 0; i < lifts.length; i++) {
            boolean last = i == lifts.length - 1;
            boolean heavy = i >= 2;
            frames.add(new Frame(Cue.LIFT, lifts[i], ore, heavy));
            frames.add(new Frame(Cue.HOLD, 3, ore, heavy));
            frames.add(new Frame(Cue.SWING, 2, ore, heavy));
            frames.add(new Frame(Cue.CONTACT, 1, ore, heavy));
            if (last) {
                Material settled = won ? result : Material.FLINT;
                int amount = won ? 1 : step + 1;
                frames.add(new Frame(won ? Cue.WIN_HIT : Cue.BREAK_HIT, 2, settled, amount, true));
                frames.add(new Frame(won ? Cue.WIN : Cue.BREAK, 22, settled, amount, false));
                break;
            }
            frames.add(new Frame(heavy ? Cue.THUD : Cue.STRIKE, 1, Material.MACE, heavy));
            frames.add(new Frame(Cue.REBOUND, 2, ore, heavy));
            frames.add(new Frame(Cue.SPARKS, 2, ore, heavy));
        }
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
