package wiki.creeper.harbor.tools.arena;

import static wiki.creeper.harbor.tools.arena.BossArenas.b;
import static wiki.creeper.harbor.tools.arena.BossArenas.edge;

import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.tools.arena.BossArenas.Pad;
import wiki.creeper.harbor.tools.arena.BossArenas.Shape;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * Parts the boss ships are built from (proposed): a hull outline with a pointed bow and a narrower
 * transom, planking from the deck down to two rows under the water, a bulwark with a rail that
 * rises at the bow, masts, yards and sails with a belly, and a last pass that joins fences, bars
 * and walls to their neighbours (a placed structure does not update block shapes).
 */
final class ShipKit {

    private ShipKit() {}

    /**
     * Hull outline, in offsets from the slot center (-z is the bow).
     *
     * @param w half beam
     * @param bow distance from the center to the bow tip
     * @param stern distance from the center to the transom
     * @param bowLen rows over which the bow widens from its tip to the full beam
     */
    record Hull(int w, int bow, int stern, int bowLen) {

        /** Half width of a row, -1 outside the hull. */
        int half(int dz) {
            if (dz < -bow || dz > stern) {
                return -1;
            }
            int fromBow = dz + bow;
            int h = w;
            if (fromBow < bowLen) {
                h = (int) Math.round(w * Math.sqrt((double) fromBow / bowLen));
            }
            int fromStern = stern - dz;
            if (fromStern == 0) {
                h = Math.min(h, w - 2);
            } else if (fromStern == 1) {
                h = Math.min(h, w - 1);
            }
            return h;
        }

        /** The outline shrunk by {@code inset} on every side (the hull under the water). */
        Shape layer(int inset) {
            return (dx, dz) -> {
                int h = half(dz);
                return h >= 0
                        && Math.abs(dx) <= h - inset
                        && dz >= -bow + inset
                        && dz <= stern - inset / 2;
            };
        }

        Shape top() {
            return layer(0);
        }

        /** Whether a row is one of the first {@code rows} rows of the bow. */
        boolean bowRow(int dz, int rows) {
            return dz < -bow + rows;
        }
    }

    /**
     * Materials of a hull.
     *
     * @param deck deck floor
     * @param wale the deck's outer ring (the strake at deck height)
     * @param stripe the row under the wale
     * @param side the rest of the side down to the waterline
     * @param bottom under the water
     * @param bulwark the low wall around the deck
     * @param rail on top of the bulwark, or null for none
     */
    record Look(
            Block deck,
            Block wale,
            Block stripe,
            Block side,
            Block bottom,
            Block bulwark,
            @Nullable Block rail) {}

    /**
     * Builds a hull: the deck at y 0, sides down to the water ({@code freeboard} rows: the deck
     * floats that high), two narrowing rows under the water, and the bulwark, one block high and
     * two in the first {@code bowRise} rows of the bow, with the rail on top.
     */
    static void hull(Pad p, Hull h, int freeboard, Look look, int bowRise) {
        Shape top = h.top();
        p.layer(top, 0, look.deck());
        p.rim(top, 0, look.wale());
        for (int y = -1; y >= -freeboard; y--) {
            p.layer(top, y, y == -1 ? look.stripe() : look.side());
        }
        p.layer(h.layer(1), -freeboard - 1, look.bottom());
        p.layer(h.layer(2), -freeboard - 2, look.bottom());
        Block rail = look.rail();
        for (int dz = -h.bow(); dz <= h.stern(); dz++) {
            for (int dx = -h.w(); dx <= h.w(); dx++) {
                if (!edge(top, dx, dz)) {
                    continue;
                }
                int height = h.bowRow(dz, bowRise) ? 2 : 1;
                p.column(dx, dz, 1, height, look.bulwark());
                if (rail != null) {
                    p.set(dx, height + 1, dz, rail);
                }
            }
        }
    }

    /** Clears a hole through the deck down to the water line (open water shows). */
    static void hole(Pad p, int dx, int dz, int freeboard) {
        for (int y = 0; y >= -freeboard; y--) {
            p.set(dx, y, dz, RoomCanvas.VOID);
        }
    }

    /** A fence post on the rail with a lantern on top. */
    static void lamp(Pad p, int dx, int y, int dz, Block post) {
        p.set(dx, y, dz, post);
        p.set(dx, y + 1, dz, BossArenas.LANTERN);
    }

    /** A vertical mast from {@code y1} to {@code y2}. */
    static void mast(Pad p, int dz, int y1, int y2, Block log) {
        p.column(0, dz, y1, y2, log);
    }

    /** A yard (spar across the ship) at height y. */
    static void yard(Pad p, int dz, int y, int half, Block logX) {
        for (int dx = -half; dx <= half; dx++) {
            p.set(dx, y, dz, logX);
        }
    }

    /**
     * A square sail hanging in front of the mast (plane z = mast - 1) from y1 to y2, filled by the
     * wind: the middle columns and rows bulge one more block toward the bow. Rows listed in {@code
     * bands} take the band color.
     */
    static void sail(
            Pad p, int mastZ, int half, int y1, int y2, Block cloth, Block band, int... bands) {
        for (int y = y1; y <= y2; y++) {
            boolean isBand = false;
            for (int r : bands) {
                isBand |= r == y;
            }
            Block c = isBand ? band : cloth;
            for (int dx = -half; dx <= half; dx++) {
                boolean belly = Math.abs(dx) <= half - 2 && y > y1 && y < y2;
                p.set(dx, y, belly ? mastZ - 2 : mastZ - 1, c);
            }
        }
    }

    /** A pennant flying off the mast top toward +x. */
    static void pennant(Pad p, int dz, int y, Block cloth) {
        p.set(0, y, dz, b("dark_oak_fence"));
        p.set(1, y, dz, cloth);
        p.set(2, y, dz, cloth);
    }

    // ------------------------------------------------------------------ Connections

    /** Blocks that are not full cubes (fences and bars do not join them). */
    private static final List<String> PARTIAL =
            List.of(
                    "slab",
                    "stairs",
                    "fence",
                    "lantern",
                    "trapdoor",
                    "carpet",
                    "pane",
                    "bars",
                    "door",
                    "wall",
                    "chain",
                    "rod",
                    "lily",
                    "torch",
                    "air",
                    "water",
                    "structure_void",
                    "sea_pickle",
                    "coral_fan",
                    "moss_carpet");

    private static boolean full(Block block) {
        String n = block.name();
        for (String part : PARTIAL) {
            if (n.contains(part)) {
                return false;
            }
        }
        return true;
    }

    private static boolean fence(Block block) {
        return block.name().endsWith("_fence");
    }

    private static boolean thin(Block block) {
        String n = block.name();
        return n.endsWith("iron_bars") || n.endsWith("_pane") || n.endsWith("_wall");
    }

    /** Joins every fence, bar, pane and wall to the neighbours it would join in the game. */
    static void connect(Pad p) {
        RoomCanvas cv = p.cv;
        String[] dirs = {"north", "south", "west", "east"};
        int[][] off = {{0, -1}, {0, 1}, {-1, 0}, {1, 0}};
        for (int x = 0; x < cv.sx; x++) {
            for (int y = 0; y < cv.sy; y++) {
                for (int z = 0; z < cv.sz; z++) {
                    Block here = cv.get(x, y, z);
                    boolean isFence = fence(here);
                    boolean isThin = thin(here);
                    if (!isFence && !isThin) {
                        continue;
                    }
                    boolean wall = here.name().endsWith("_wall");
                    Map<String, String> props = new TreeMap<>(here.props());
                    for (int i = 0; i < 4; i++) {
                        int nx = x + off[i][0];
                        int nz = z + off[i][1];
                        Block n =
                                nx < 0 || nz < 0 || nx >= cv.sx || nz >= cv.sz
                                        ? RoomCanvas.VOID
                                        : cv.get(nx, y, nz);
                        boolean join = full(n) || (isFence ? fence(n) : thin(n));
                        props.put(dirs[i], wall ? (join ? "low" : "none") : String.valueOf(join));
                    }
                    if (wall) {
                        props.put("up", "true");
                    }
                    cv.set(x, y, z, new Block(here.name(), props));
                }
            }
        }
    }
}
