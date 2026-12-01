"""Harbor furniture models (content/furniture/furniture.yml, model harbor:decor/<id>).

Built in the server resource pack's own style: every face is cut from the pack's textures (block
textures, the boat's paddle, the chest, item sprites), one texture pixel per model unit, so a
plank on a chair is the same size as a plank block next to it. A few rule-drawn materials (rope,
net) take their colors from pack textures. Never random dots.

Model space: one block = 16 units, the floor at y = 0, centered on x/z 8 (furniture is placed at
the block's bottom centre, offset_y 0.5 lifts the model onto the floor). The front is +z: placed
furniture turns to face the player who placed it, and a sitter faces the same way.

The textures are read from the server pack at build time and are third-party art, so the output
is not kept in this repository; run the generator into the server pack.

Usage: python3 decorgen.py <server Harbor plugin dir (holds pack/)> <out assets/harbor dir>
"""
import hashlib
import json
import math
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "ship"))
import boatgen  # noqa: E402  (read_png, Pack, tile, rot, flip, average, windowed)
import shipgen  # noqa: E402  (Atlas)

tile, rot, flip, average = boatgen.tile, boatgen.rot, boatgen.flip, boatgen.average


# ---------------------------------------------------------------------- materials


class Mats:
    """Face sources from the pack. A source is a pixel array tiled to each face size."""

    def __init__(self, pack):
        self.pack = pack

    def block(self, name, alpha=False):
        px = self.pack.block(name)
        px = [row[:] for row in px[:16]]  # first frame of animated textures
        return px if alpha else boatgen.opaque(px)

    def item(self, name):
        return [row[:] for row in self.pack.tex("item/" + name)[:16]]

    def crop(self, rel, x, y, w, h):
        return self.pack.crop(rel, x, y, w, h)

    def rope(self):
        """Twisted rope: diagonal strands in two tones of the pack's stripped oak."""
        light = average(self.block("stripped_oak_log"))
        dark = tuple(int(c * 0.72) for c in light[:3]) + (255,)
        return [[light if (x + y) % 4 < 2 else dark for x in range(16)] for y in range(16)]

    def net(self, step=3):
        """Fishing net: rope lines every `step` pixels on a see-through ground, darker knots."""
        rope = average(self.block("stripped_oak_log"))
        knot = tuple(int(c * 0.7) for c in rope[:3]) + (255,)
        clear = (0, 0, 0, 0)
        out = []
        for y in range(16):
            row = []
            for x in range(16):
                on_x = x % step == 0
                on_y = y % step == 0
                row.append(knot if on_x and on_y else rope if on_x or on_y else clear)
            out.append(row)
        return out


# ---------------------------------------------------------------------- model


class Model:
    def __init__(self, name):
        self.name = name
        self.boxes = []

    def box(self, name, frm, to, faces, rot=None):
        """faces: {face: pixels or source}; sources are tiled to the face size. rot = (axis,
        angle, origin)."""
        self.boxes.append({"name": name, "from": list(frm), "to": list(to), "faces": faces, "rot": rot})

    def cube(self, name, frm, to, side, top=None, bottom=None, skip=(), rot=None, ns=None, ew=None):
        """Box with every face tiled from sources (side for walls, top/bottom for caps)."""
        faces = {"north": ns or side, "south": ns or side, "east": ew or side, "west": ew or side,
                 "up": top or side, "down": bottom or top or side}
        for s in skip:
            faces.pop(s, None)
        self.box(name, frm, to, faces, rot)

    def plane_y(self, name, x0, x1, y, z0, z1, src):
        """Flat sprite lying at height y (seen from above and below)."""
        self.box(name, [x0, y, z0], [x1, y, z1], {"up": src, "down": src})

    def plane_z(self, name, x0, x1, y0, y1, z, src):
        """Upright sprite facing +z / -z."""
        self.box(name, [x0, y0, z], [x1, y1, z], {"south": src, "north": flip_src(src)})

    def plane_x(self, name, x, y0, y1, z0, z1, src):
        self.box(name, [x, y0, z0], [x, y1, z1], {"east": src, "west": flip_src(src)})


def flip_src(src):
    return ("flip", src)


def face_px(src, w, h):
    if isinstance(src, tuple) and src[0] == "flip":
        return flip(face_px(src[1], w, h))
    if isinstance(src, tuple) and src[0] == "exact":
        return src[1]
    return tile(src, w, h, keep=0)


def exact(px):
    """A face that keeps its own pixels (not tiled)."""
    return ("exact", px)


def ring(m, name, cx, cy, z0, z1, r, t, srcs, axis="z"):
    """An octagonal ring standing in the x/y plane (axis z) around (cx, cy): eight segments of
    thickness t, alternating through srcs. Straight segments are plain boxes, diagonal ones turn
    45 degrees about their own centre."""
    seg = 2 * r * math.tan(math.pi / 8) + 0.5
    for i in range(8):
        a = math.radians(i * 45)
        x = cx + math.sin(a) * (r - t / 2)
        y = cy + math.cos(a) * (r - t / 2)
        src = srcs[i % len(srcs)]
        if i % 2 == 0:
            if i in (0, 4):  # top / bottom: horizontal bar
                frm, to = [x - seg / 2, y - t / 2, z0], [x + seg / 2, y + t / 2, z1]
            else:  # sides: vertical bar
                frm, to = [x - t / 2, y - seg / 2, z0], [x + t / 2, y + seg / 2, z1]
            m.cube(f"{name}{i}", frm, to, src)
        else:
            frm, to = [x - seg / 2, y - t / 2, z0], [x + seg / 2, y + t / 2, z1]
            angle = -45 if i in (1, 5) else 45
            m.cube(f"{name}{i}", frm, to, src, rot=("z", angle, [x, y, (z0 + z1) / 2]))


# ---------------------------------------------------------------------- furniture


def fishing_chair(M):
    m = Model("fishing_chair")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    planks = M.block("spruce_planks")
    cloth = M.block("blue_wool")
    # Legs (back pair runs up into the backrest posts)
    for x in (3, 11.5):
        m.cube(f"leg_front_{x}", [x, 0, 11.5], [x + 1.5, 6, 13], log, top)
        m.cube(f"post_{x}", [x, 0, 3], [x + 1.5, 16, 4.5], log, top)
    # Seat: plank frame with a canvas cushion
    m.cube("seat_frame", [3, 6, 3], [13, 7, 13], planks)
    m.cube("seat", [3.5, 7, 4.5], [12.5, 8, 12.5], cloth)
    # Backrest canvas between the posts, armrests
    m.cube("back", [4.5, 9, 3.5], [11.5, 15, 4], cloth)
    m.cube("back_rail", [4.5, 15, 3], [11.5, 16, 4.5], planks)
    for x in (2.5, 12.5):
        m.cube(f"arm_{x}", [x, 11, 4.5], [x + 1, 12, 12.5], planks)
        m.cube(f"arm_post_{x}", [x, 7, 11.5], [x + 1, 11, 12.5], log, top)
    return m


def net_wall(M):
    m = Model("net_wall")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    net = M.net()
    floats = M.block("orange_wool")
    # Drying frame: two posts and a crossbar, the net hanging between them with floats
    m.cube("post_l", [0.5, 0, 7], [2.5, 18, 9], log, top)
    m.cube("post_r", [13.5, 0, 7], [15.5, 18, 9], log, top)
    m.cube("bar", [0, 16, 7.25], [16, 17.5, 8.75], rot_log(M), top, ew=top)
    m.plane_z("net", 2.5, 13.5, 2, 16, 8, net)
    for i, x in enumerate((4, 7.5, 11)):
        m.cube(f"float{i}", [x, 13.5, 7.25], [x + 1.5, 15, 8.75], floats)
    m.cube("weight", [3, 1.5, 7.5], [13, 2.5, 8.5], M.block("iron_block"))
    return m


def rot_log(M):
    """Spruce log bark turned on its side (for horizontal beams)."""
    return rot(M.block("spruce_log"))


def anchor_statue(M):
    m = Model("anchor_statue")
    bricks = M.block("stone_bricks")
    cap = M.block("smooth_stone")
    cap_side = M.block("smooth_stone_slab_side")
    iron = M.block("iron_block")
    # Pedestal
    m.cube("pedestal", [2.5, 0, 2.5], [13.5, 5, 13.5], bricks)
    m.cube("cap", [2, 5, 2], [14, 6, 14], cap_side, cap)
    # Anchor: shank, stock across the top, ring, arms and flukes at the crown
    m.cube("shank", [7, 6, 7.25], [9, 27, 8.75], iron)
    m.cube("stock", [3, 23, 7.5], [13, 24.5, 8.5], iron)
    m.cube("ring_l", [6, 27, 7.5], [7, 30, 8.5], iron)
    m.cube("ring_r", [9, 27, 7.5], [10, 30, 8.5], iron)
    m.cube("ring_top", [6, 30, 7.5], [10, 31, 8.5], iron)
    m.cube("crown", [4, 6, 7.25], [12, 8, 8.75], iron)
    m.cube("arm_l", [3, 7, 7.25], [5, 12, 8.75], iron, rot=("z", 22.5, [4, 7, 8]))
    m.cube("arm_r", [11, 7, 7.25], [13, 12, 8.75], iron, rot=("z", -22.5, [12, 7, 8]))
    m.cube("fluke_l", [1.5, 11, 7], [4.5, 13, 9], iron, rot=("z", 45, [3, 12, 8]))
    m.cube("fluke_r", [11.5, 11, 7], [14.5, 13, 9], iron, rot=("z", -45, [13, 12, 8]))
    return m


def lighthouse_model(M):
    m = Model("lighthouse_model")
    red = M.block("red_wool")
    white = M.block("white_wool")
    stone = M.block("cobblestone")
    deck = M.block("dark_oak_planks")
    glass = M.block("glass", alpha=True)
    light = M.block("glowstone")
    m.cube("base", [2, 0, 2], [14, 2, 14], stone)
    m.cube("tower1", [4, 2, 4], [12, 8, 12], red)
    m.cube("tower2", [4.5, 8, 4.5], [11.5, 13, 11.5], white)
    m.cube("tower3", [5, 13, 5], [11, 18, 11], red)
    m.cube("door", [7, 2, 12], [9, 5, 12.5], deck, skip=("north",))
    m.cube("gallery", [3.5, 18, 3.5], [12.5, 19, 12.5], deck)
    m.cube("lamp", [6.5, 19.5, 6.5], [9.5, 22.5, 9.5], light)
    m.cube("lantern_room", [5.5, 19, 5.5], [10.5, 23, 10.5], glass, skip=("up", "down"))
    m.cube("roof", [5, 23, 5], [11, 24, 11], red)
    m.cube("roof_top", [6.5, 24, 6.5], [9.5, 25.5, 9.5], red)
    m.cube("vane", [7.5, 25.5, 7.5], [8.5, 27, 8.5], M.block("iron_block"))
    return m


def barrel_table(M):
    m = Model("barrel_table")
    side = M.block("barrel_side")
    top = M.block("barrel_top")
    planks = M.block("oak_planks")
    m.cube("barrel", [2, 0, 2], [14, 13, 14], side, top)
    m.cube("top", [0.5, 13, 0.5], [15.5, 15, 15.5], planks)
    # A catch laid out on the table
    m.plane_y("cod", 3, 13, 15.05, 3, 13, exact(M.item("cod")))
    return m


def crate_stack(M):
    m = Model("crate_stack")
    planks = M.block("spruce_planks")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    # Lower crate: closed, with corner posts
    m.cube("crate", [1.5, 0, 1.5], [14.5, 7, 14.5], planks)
    for x, z in ((1, 1), (13.5, 1), (1, 13.5), (13.5, 13.5)):
        m.cube(f"corner_{x}_{z}", [x, 0, z], [x + 1.5, 7, z + 1.5], log, top)
    # Upper crate: open, full of fish
    x0, x1, z0, z1, y0, y1 = 3, 13, 3, 13, 7, 12
    m.cube("box_floor", [x0, y0, z0], [x1, y0 + 1, z1], planks)
    m.cube("wall_n", [x0, y0, z0], [x1, y1, z0 + 1], planks)
    m.cube("wall_s", [x0, y0, z1 - 1], [x1, y1, z1], planks)
    m.cube("wall_w", [x0, y0, z0 + 1], [x0 + 1, y1, z1 - 1], planks)
    m.cube("wall_e", [x1 - 1, y0, z0 + 1], [x1, y1, z1 - 1], planks)
    m.plane_y("fish_a", 4, 12, 10, 4, 12, exact(M.item("cod")))
    m.plane_y("fish_b", 4, 12, 10.5, 4, 12, exact(rot(M.item("salmon"))))
    return m


def ship_wheel(M):
    m = Model("ship_wheel")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    wood = M.block("spruce_planks")
    dark = M.block("dark_oak_planks")
    m.cube("foot", [4, 0, 5], [12, 2, 11], wood)
    m.cube("post", [7, 2, 7], [9, 15, 9], log, top)
    cx, cy, z0, z1 = 8, 19, 9, 10.5
    ring(m, "rim", cx, cy, z0, z1, 6.5, 1.5, [wood, dark])
    m.cube("hub", [7, 18, 8.5], [9, 20, 11], dark)
    # Spokes through the hub, handles poking out past the rim
    m.cube("spoke_v", [7.5, 11, 9.25], [8.5, 27, 10.25], wood)
    m.cube("spoke_h", [0, 18.5, 9.25], [16, 19.5, 10.25], wood)
    m.cube("spoke_d1", [7.5, 11, 9.25], [8.5, 27, 10.25], wood, rot=("z", 45, [8, 19, 9.75]))
    m.cube("spoke_d2", [7.5, 11, 9.25], [8.5, 27, 10.25], wood, rot=("z", -45, [8, 19, 9.75]))
    return m


def life_ring_stand(M):
    m = Model("life_ring_stand")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    m.cube("foot", [5, 0, 5], [11, 1.5, 11], M.block("spruce_planks"))
    m.cube("post", [7, 0, 7], [9, 20, 9], log, top)
    m.cube("hook", [7.5, 18, 9], [8.5, 19, 10.5], M.block("iron_block"))
    ring(m, "ring", 8, 12, 9, 11, 5.5, 2, [M.block("red_wool"), M.block("white_wool")])
    return m


def dock_lamp(M):
    m = Model("dock_lamp")
    log = M.block("dark_oak_log")
    top = M.block("smooth_stone")
    stone = M.block("smooth_stone_slab_side")
    m.cube("base", [5, 0, 5], [11, 2, 11], stone, top)
    m.cube("post", [7, 2, 7], [9, 28, 9], log, M.block("dark_oak_planks"))
    m.cube("arm", [8, 26, 7.25], [14, 27.5, 8.75], rot(log), M.block("dark_oak_planks"))
    m.cube("chain", [12.75, 23, 7.75], [13.25, 26, 8.25], M.block("iron_block"))
    # Hanging lamp: iron cap and base, glass panes, a glowing core
    iron = M.block("iron_block")
    m.cube("lamp_cap", [10, 22, 5], [16, 23, 11], iron)
    m.cube("lamp_top", [11.5, 23, 6.5], [14.5, 24, 9.5], iron)
    m.cube("lamp_base", [10.5, 16, 5.5], [15.5, 17, 10.5], iron)
    m.cube("lamp_core", [11.5, 17, 6.5], [14.5, 21, 9.5], M.block("glowstone"))
    m.cube("lamp_glass", [10.5, 17, 5.5], [15.5, 22, 10.5], M.block("glass", alpha=True), skip=("up", "down"))
    return m


def mooring_post(M):
    m = Model("mooring_post")
    log = M.block("dark_oak_log")
    top = M.block("dark_oak_log_top") if os.path.isfile(
        os.path.join(M.pack.root, "block/dark_oak_log_top.png")) else M.block("dark_oak_planks")
    rope = M.rope()
    m.cube("post", [4, 0, 4], [12, 13, 12], log, top)
    m.cube("cap", [3.5, 13, 3.5], [12.5, 14, 12.5], M.block("iron_block"))
    m.cube("rope_1", [3.5, 6, 3.5], [12.5, 7.5, 12.5], rope)
    m.cube("rope_2", [3.5, 8, 3.5], [12.5, 9.5, 12.5], rope)
    m.cube("rope_end", [7, 0, 12.5], [9, 1, 16], rope)
    return m


def rope_coil(M):
    m = Model("rope_coil")
    rope = M.rope()
    # Three turns stacked inward, and the loose end trailing out
    for i, (a, b, y0, y1) in enumerate(((1.5, 14.5, 0, 1.5), (3, 13, 1.5, 3), (4.5, 11.5, 3, 4.5))):
        m.cube(f"turn{i}_n", [a, y0, a], [b, y1, a + 1.5], rope)
        m.cube(f"turn{i}_s", [a, y0, b - 1.5], [b, y1, b], rope)
        m.cube(f"turn{i}_w", [a, y0, a + 1.5], [a + 1.5, y1, b - 1.5], rope)
        m.cube(f"turn{i}_e", [b - 1.5, y0, a + 1.5], [b, y1, b - 1.5], rope)
    m.cube("end", [14.5, 0, 6], [16, 1.5, 7.5], rope)
    return m


def treasure_chest(M):
    m = Model("treasure_chest")
    c = "entity/chest/normal"
    # Vanilla chest UVs (64x64): base box 14x10x14 at (0, 19), lid 14x5x14 at (0, 0), latch at (0, 0)
    base_side = M.crop(c, 0, 33, 14, 10)
    base_front = M.crop(c, 14, 33, 14, 10)
    base_bottom = M.crop(c, 28, 19, 14, 14)
    lid_side = M.crop(c, 0, 14, 14, 5)
    lid_front = M.crop(c, 14, 14, 14, 5)
    lid_top = M.crop(c, 14, 0, 14, 14)
    latch = M.crop(c, 1, 1, 2, 4)
    m.box("base", [1, 0, 1], [15, 10, 15],
          {"south": exact(base_front), "north": exact(base_side), "east": exact(base_side),
           "west": exact(base_side), "down": exact(base_bottom)})
    m.box("lid", [1, 10, 1], [15, 15, 15],
          {"south": exact(lid_front), "north": exact(lid_side), "east": exact(lid_side),
           "west": exact(lid_side), "up": exact(lid_top)})
    m.box("latch", [7, 8, 15], [9, 12, 16], {"south": exact(latch), "east": exact(M.crop(c, 0, 1, 1, 4)),
                                              "west": exact(M.crop(c, 3, 1, 1, 4)),
                                              "up": exact(M.crop(c, 1, 0, 2, 1)), "down": exact(M.crop(c, 3, 0, 2, 1))})
    # Gold spilling on the lid
    gold = M.block("gold_block")
    m.cube("gold", [4, 15, 5], [8, 16.5, 9], gold)
    m.plane_y("nuggets", 8, 13, 15.05, 7, 12, exact(M.item("gold_nugget")))
    return m


def dock_bench(M):
    m = Model("dock_bench")
    planks = M.block("spruce_planks")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    for x in (1, 13):
        m.cube(f"leg_{x}", [x, 0, 6], [x + 2, 7, 12], planks)
        m.cube(f"back_post_{x}", [x, 0, 4], [x + 2, 16, 5.5], log, top)
    m.cube("seat", [0, 7, 5.5], [16, 9, 12], planks)
    m.cube("back", [0, 11, 4.25], [16, 15, 5.25], planks)
    return m


def buoy(M):
    m = Model("buoy")
    red = M.block("red_wool")
    white = M.block("white_wool")
    m.cube("float", [3, 0, 3], [13, 6, 13], red)
    m.cube("band", [4, 6, 4], [12, 8, 12], white)
    m.cube("cone", [5, 8, 5], [11, 12, 11], red)
    m.cube("mast", [7.5, 12, 7.5], [8.5, 17, 8.5], M.block("iron_block"))
    m.cube("light", [6.5, 17, 6.5], [9.5, 20, 9.5], M.block("glowstone"))
    m.cube("cage", [6, 16.5, 6], [10, 20.5, 10], M.block("iron_bars", alpha=True), skip=("up", "down"))
    return m


def oar_rack(M):
    m = Model("oar_rack")
    log = M.block("spruce_log")
    top = M.block("spruce_log_top")
    planks = M.block("spruce_planks")
    m.cube("post_l", [1, 0, 7], [3, 20, 9], log, top)
    m.cube("post_r", [13, 0, 7], [15, 20, 9], log, top)
    m.cube("rail_low", [3, 5, 7.5], [13, 6.5, 8.5], planks)
    m.cube("rail_high", [3, 17, 7.5], [13, 18.5, 8.5], planks)
    # Two of the pack's boat paddles standing in the rack, blades down
    b = "entity/boat/oak"
    shaft = rot(M.crop(b, 62, 18, 18, 2))
    end = M.crop(b, 80, 18, 2, 2)
    blade = M.crop(b, 62, 7, 7, 6)
    for i, x in enumerate((5, 9.5)):
        m.box(f"shaft{i}", [x, 7, 8.5], [x + 1.5, 25, 10],
              {"north": shaft, "south": shaft, "east": shaft, "west": shaft, "up": end, "down": end})
        m.box(f"blade{i}", [x - 2.25, 0, 9], [x + 3.75, 7, 9.5],
              {"south": rot(blade), "north": flip(rot(blade)), "east": exact(M.crop(b, 69, 7, 1, 6)),
               "west": exact(M.crop(b, 69, 7, 1, 6))})
    return m


def lobster_trap(M):
    m = Model("lobster_trap")
    planks = M.block("spruce_planks")
    net = M.net(step=3)
    x0, x1, y0, y1, z0, z1 = 2, 14, 0, 8, 3, 13
    # Frame: floor slats, corner posts and top rails
    m.cube("floor", [x0, y0, z0], [x1, y0 + 1, z1], planks)
    for x, z in ((x0, z0), (x1 - 1, z0), (x0, z1 - 1), (x1 - 1, z1 - 1)):
        m.cube(f"post_{x}_{z}", [x, y0, z], [x + 1, y1, z + 1], planks)
    m.cube("rail_n", [x0, y1 - 1, z0], [x1, y1, z0 + 1], planks)
    m.cube("rail_s", [x0, y1 - 1, z1 - 1], [x1, y1, z1], planks)
    m.cube("rail_w", [x0, y1 - 1, z0 + 1], [x0 + 1, y1, z1 - 1], planks)
    m.cube("rail_e", [x1 - 1, y1 - 1, z0 + 1], [x1, y1, z1 - 1], planks)
    # Net walls and lid, the funnel mouth in front
    m.plane_z("net_n", x0 + 1, x1 - 1, y0 + 1, y1 - 1, z0 + 0.5, net)
    m.plane_z("net_s", x0 + 1, x1 - 1, y0 + 1, y1 - 1, z1 - 0.5, net)
    m.plane_x("net_w", x0 + 0.5, y0 + 1, y1 - 1, z0 + 1, z1 - 1, net)
    m.plane_x("net_e", x1 - 0.5, y0 + 1, y1 - 1, z0 + 1, z1 - 1, net)
    m.plane_y("net_top", x0 + 1, x1 - 1, y1 - 0.5, z0 + 1, z1 - 1, net)
    rope = M.rope()
    ring(m, "mouth", 8, 4, z1, z1 + 1, 3, 1, [rope])
    m.cube("float", [6.5, 8, 6.5], [9.5, 10, 9.5], M.block("orange_wool"))
    return m


FURNITURE = [fishing_chair, net_wall, anchor_statue, lighthouse_model, barrel_table, crate_stack,
             ship_wheel, life_ring_stand, dock_lamp, mooring_post, rope_coil, treasure_chest,
             dock_bench, buoy, oar_rack, lobster_trap]


# ---------------------------------------------------------------------- output


def face_dims(frm, to):
    dx, dy, dz = (to[i] - frm[i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}


def display(m):
    """Held/shop views (the placed model uses none): fit the tallest side into a block."""
    ys = [b["from"][1] for b in m.boxes] + [b["to"][1] for b in m.boxes]
    top = max(ys)
    s = round(min(1.0, 16.0 / max(top, 16.0)), 3)
    mid = top / 2
    lift = round((8 - mid) * s, 2)
    return {
        "gui": {"rotation": [30, 225, 0], "translation": [0, lift * 0.625, 0], "scale": [0.625 * s] * 3},
        "ground": {"translation": [0, 3, 0], "scale": [0.25 * s] * 3},
        "fixed": {"translation": [0, lift * 0.5, 0], "scale": [0.5 * s] * 3},
        "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, 2.5, 0], "scale": [0.375 * s] * 3},
        "firstperson_righthand": {"rotation": [0, 45, 0], "scale": [0.4 * s] * 3},
        "firstperson_lefthand": {"rotation": [0, 225, 0], "scale": [0.4 * s] * 3},
        "head": {"translation": [0, 4, 0], "scale": [0.6 * s] * 3},
    }


def build(m, out):
    atlas = shipgen.Atlas(128)
    els = []
    for b in m.boxes:
        dims = face_dims(b["from"], b["to"])
        faces = {}
        for face, src in b["faces"].items():
            w, h = dims[face]
            pw, ph = max(1, round(w)), max(1, round(h))
            pix = face_px(src, pw, ph)
            key = hashlib.sha1(repr(pix).encode()).hexdigest()
            faces[face] = atlas.place(key, pix)
        els.append((b, faces))
    H, png = atlas.png()
    W = atlas.w
    tex = f"harbor:item/decor/{m.name}"
    for d in ("textures/item/decor", "models/item/decor", "items/decor"):
        os.makedirs(os.path.join(out, d), exist_ok=True)
    with open(os.path.join(out, f"textures/item/decor/{m.name}.png"), "wb") as fh:
        fh.write(png)
    elements = []
    for b, faces in els:
        fj = {face: {"uv": [round(x * 16 / W, 4), round(y * 16 / H, 4), round((x + w) * 16 / W, 4),
                            round((y + h) * 16 / H, 4)], "texture": "#0"}
              for face, (x, y, w, h) in faces.items()}
        e = {"name": b["name"], "from": [round(v, 4) for v in b["from"]],
             "to": [round(v, 4) for v in b["to"]], "faces": fj}
        for v in e["from"] + e["to"]:
            if v < -16 or v > 32:
                raise ValueError(f"{m.name}/{b['name']} out of range")
        if b["rot"]:
            axis, angle, origin = b["rot"]
            e["rotation"] = {"angle": angle, "axis": axis, "origin": [round(v, 4) for v in origin]}
        elements.append(e)
    model = {"texture_size": [W, H], "textures": {"0": tex, "particle": tex}, "elements": elements,
             "display": display(m)}
    with open(os.path.join(out, f"models/item/decor/{m.name}.json"), "w", newline="\n") as fh:
        json.dump(model, fh, separators=(",", ":"))
    with open(os.path.join(out, f"items/decor/{m.name}.json"), "w", newline="\n") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": f"harbor:item/decor/{m.name}"}}, fh, indent=2)
        fh.write("\n")
    return len(elements), max(b["to"][1] for b in m.boxes)


if __name__ == "__main__":
    M = Mats(boatgen.Pack(sys.argv[1]))
    out = sys.argv[2]
    info = {}
    for make in FURNITURE:
        m = make(M)
        n, top = build(m, out)
        info[m.name] = {"elements": n, "height_blocks": round(top / 16, 3)}
    print(json.dumps(info, indent=1))
