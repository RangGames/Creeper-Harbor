package wiki.creeper.harbor.world.islet;

import java.util.*;
import wiki.creeper.harbor.world.api.IsletTheme;

/** Deterministic local geometry, with the waterline at zero. One footprint fits four chunks. */
final class IslandPlan {
    static final int SEA = 28;

    record Cell(int x, int y, int z) {}

    final Map<Cell, String> blocks = new LinkedHashMap<>();
    final List<Cell> nodes = new ArrayList<>();
    private final Map<Cell, Integer> heights = new HashMap<>();
    private final int turn;
    private final Random random;
    final IsletTheme theme;

    IslandPlan(IsletTheme theme, long seed) {
        this.theme = theme;
        random = new Random(seed);
        turn = random.nextInt(4);
        double phase = random.nextDouble() * Math.PI * 2;
        for (int x = -13; x <= 13; x++)
            for (int z = -13; z <= 13; z++) {
                double a = Math.atan2(z, x);
                double r =
                        10.9
                                + 1.1 * Math.sin(3 * a + phase)
                                + .7 * Math.cos(5 * a - phase)
                                + random.nextDouble() * .7;
                double edge = r - Math.hypot(x, z * 1.05);
                double cove = Math.hypot(x - 2, z - 10) - 4.8;
                if (edge < 0 || cove < 0) continue;
                int h = (int) Math.min(4, Math.min(edge, cove) * .56);
                heights.put(new Cell(x, 0, z), h);
                for (int y = 0; y < h; y++)
                    put(x, y, z, theme == IsletTheme.VOLCANO ? "BLACKSTONE" : "SMOOTH_SANDSTONE");
                put(x, h, z, surface(h));
            }
        landmark();
        List<Cell> sites = new ArrayList<>();
        for (var c : heights.keySet()) {
            double d = Math.hypot(c.x, c.z);
            if (top(c.x, c.z) > 0
                    && d >= 5.6
                    && d <= 8.8
                    && !blocks.containsKey(rotate(c.x, top(c.x, c.z) + 1, c.z))) sites.add(c);
        }
        sites.sort(Comparator.comparingInt(Cell::x).thenComparingInt(Cell::z));
        Collections.shuffle(sites, random);
        // Fill a sparse rim first, then relax spacing only for narrow coves.
        for (double gap : new double[] {3.5, 2.5, 1.5}) {
            for (var c : sites) {
                Cell node = rotate(c.x, top(c.x, c.z), c.z);
                if (nodes.stream().anyMatch(n -> Math.hypot(n.x - node.x, n.z - node.z) < gap))
                    continue;
                blocks.put(node, theme.node);
                nodes.add(node);
                if (nodes.size() == 8) return;
            }
        }
    }

    private String surface(int height) {
        if (theme == IsletTheme.VOLCANO) return height <= 1 ? "POLISHED_BLACKSTONE" : "BASALT";
        if (height <= 1) return "SMOOTH_SANDSTONE";
        return switch (theme) {
            case FUNGUS -> "WARPED_WART_BLOCK";
            case REEF -> random.nextBoolean() ? "PRISMARINE" : "LIGHT_BLUE_TERRACOTTA";
            case MOON -> "CALCITE";
            case RUINS -> random.nextBoolean() ? "MOSSY_STONE_BRICKS" : "MOSS_BLOCK";
            case MIRAGE -> "AMETHYST_BLOCK";
            default -> "MOSS_BLOCK";
        };
    }

    private int top(int x, int z) {
        return heights.getOrDefault(new Cell(x, 0, z), 0);
    }

    private Cell rotate(int x, int y, int z) {
        return switch (turn) {
            case 1 -> new Cell(-z, y, x);
            case 2 -> new Cell(-x, y, -z);
            case 3 -> new Cell(z, y, -x);
            default -> new Cell(x, y, z);
        };
    }

    private void put(int x, int y, int z, String m) {
        blocks.put(rotate(x, y, z), m);
    }

    private void pillar(int x, int z, int end, String material) {
        for (int y = top(x, z) + 1; y <= end; y++) put(x, y, z, material);
    }

    private void palm(int x, int z, int h, int lean) {
        pillar(x, z, h - 2, "JUNGLE_WOOD");
        put(x + lean, h - 2, z, "JUNGLE_WOOD");
        put(x + lean, h - 1, z, "JUNGLE_WOOD");
        for (int d = -3; d <= 3; d++) {
            int y = h - (Math.abs(d) == 3 ? 1 : 0);
            put(x + lean + d, y, z, "JUNGLE_LEAVES");
            put(x + lean, y, z + d, "JUNGLE_LEAVES");
            if (Math.abs(d) == 1)
                for (int u : new int[] {1, -1}) put(x + lean + d, h, z + u, "JUNGLE_LEAVES");
        }
        put(x + lean, h + 1, z, "JUNGLE_LEAVES");
    }

    private void landmark() {
        switch (theme) {
            case PALM -> {
                palm(-2, -1, 10, -1);
                palm(4, 1, 8, 1);
            }
            case REEF -> {
                for (int a = -1; a <= 1; a++) {
                    int x = 3 * a, h = 7 + random.nextInt(3);
                    String m =
                            switch (a) {
                                case -1 -> "PINK_CONCRETE";
                                case 0 -> "MAGENTA_TERRACOTTA";
                                default -> "ORANGE_TERRACOTTA";
                            };
                    pillar(x, a, h, m);
                    for (int s : new int[] {1, -1}) {
                        put(x, h - 2, a + s, m);
                        put(x, h - 1, a + s, m);
                        put(x, h, a + s, "SEA_LANTERN");
                    }
                }
            }
            case FUNGUS -> {
                for (int x : new int[] {-2, 3}) {
                    int h = x < 0 ? 9 : 7;
                    pillar(x, -1, h, "MUSHROOM_STEM");
                    for (int u = -2; u <= 2; u++)
                        for (int v = -2; v <= 2; v++)
                            if (Math.hypot(u, v) < 2.6)
                                put(
                                        x + u,
                                        h + (Math.abs(u) < 2 && Math.abs(v) < 2 ? 1 : 0),
                                        v - 1,
                                        "RED_MUSHROOM_BLOCK");
                    put(x + 1, h - 1, -1, "SHROOMLIGHT");
                }
            }
            case PIRATE -> {
                pillar(0, 0, 12, "DARK_OAK_WOOD");
                for (int x = -3; x <= 3; x++) put(x, 10, 0, "DARK_OAK_WOOD");
                for (int x = -2; x <= 2; x++)
                    for (int y = 7; y <= 9; y++)
                        put(
                                x,
                                y,
                                y == 8 ? 2 : 1,
                                ((Math.abs(x) == 1 && y == 8) || (x == 0 && y == 7))
                                        ? "WHITE_WOOL"
                                        : "BLACK_WOOL");
                put(1, 12, 0, "RED_WOOL");
                put(2, 12, 0, "RED_WOOL");
            }
            case MOON -> {
                for (int x = -3; x <= 3; x++)
                    for (int y = -3; y <= 3; y++)
                        if (Math.hypot(x, y) <= 3.2 && Math.hypot(x - 1.6, y - 1) > 2.7)
                            put(
                                    x,
                                    8 + y,
                                    0,
                                    (x + y) % 2 == 0 ? "PEARLESCENT_FROGLIGHT" : "AMETHYST_BLOCK");
            }
            case VOLCANO -> {
                for (int x = -3; x <= 3; x++)
                    for (int z = -3; z <= 3; z++) {
                        double d = Math.hypot(x, z);
                        if (d < 3.5) pillar(x, z, d < 1.5 ? 7 : 10 - (int) d, "BASALT");
                        if (d < 1.5) put(x, 7, z, "SHROOMLIGHT");
                    }
            }
            case RUINS -> {
                for (int x : new int[] {-2, 2}) {
                    pillar(x, 0, 8, "CHISELED_STONE_BRICKS");
                    put(x, 7, 0, "SEA_LANTERN");
                }
                for (int x = -3; x <= 3; x++) put(x, 9, 0, "MOSSY_STONE_BRICKS");
                put(0, 10, 0, "LODESTONE");
            }
            case MIRAGE -> {
                for (int a = -2; a <= 2; a++) {
                    int h = 11 - 2 * Math.abs(a);
                    pillar(2 * a, a, h, "AMETHYST_BLOCK");
                    put(2 * a, h + 1, a, "SEA_LANTERN");
                }
            }
        }
    }
}
