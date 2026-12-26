package wiki.creeper.harbor.boss.dungeon;

import java.util.ArrayList;
import java.util.List;

/** Display geometry, relative to the first air block at the water surface. No physical blocks. */
final class PalaceGate {
    record Part(int x, int y, int z, int width, int height, int depth, String material) {}

    private PalaceGate() {}

    static List<Part> parts() {
        String dark = "DARK_PRISMARINE", gold = "GOLD_BLOCK", lamp = "SEA_LANTERN";
        String jade = "WAXED_OXIDIZED_CUT_COPPER", ink = "DEEPSLATE_TILES";
        List<Part> parts = new ArrayList<>();
        for (int side : new int[] {-1, 1}) {
            int x = side * 5;
            parts.add(new Part(x - 1, -2, -1, 3, 3, 3, ink));
            parts.add(new Part(x - 1, 1, -1, 3, 1, 3, jade));
            parts.add(new Part(x, 2, 0, 1, 4, 1, dark));
            parts.add(new Part(x, 2, 1, 1, 3, 1, lamp));
            parts.add(new Part(x, 2, -1, 1, 3, 1, lamp));
            parts.add(new Part(x - 1, 5, -1, 3, 1, 3, gold));
            parts.add(new Part(x - 1, 6, -1, 3, 1, 3, dark));
            parts.add(new Part(x, 7, 0, 1, 1, 1, lamp));
            for (int i = 1; i <= 3; i++) {
                parts.add(new Part(x - side * i, 4 + i, 0, 1, 2, 1, jade));
                parts.add(new Part(x - side * i, 4 + i, 1, 1, 1, 1, gold));
            }
        }
        parts.add(new Part(-1, 8, 0, 3, 1, 1, dark));
        parts.add(new Part(0, 7, 0, 1, 3, 1, lamp));
        parts.add(new Part(0, 8, 1, 1, 1, 1, gold));
        return List.copyOf(parts);
    }
}
