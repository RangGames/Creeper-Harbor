package wiki.creeper.harbor.tools.arena;

import static wiki.creeper.harbor.tools.arena.BossArenas.b;
import static wiki.creeper.harbor.tools.arena.ShipKit.hole;
import static wiki.creeper.harbor.tools.arena.ShipKit.hull;
import static wiki.creeper.harbor.tools.arena.ShipKit.lamp;
import static wiki.creeper.harbor.tools.arena.ShipKit.mast;
import static wiki.creeper.harbor.tools.arena.ShipKit.pennant;
import static wiki.creeper.harbor.tools.arena.ShipKit.sail;
import static wiki.creeper.harbor.tools.arena.ShipKit.yard;

import wiki.creeper.harbor.tools.arena.BossArenas.Arena;
import wiki.creeper.harbor.tools.arena.BossArenas.Pad;
import wiki.creeper.harbor.tools.arena.ShipKit.Hull;
import wiki.creeper.harbor.tools.arena.ShipKit.Look;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * The boss ships (proposed). Each deck floats above the water by its freeboard (the slot center of
 * the boss definitions is that many blocks over the sea surface), so the hull shows. The open deck
 * within |x| &lt;= 3, z -3..4 stays flat and free; masts, cabins and cargo stand around it, and the
 * bow side (-z, where the boss comes up) stays low so the boss is seen from the deck.
 */
final class BossShips {

    private BossShips() {}

    /** Sea surface under the deck of each ship: the deck is this many blocks above it. */
    static final int SWAMP_FREEBOARD = 1;

    static final int WRECK_FREEBOARD = 1;
    static final int RESEARCH_FREEBOARD = 2;
    static final int GALLEON_FREEBOARD = 3;

    private static final Block DARK_FENCE = b("dark_oak_fence");

    private static Block stairs(String name, String facing, String half) {
        return b(name, "facing", facing, "half", half, "shape", "straight");
    }

    private static Block trapdoor(String name) {
        return b(name, "facing", "north", "half", "bottom", "open", "false");
    }

    // ------------------------------------------------------------------ Swamp boat

    /**
     * boss/swamp_catfish: a flat mangrove swamp boat with a thatched shelter over the stern, a
     * lantern pole at the blunt bow and lily pads on the water around it.
     */
    static Arena swampBoat() {
        int f = SWAMP_FREEBOARD;
        Pad p = new Pad(9, 10, 11, 4, 7);
        Hull h = new Hull(5, 7, 8, 3);
        Block fence = b("mangrove_fence");
        hull(
                p,
                h,
                f,
                new Look(
                        b("mangrove_planks"),
                        b("stripped_mangrove_log", "axis", "z"),
                        b("stripped_mangrove_log", "axis", "z"),
                        b("mangrove_log", "axis", "z"),
                        b("muddy_mangrove_roots"),
                        fence,
                        null),
                0);
        // Bow pole with a lantern; posts with lanterns along the sides
        p.column(0, -7, 1, 3, fence);
        p.set(0, 4, -7, BossArenas.LANTERN);
        for (int side = -1; side <= 1; side += 2) {
            lamp(p, 5 * side, 2, -3, fence);
            lamp(p, 5 * side, 2, 3, fence);
            // Moss in the bow corners, barrels under the shelter
            p.set(3 * side, 1, -5, b("moss_carpet"));
            p.set(4 * side, 1, -4, b("moss_carpet"));
            p.set(2 * side, 1, -6, b("moss_carpet"));
            p.set(3 * side, 1, 7, b("barrel", "facing", "up"));
            // Shelter posts
            p.column(4 * side, 5, 1, 3, fence);
            p.column(3 * side, 8, 1, 3, fence);
        }
        // Pitched roof of dark spruce, mossy at the eaves, a slab ridge
        for (int dz = 4; dz <= 9; dz++) {
            for (int side = -1; side <= 1; side += 2) {
                String facing = side < 0 ? "east" : "west";
                p.set(5 * side, 4, dz, stairs("spruce_stairs", facing, "bottom"));
                p.set(4 * side, 4, dz, stairs("spruce_stairs", facing, "bottom"));
                p.set(3 * side, 5, dz, stairs("spruce_stairs", facing, "bottom"));
                p.set(2 * side, 5, dz, stairs("spruce_stairs", facing, "bottom"));
                p.set(side, 6, dz, b("spruce_slab", "type", "bottom"));
            }
            p.set(0, 6, dz, b("spruce_slab", "type", "bottom"));
            // Moss hanging over the eaves
            if (Math.floorMod(dz, 2) == 0) {
                p.set(5, 5, dz, b("moss_carpet"));
                p.set(-5, 5, dz, b("moss_carpet"));
            }
        }
        p.set(0, 5, 6, b("lantern", "hanging", "true"));
        // Lily pads on the water
        int water = -f + 1;
        int[][] pads = {{7, -4}, {8, 1}, {7, 6}, {-7, -2}, {-8, 3}, {-6, 8}, {3, -9}, {-4, -9}};
        for (int[] pad : pads) {
            p.set(pad[0], water, pad[1], b("lily_pad"));
        }
        ShipKit.connect(p);
        return p.done();
    }

    // ------------------------------------------------------------------ Wreck

    /**
     * boss/wreck_moray: a wreck settled low in the water: broken bulwark, holes in the deck, the
     * mast snapped off and lying alongside with its torn sail, and rock rings around the four holes
     * the moray hides in (bosses/sea.yml mechanic points).
     */
    static Arena wreck() {
        int f = WRECK_FREEBOARD;
        Pad p = new Pad(13, 20, 11, 5, 6);
        Hull h = new Hull(5, 10, 8, 5);
        Block dark = b("dark_oak_planks");
        hull(
                p,
                h,
                f,
                new Look(
                        b("spruce_planks"),
                        b("stripped_dark_oak_log", "axis", "z"),
                        dark,
                        dark,
                        b("mossy_cobblestone"),
                        dark,
                        b("dark_oak_slab", "type", "bottom")),
                2);
        // Broken bulwark (gaps down to the deck)
        int[][] gaps = {{5, 1}, {5, 2}, {5, 3}, {-5, -2}, {-5, -1}, {-5, 6}, {4, 8}};
        for (int[] g : gaps) {
            p.column(g[0], g[1], 1, 3, RoomCanvas.VOID);
        }
        // Holes in the deck, splintered boards standing up at their edges
        int[][] holes = {{4, -5}, {3, -6}, {-4, 6}, {-3, 7}};
        for (int[] o : holes) {
            hole(p, o[0], o[1], f);
        }
        p.set(4, 1, -4, b("spruce_trapdoor", "facing", "south", "half", "bottom", "open", "true"));
        p.set(2, 1, -6, b("spruce_trapdoor", "facing", "east", "half", "bottom", "open", "true"));
        p.set(-4, 1, 5, b("spruce_trapdoor", "facing", "south", "half", "bottom", "open", "true"));
        // Mast stump behind the helm, jagged top
        mast(p, 6, 1, 3, b("dark_oak_log", "axis", "y"));
        p.set(0, 4, 6, DARK_FENCE);
        p.set(1, 3, 6, b("cobweb"));
        // The rest of the mast floats off the port side; its yard and torn sail beside it
        int water = -f;
        for (int dz = -4; dz <= 7; dz++) {
            p.set(-8, water, dz, b("dark_oak_log", "axis", "z"));
        }
        for (int dx = -11; dx <= -9; dx++) {
            p.set(dx, water, 2, b("dark_oak_log", "axis", "x"));
        }
        int[][] cloth = {{-9, -1}, {-10, -1}, {-9, 0}, {-10, 0}, {-11, 0}, {-9, 1}, {-10, 3}};
        for (int[] c : cloth) {
            p.set(c[0], water, c[1], b("white_wool"));
        }
        p.set(-9, water, 4, b("light_gray_wool"));
        // Lamps that still burn, crates that stayed aboard, moss on the old planks
        for (int side = -1; side <= 1; side += 2) {
            lamp(p, 5 * side, 2, -4, DARK_FENCE);
            p.set(3 * side, 1, 7, b("barrel", "facing", "up"));
            p.set(4 * side, 1, -7, b("moss_carpet"));
            p.set(3 * side, 1, -8, b("moss_carpet"));
        }
        p.set(4, 1, 7, b("barrel", "facing", "east"));
        p.set(4, 1, 6, b("moss_carpet"));
        // Rock rings around the moray's holes (bosses/sea.yml wreck_moray mechanic points)
        int[][] dens = {{-8, -11}, {8, -11}, {0, -17}, {11, -3}};
        for (int i = 0; i < dens.length; i++) {
            den(p, dens[i][0], dens[i][1], water, i);
        }
        ShipKit.connect(p);
        return p.done();
    }

    /**
     * A broken ring of rocks around a hole, flush with the water with a few stones standing out;
     * {@code seed} turns the gaps and the standing stones so no two rings look alike. The middle
     * stays open water with a sea pickle glowing at the bottom.
     */
    private static void den(Pad p, int cx, int cz, int water, int seed) {
        for (int dx = -2; dx <= 2; dx++) {
            for (int dz = -2; dz <= 2; dz++) {
                int d2 = dx * dx + dz * dz;
                int turn = dx * (3 + seed) + dz * (5 - seed) + seed;
                if (d2 < 2 || d2 > 5 || Math.floorMod(turn, 5) == 0) {
                    continue;
                }
                p.set(cx + dx, water - 2, cz + dz, b("brain_coral_block"));
                p.set(cx + dx, water - 1, cz + dz, b("tuff"));
                p.set(
                        cx + dx,
                        water,
                        cz + dz,
                        Math.floorMod(turn, 3) == 0 ? b("tuff") : b("mossy_cobblestone"));
                if (Math.floorMod(turn, 7) == 1) {
                    p.set(cx + dx, water + 1, cz + dz, b("mossy_cobblestone_wall"));
                } else if (Math.floorMod(turn, 7) == 4) {
                    p.set(cx + dx, water + 1, cz + dz, b("moss_carpet"));
                }
            }
        }
        p.set(cx, water - 3, cz, b("tuff"));
        p.set(cx, water - 2, cz, Block.of("sea_pickle", "pickles", "4"));
    }

    // ------------------------------------------------------------------ Research ship

    /**
     * boss/trench_giant_squid, boss/trench_lord_story: a deep-sea research ship: steel hull with a
     * copper band, bar railing, floor lights, an A-frame at the bow holding a small submersible,
     * cargo containers and a white bridge house with a sonar mast at the stern.
     */
    static Arena researchShip() {
        int f = RESEARCH_FREEBOARD;
        Pad p = new Pad(9, 13, 12, 5, 13);
        Hull h = new Hull(6, 11, 9, 6);
        Block bars = b("iron_bars");
        Block light = b("sea_lantern");
        Block copper = b("waxed_oxidized_cut_copper");
        hull(
                p,
                h,
                f,
                new Look(
                        b("dark_prismarine"),
                        b("polished_deepslate"),
                        b("waxed_weathered_cut_copper"),
                        b("deepslate_tiles"),
                        b("polished_deepslate"),
                        bars,
                        null),
                3);
        // Floor lights in two lines
        for (int side = -1; side <= 1; side += 2) {
            for (int dz = -8; dz <= 8; dz += 4) {
                p.set(4 * side, 0, dz, light);
            }
            // Copper posts in the railing with a light on each
            p.set(6 * side, 1, -2, copper);
            p.set(6 * side, 2, -2, light);
            p.set(6 * side, 1, 3, copper);
            p.set(6 * side, 2, 3, light);
            // A-frame legs
            p.column(3 * side, -7, 1, 5, copper);
            // Containers at the bow quarters
            for (int dz = -6; dz <= -5; dz++) {
                p.column(
                        4 * side,
                        dz,
                        1,
                        2,
                        side < 0 ? b("orange_terracotta") : b("cyan_terracotta"));
                p.set(5 * side, 1, dz, side < 0 ? b("orange_terracotta") : b("cyan_terracotta"));
            }
        }
        // A-frame beam, the cable and the submersible hanging from it
        for (int dx = -3; dx <= 3; dx++) {
            p.set(dx, 6, -7, copper);
        }
        p.column(0, -7, 4, 5, bars);
        p.set(-1, 2, -7, b("yellow_concrete"));
        p.set(0, 2, -7, b("yellow_concrete"));
        p.set(1, 2, -7, b("yellow_concrete"));
        p.set(0, 3, -7, b("yellow_concrete"));
        p.set(0, 2, -8, b("light_blue_stained_glass"));
        // Hatch in front of the bridge
        for (int dx = -1; dx <= 1; dx++) {
            p.set(dx, 1, -10, trapdoor("iron_trapdoor"));
        }
        // Bridge house: white walls, a window band facing the bow, flat roof with a railing
        Block wall = b("smooth_quartz");
        for (int dz = 6; dz <= 9; dz++) {
            int half = h.half(dz) - 1;
            for (int dx = -half; dx <= half; dx++) {
                boolean shell = dz == 6 || dz == 9 || Math.abs(dx) == half;
                if (shell) {
                    p.column(dx, dz, 1, 3, wall);
                }
                p.set(dx, 4, dz, b("smooth_stone"));
                if (dz == 6 && Math.abs(dx) <= 3) {
                    p.column(dx, dz, 2, 3, b("glass_pane"));
                }
            }
            for (int dx = -half; dx <= half; dx++) {
                if (dz == 6 || dz == 9 || Math.abs(dx) == half) {
                    p.set(dx, 5, dz, bars);
                }
            }
        }
        p.set(0, 1, 8, BossArenas.LANTERN);
        // Wheelhouse on the roof: window band toward the bow
        for (int dz = 7; dz <= 8; dz++) {
            for (int dx = -2; dx <= 2; dx++) {
                p.set(dx, 5, dz, wall);
                p.set(dx, 6, dz, dz == 7 ? b("glass_pane") : wall);
                p.set(dx, 7, dz, b("smooth_stone_slab", "type", "bottom"));
            }
        }
        // Sonar mast with a cross arm and a beacon light
        p.column(0, 8, 8, 11, bars);
        for (int dx = -2; dx <= 2; dx++) {
            p.set(dx, 10, 8, b("waxed_cut_copper_slab", "type", "bottom"));
        }
        p.set(0, 10, 8, bars);
        p.set(0, 12, 8, light);
        lamp(p, -3, 5, 7, bars);
        lamp(p, 3, 5, 7, bars);
        ShipKit.connect(p);
        return p.done();
    }

    // ------------------------------------------------------------------ Galleon

    /**
     * boss/trench_lord_raid: a galleon: dark hull with a light wale and gun ports, a bowsprit, a
     * foremast with its sail furled (the bow side stays open toward the boss), a full mainmast with
     * two sails and a crow's nest behind the helm, and a stern castle with windows, a door and the
     * mizzen on top.
     */
    static Arena galleon() {
        int f = GALLEON_FREEBOARD;
        Pad p = new Pad(10, 19, 15, 6, 19);
        Hull h = new Hull(7, 14, 13, 8);
        Block dark = b("dark_oak_planks");
        Block logY = b("dark_oak_log", "axis", "y");
        Block logX = b("dark_oak_log", "axis", "x");
        Block wool = b("white_wool");
        Block red = b("red_wool");
        hull(
                p,
                h,
                f,
                new Look(
                        b("spruce_planks"),
                        b("stripped_spruce_log", "axis", "z"),
                        b("stripped_dark_oak_log", "axis", "z"),
                        dark,
                        dark,
                        dark,
                        b("dark_oak_slab", "type", "bottom")),
                4);
        // Gun ports along both sides
        for (int dz = -6; dz <= 10; dz += 4) {
            int half = h.half(dz);
            p.set(-half, -2, dz, b("polished_blackstone"));
            p.set(half, -2, dz, b("polished_blackstone"));
        }
        // Bowsprit
        p.set(0, 3, -15, b("dark_oak_log", "axis", "z"));
        p.set(0, 3, -16, b("dark_oak_log", "axis", "z"));
        p.set(0, 4, -17, b("dark_oak_log", "axis", "z"));
        p.set(0, 5, -17, DARK_FENCE);
        // Lanterns on the rail, cargo at the bow quarters, hatch and capstan
        for (int side = -1; side <= 1; side += 2) {
            lamp(p, 7 * side, 2, -6, DARK_FENCE);
            lamp(p, 7 * side, 2, 0, DARK_FENCE);
            lamp(p, 7 * side, 2, 5, DARK_FENCE);
        }
        p.column(-5, -7, 1, 2, b("barrel", "facing", "up"));
        p.set(-5, 1, -6, b("barrel", "facing", "up"));
        p.set(5, 1, -7, b("barrel", "facing", "up"));
        p.set(5, 1, -6, b("spruce_slab", "type", "bottom"));
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = -7; dz <= -6; dz++) {
                p.set(dx, 1, dz, trapdoor("spruce_trapdoor"));
            }
        }
        p.set(0, 1, -12, b("stripped_spruce_log", "axis", "y"));
        // Foremast: sail furled on its yard so the view to the boss stays open
        mast(p, -10, 1, 11, logY);
        yard(p, -10, 8, 5, logX);
        for (int dx = -4; dx <= 4; dx++) {
            if (dx != 0) {
                p.set(dx, 7, -10, wool);
            }
        }
        pennant(p, -10, 12, red);
        // Mainmast behind the helm: two sails with a red band, crow's nest, pennant
        mast(p, 6, 1, 17, logY);
        yard(p, 6, 8, 6, logX);
        yard(p, 6, 14, 4, logX);
        sail(p, 6, 6, 4, 7, wool, red, 6);
        sail(p, 6, 4, 10, 13, wool, red, 12);
        for (int dx = -1; dx <= 1; dx++) {
            for (int dz = 5; dz <= 7; dz++) {
                if (dx != 0 || dz != 6) {
                    p.set(dx, 15, dz, b("dark_oak_slab", "type", "bottom"));
                    p.set(dx, 16, dz, DARK_FENCE);
                }
            }
        }
        p.set(0, 16, 5, BossArenas.LANTERN);
        pennant(p, 6, 18, red);
        // Stern castle: walls up to the raised deck, windows and a door toward the bow
        for (int dz = 8; dz <= h.stern(); dz++) {
            int half = h.half(dz);
            for (int dx = -half; dx <= half; dx++) {
                boolean shell = dz == 8 || dz == h.stern() || Math.abs(dx) == half;
                if (shell) {
                    p.column(dx, dz, 1, 3, dark);
                }
                p.set(dx, 4, dz, b("spruce_planks"));
                if (shell) {
                    p.set(dx, 5, dz, DARK_FENCE);
                }
            }
        }
        for (int dx : new int[] {-5, -2, 2, 5}) {
            p.set(dx, 2, 8, b("glass_pane"));
        }
        for (int dx : new int[] {-2, 0, 2}) {
            p.set(dx, 2, h.stern(), b("glass_pane"));
        }
        p.set(0, 1, 8, b("dark_oak_door", "facing", "north", "half", "lower", "hinge", "left"));
        p.set(0, 2, 8, b("dark_oak_door", "facing", "north", "half", "upper", "hinge", "left"));
        p.set(0, 1, 11, BossArenas.LANTERN);
        p.set(-7, 5, 8, BossArenas.LANTERN);
        p.set(7, 5, 8, BossArenas.LANTERN);
        // Big stern lantern
        p.set(0, 6, h.stern(), DARK_FENCE);
        p.set(0, 7, h.stern(), BossArenas.LANTERN);
        // Mizzen on the castle
        mast(p, 11, 5, 13, logY);
        yard(p, 11, 11, 3, logX);
        sail(p, 11, 3, 7, 10, wool, red, 9);
        pennant(p, 11, 14, red);
        ShipKit.connect(p);
        return p.done();
    }
}
