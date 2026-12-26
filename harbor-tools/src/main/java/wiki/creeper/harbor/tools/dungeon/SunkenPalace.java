package wiki.creeper.harbor.tools.dungeon;

import static wiki.creeper.harbor.tools.dungeon.RuinParts.CHISELED;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.DARK;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.GOLD;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.LANTERN;
import static wiki.creeper.harbor.tools.dungeon.RuinParts.ROUGH;

import java.util.LinkedHashMap;
import java.util.Map;
import wiki.creeper.harbor.boss.logic.DungeonMarker.Kind;
import wiki.creeper.harbor.tools.dungeon.RoomCanvas.Block;

/**
 * The rooms of dungeon/sunken_palace ('5. Server story' chapter 6: the undersea ruins are the old
 * royal palace that sank on the night of the green explosion). Every room is designed by hand in
 * code (no random placement): a ruined colonnade, the glyph chamber with the royal mural, the
 * current corridor with floating rings, the guardian courtyard around a dry fountain, and the
 * throne hall where the sunken crown waits.
 */
public final class SunkenPalace {

    private SunkenPalace() {}

    /** Room structure name → canvas (the fixed order; the finale last). */
    public static Map<String, RoomCanvas> rooms() {
        Map<String, RoomCanvas> rooms = new LinkedHashMap<>();
        rooms.put("gate_hall", gateHall());
        rooms.put("glyph_hall", glyphHall());
        rooms.put("current_hall", currentHall());
        rooms.put("guardian_court", guardianCourt());
        // Random layout extras (proposed); the last entry stays the finale
        rooms.put("flooded_stair", SunkenPalaceExtra.floodedStair());
        rooms.put("glyph_gallery", SunkenPalaceExtra.glyphGallery());
        rooms.put("ring_shaft", SunkenPalaceExtra.ringShaft());
        rooms.put("drowned_barracks", SunkenPalaceExtra.drownedBarracks());
        rooms.put("treasure_vault", SunkenPalaceExtra.treasureVault());
        rooms.put("warden_crypt", SunkenPalaceExtra.wardenCrypt());
        rooms.put("warden_cistern", SunkenPalaceBosses.wardenCistern());
        rooms.put("throne_hall", SunkenPalaceBosses.throneHall());
        rooms.put("throne_room", throneRoom());
        rooms.forEach(PalaceArt::decorate);
        return rooms;
    }

    private static void spawn(RoomCanvas cv) {
        cv.marker(2, 2, RuinParts.center(cv), Kind.SPAWN, 0, "");
    }

    /** 1. Collapsed colonnade: swim from the sealed palace door to the far gate. */
    static RoomCanvas gateHall() {
        RoomCanvas cv = new RoomCanvas(29, 12, 15);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.sealedDoor(cv);
        RuinParts.gatedDoor(cv);
        for (int x = 4; x <= 24; x += 4) {
            RuinParts.pillar(cv, x, 3, 9, x == 12 ? 5 : 0);
            RuinParts.pillar(cv, x, 11, 9, x == 20 ? 4 : 0);
            RuinParts.pickle(cv, x, 4, 2);
            RuinParts.pickle(cv, x, 10, 2);
        }
        RuinParts.fallen(cv, 13, 4, 1, 0, 3);
        RuinParts.fallen(cv, 20, 10, 0, -1, 3);
        RuinParts.collapse(cv, 14, 5, 17, 9);
        // Kelp along both side aisles, rising toward the far end like a slope of weed.
        RuinParts.kelpBed(cv, 1, 1, 27, 1, 2, 0, 3, 4, 0, 3, 5, 0, 4, 6, 0, 5, 7);
        RuinParts.kelpBed(cv, 1, 13, 27, 13, 0, 2, 3, 0, 4, 3, 0, 5, 4, 0, 6, 5, 0, 7);
        RuinParts.bell(cv, 7, c);
        spawn(cv);
        cv.marker(25, 3, c, Kind.GOAL, 0, "");
        return cv;
    }

    /** 2. Glyph chamber: four glyph pillars, the royal mural, a statue on a dais. */
    static RoomCanvas glyphHall() {
        RoomCanvas cv = new RoomCanvas(21, 14, 21);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        int[][] glyphs = {{5, 5}, {15, 5}, {15, 15}, {5, 15}};
        for (int i = 0; i < glyphs.length; i++) {
            int x = glyphs[i][0];
            int z = glyphs[i][1];
            RuinParts.pillar(cv, x, z, 11, 0);
            for (int y = 3; y <= 10; y++) {
                cv.set(x, y, z, y == 7 ? ROUGH : DARK);
            }
            cv.set(x, 11, z, CHISELED);
            cv.marker(x, 4, z, Kind.GLYPH, i + 1, "");
            RuinParts.pickle(cv, x + (x < c ? 1 : -1), z, 3);
        }
        // The royal emblem on the north wall: a crowned fish (the guardian fish of the palace).
        RuinParts.muralZ(
                cv,
                0,
                4,
                10,
                "...G.G.G.....",
                "...GGGGG.....",
                "..DDDDDDD....",
                ".DRRRRRRRD.DD",
                "DRRLRRRRRRDRD",
                ".DRRRRRRRD.DD",
                "..DDDDDDD....");
        // Four glyph signs on the south wall, one above each pair of pillars.
        RuinParts.muralZ(cv, cv.sz - 1, 4, 9, "L..L.....L..L", ".DD.......DD.", "L..L.....L..L");
        // Dais with the statue of the last king's guardian.
        cv.fill(8, 2, 8, 12, 2, 12, Block.of("prismarine_brick_slab", "type", "bottom"));
        cv.fill(9, 2, 9, 11, 2, 11, RuinParts.BRICKS);
        cv.set(c, 3, c, CHISELED);
        cv.set(c, 4, c, RuinParts.BRICKS);
        cv.set(c, 5, c, RuinParts.BRICKS);
        cv.set(c, 6, c, GOLD);
        cv.set(c, 7, c, LANTERN);
        RuinParts.bell(cv, c, c);
        RuinParts.kelpBed(cv, 1, 1, 2, 2, 5, 3, 4, 6);
        RuinParts.kelpBed(cv, 18, 1, 19, 2, 4, 6, 5, 3);
        RuinParts.kelpBed(cv, 1, 18, 2, 19, 6, 4, 3, 5);
        RuinParts.kelpBed(cv, 18, 18, 19, 19, 3, 5, 6, 4);
        spawn(cv);
        return cv;
    }

    /** 3. Current corridor: five floating rings to swim through in order. */
    static RoomCanvas currentHall() {
        RoomCanvas cv = new RoomCanvas(33, 16, 17);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        int[][] rings = {{6, 5, 4}, {11, 10, 12}, {16, 4, 13}, {21, 11, 4}, {26, 7, c}};
        for (int i = 0; i < rings.length; i++) {
            ring(cv, rings[i][0], rings[i][1], rings[i][2]);
            cv.marker(rings[i][0], rings[i][1], rings[i][2], Kind.RING, i + 1, "");
        }
        RuinParts.pillar(cv, 8, 12, 13, 8);
        RuinParts.pillar(cv, 14, 5, 13, 0);
        RuinParts.pillar(cv, 19, 10, 13, 6);
        RuinParts.fallen(cv, 20, 10, 1, 0, 3);
        RuinParts.kelpBed(cv, 12, 6, 15, 9, 6, 8, 5, 7, 9, 6, 8, 5, 7, 9, 6, 8, 5, 7, 6, 8);
        RuinParts.bell(cv, 16, c);
        spawn(cv);
        return cv;
    }

    /**
     * A 5x5 ring frame in the YZ plane (lanterns at the four midpoints) with a post to the floor.
     */
    private static void ring(RoomCanvas cv, int x, int cy, int cz) {
        for (int dy = -2; dy <= 2; dy++) {
            for (int dz = -2; dz <= 2; dz++) {
                if (Math.max(Math.abs(dy), Math.abs(dz)) != 2) {
                    continue;
                }
                boolean corner = Math.abs(dy) == 2 && Math.abs(dz) == 2;
                boolean mid = dy == 0 || dz == 0;
                cv.set(x, cy + dy, cz + dz, corner ? DARK : mid ? LANTERN : RuinParts.BRICKS);
            }
        }
        for (int y = 2; y <= cy - 3; y++) {
            cv.set(x, y, cz, "prismarine_wall");
        }
    }

    /** 4. Guardian courtyard: a dry fountain, broken pillars, kelp thickets, guardians. */
    static RoomCanvas guardianCourt() {
        RoomCanvas cv = new RoomCanvas(25, 14, 25);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        RuinParts.gatedDoor(cv);
        for (int x = c - 4; x <= c + 4; x++) {
            for (int z = c - 4; z <= c + 4; z++) {
                double d = Math.hypot(x - c, z - c);
                if (d >= 2.5 && d < 3.5) {
                    cv.set(x, 2, z, "prismarine_wall");
                } else if (d < 2.5) {
                    cv.set(x, 1, z, DARK);
                }
            }
        }
        for (int y = 2; y <= 4; y++) {
            cv.set(c, y, c, RuinParts.BRICKS);
        }
        cv.set(c, 5, c, LANTERN);
        cv.set(c, 6, c, "prismarine_brick_slab", "type", "bottom");
        RuinParts.pickle(cv, c + 1, c, 4);
        RuinParts.pickle(cv, c - 1, c, 4);
        RuinParts.pickle(cv, c, c + 1, 4);
        RuinParts.pickle(cv, c, c - 1, 4);
        RuinParts.pillar(cv, 5, 5, 11, 7);
        RuinParts.pillar(cv, 19, 5, 11, 0);
        RuinParts.pillar(cv, 5, 19, 11, 0);
        RuinParts.pillar(cv, 19, 19, 11, 5);
        RuinParts.fallen(cv, 18, 19, -1, 0, 3);
        int[] thicket = {5, 7, 4, 6, 8, 5, 4, 6, 7};
        RuinParts.kelpBed(cv, 1, 1, 3, 3, thicket);
        RuinParts.kelpBed(cv, 21, 1, 23, 3, thicket);
        RuinParts.kelpBed(cv, 1, 21, 3, 23, thicket);
        RuinParts.kelpBed(cv, 21, 21, 23, 23, thicket);
        RuinParts.bell(cv, c, 20);
        cv.marker(7, 6, 7, Kind.MOB, 0, "guardian");
        cv.marker(17, 6, 7, Kind.MOB, 0, "guardian");
        cv.marker(7, 6, 17, Kind.MOB, 0, "guardian");
        cv.marker(17, 6, 17, Kind.MOB, 0, "guardian");
        cv.marker(c, 2, 4, Kind.MOB, 0, "drowned");
        cv.marker(c, 2, 20 - 4, Kind.MOB, 0, "drowned");
        spawn(cv);
        return cv;
    }

    /** 5. Throne hall: colonnade, gold-studded runner, dais and throne, chandelier, the elite. */
    static RoomCanvas throneRoom() {
        RoomCanvas cv = new RoomCanvas(27, 18, 23);
        int c = RuinParts.center(cv);
        RuinParts.shell(cv);
        RuinParts.door(cv, 0);
        for (int x = 4; x <= 19; x += 5) {
            RuinParts.pillar(cv, x, 4, 15, 0);
            RuinParts.pillar(cv, x, 18, 15, x == 9 ? 9 : 0);
        }
        RuinParts.fallen(cv, 9, 17, 0, -1, 3);
        // Runner from the door to the dais, gold studs every four blocks.
        for (int x = 1; x <= 19; x++) {
            for (int z = c - 1; z <= c + 1; z++) {
                cv.set(x, 1, z, DARK);
            }
            if (x % 4 == 1) {
                cv.set(x, 1, c, GOLD);
            }
            cv.set(x, 1, c - 2, ROUGH);
            cv.set(x, 1, c + 2, ROUGH);
        }
        // Dais: three steps up to the top at x = 23..25 (chest in front of the throne).
        for (int z = 6; z <= 16; z++) {
            cv.set(20, 2, z, "prismarine_brick_stairs", "facing", "east");
            cv.set(21, 2, z, RuinParts.BRICKS);
            cv.set(21, 3, z, "prismarine_brick_stairs", "facing", "east");
            for (int x = 22; x <= 25; x++) {
                cv.fill(x, 2, z, x, 3, z, RuinParts.BRICKS);
                if (x == 22) {
                    cv.set(x, 4, z, "prismarine_brick_stairs", "facing", "east");
                } else {
                    cv.set(x, 4, z, DARK);
                }
            }
        }
        // Throne facing the hall.
        cv.set(24, 5, c, "prismarine_brick_stairs", "facing", "east");
        cv.set(24, 5, c - 1, "dark_prismarine_slab", "type", "bottom");
        cv.set(24, 5, c + 1, "dark_prismarine_slab", "type", "bottom");
        cv.fill(25, 5, c, 25, 8, c, GOLD);
        cv.fill(25, 6, c - 1, 25, 7, c - 1, GOLD);
        cv.fill(25, 6, c + 1, 25, 7, c + 1, GOLD);
        cv.set(25, 9, c - 1, GOLD);
        cv.set(25, 9, c, LANTERN);
        cv.set(25, 9, c + 1, GOLD);
        cv.set(25, 10, c, GOLD);
        // The sunken crown on the wall behind the throne.
        RuinParts.muralX(
                cv,
                cv.sx - 1,
                c - 4,
                14,
                "G.G.G.G.G",
                "GGGGGGGGG",
                "GLGGLGGLG",
                "GGGGGGGGG",
                ".DDDDDDD.");
        // Chandelier over the hall.
        for (int y = 14; y <= 16; y++) {
            cv.set(13, y, c, "iron_bars");
        }
        cv.set(13, 13, c, LANTERN);
        cv.set(12, 13, c, LANTERN);
        cv.set(14, 13, c, LANTERN);
        cv.set(13, 13, c - 1, LANTERN);
        cv.set(13, 13, c + 1, LANTERN);
        cv.set(13, 12, c, LANTERN);
        RuinParts.kelpBed(cv, 1, 1, 19, 1, 3, 0, 5, 6, 0, 4);
        RuinParts.kelpBed(cv, 1, 21, 19, 21, 4, 0, 6, 5, 0, 3);
        RuinParts.bell(cv, 4, c);
        cv.marker(13, 8, c, Kind.ELITE, 0, "elder_guardian");
        cv.marker(6, 7, 8, Kind.MOB, 0, "guardian");
        cv.marker(6, 7, 14, Kind.MOB, 0, "guardian");
        cv.marker(17, 2, 8, Kind.MOB, 0, "drowned");
        cv.marker(23, 5, c, Kind.CHEST, 0, "west");
        spawn(cv);
        return cv;
    }
}
