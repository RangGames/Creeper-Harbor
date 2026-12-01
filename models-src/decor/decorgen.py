"""Harbor furniture models (content/furniture/furniture.yml, model harbor:decor/<id>).

Colors come from the server resource pack: every material takes a five-tone ramp measured from a
pack texture (planks, logs, wool, stone, iron, gold, glowstone...). The way a piece is built and
shaded follows the hand-made example furniture (Desktop/model/furniture): furniture is split into
its real parts (legs, separate slats with gaps, metal frames and bands), and every face is painted
by rule, never with random dots:
- a one-pixel darker outline around each face, a highlight along the top edge, the lower third a
  step darker, top faces lighter and bottom faces darker (light from above)
- wood: boards with seams and grain along the long side of the face; bark stripes on logs
- metal: dark body, bright top/left edges and corner rivets; cloth: soft gradient and a stitch line
- crates: frame border, diagonal boards inside, metal corners; stone: brick courses
One texture pixel per model unit, so furniture matches the blocks around it.

Overlaps: faces of different elements lying in the same plane fight. An element whose faces share
a plane with a larger element (rotated parts included) is made 0.02 smaller and moved 0.01 in, per
level, on every axis (the larger one stays), so the planes never coincide.

Model space: one block = 16 units, the floor at y = 0, centered on x/z 8 (furniture stands at the
block's bottom centre; offset_y 0.5 lifts the model onto the floor). The front is +z: placed
furniture faces the player who placed it, and a sitter faces the same way.

The ramps are measured from the server pack at build time; the output is kept in the server pack.
Usage: python3 decorgen.py <server Harbor plugin dir (holds pack/)> <out assets/harbor dir>
"""
import hashlib
import json
import math
import os
import sys

sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "ship"))
import boatgen  # noqa: E402  (Pack: reads pack textures)
import shipgen  # noqa: E402  (Atlas)

CLEAR = (0, 0, 0, 0)

# Hand-made example furniture (colours for wood, metal and paint come from it)
EXAMPLES = os.environ.get("HARBOR_EXAMPLES", os.path.join(os.path.expanduser("~"), "Desktop", "model", "furniture"))


def warm(r, g, b):
    """Wood browns and oranges (red above green above blue)."""
    return r > g > b and r - b > 40


def steel(r, g, b):
    """Grey and blue-grey metal (low saturation)."""
    return max(r, g, b) - min(r, g, b) < 40 and max(r, g, b) > 40 and b >= r - 4


def orange(r, g, b):
    return r > 180 and 60 < g < 170 and b < 80


# ---------------------------------------------------------------------- ramps from the pack


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def ramp_of(px, lo=0.08, hi=0.92):
    """Five tones (dark -> light) at luminance quantiles of a texture's opaque pixels."""
    cs = sorted((c for row in px for c in row if c[3] > 200), key=lum)
    if not cs:
        return [(128, 128, 128, 255)] * 5
    out = []
    for i in range(5):
        q = lo + (hi - lo) * i / 4
        c = cs[min(len(cs) - 1, int(q * (len(cs) - 1)))]
        out.append((c[0], c[1], c[2], 255))
    # The pack shares a small palette, so neighbours often repeat: blend repeats between the
    # distinct tones around them so all five steps differ
    for i in range(1, 5):
        if out[i] == out[i - 1]:
            j = i
            while j < 5 and out[j] == out[i - 1]:
                j += 1
            hi_c = out[j] if j < 5 else shade(out[i - 1], 1.18)
            n = j - i + 1
            for k in range(i, j):
                t = (k - i + 1) / n
                out[k] = tuple(int(out[i - 1][c] * (1 - t) + hi_c[c] * t) for c in range(3)) + (255,)
    return out


def shade(c, k):
    return (max(0, min(255, int(c[0] * k))), max(0, min(255, int(c[1] * k))), max(0, min(255, int(c[2] * k))),
            c[3])


class Mat:
    """A material: kind (how faces are painted) and a ramp of five tones from the pack."""

    def __init__(self, kind, ramp, alpha=255):
        self.kind = kind
        self.r = ramp
        self.alpha = alpha
        self.outline = shade(ramp[0], 0.88)

    def tone(self, i):
        return self.r[max(0, min(4, i))]


class Palette:
    def __init__(self, pack):
        self.pack = pack
        self.cache = {}

    def ramp(self, tex):
        if tex not in self.cache:
            px = self.pack.tex(tex)
            self.cache[tex] = ramp_of([row for row in px[:16]])
        return self.cache[tex]

    def mat(self, kind, tex, alpha=255):
        return Mat(kind, self.ramp(tex), alpha)

    def texture(self, tex):
        return TexMat([row[:] for row in self.pack.tex(tex)[:16]])

    def example(self, kind, png, keep):
        """Ramp from an example furniture texture, using only the pixels keep(r, g, b) accepts."""
        key = ("ex", png, keep.__name__)
        if key not in self.cache:
            px = boatgen.read_png(os.path.join(EXAMPLES, png + ".png"))
            sel = [[c for c in row if c[3] > 200 and keep(*c[:3])] for row in px]
            self.cache[key] = ramp_of(sel)
        return Mat(kind, self.cache[key])


# ---------------------------------------------------------------------- face painting


def paint(m, face, w, h, long_axis):
    """Pixels for one face of material m, in the example furniture's plain style: a flat colour
    with soft light from above (upper half lighter, a bright top row and a dark bottom row on
    taller faces, top faces lighter and bottom faces darker), no outlines and few marks. long_axis
    tells whether the part runs along the face's width ('w') or height ('h')."""
    k = m.kind
    if k == "texture":
        return boatgen.tile(m.px, w, h, keep=0)
    side = face not in ("up", "down")
    out = [[CLEAR] * w for _ in range(h)]
    for y in range(h):
        for x in range(w):
            if k == "net":
                on = x % 3 == 0 or y % 3 == 0
                out[y][x] = m.tone(3) if on else CLEAR
                continue
            if k == "glass":
                frame = x == 0 or y == 0 or x == w - 1 or y == h - 1
                t = m.tone(1 if frame else (4 if (x + y) % 6 == 0 and x + y < (w + h) // 2 else 3))
                out[y][x] = t if frame else (t[0], t[1], t[2], 130)
                continue
            if k == "glow":
                cx, cy = (w - 1) / 2, (h - 1) / 2
                d = max(abs(x - cx) / max(cx, 1), abs(y - cy) / max(cy, 1))
                out[y][x] = m.tone(4 if d < 0.6 else 3)
                continue
            if k == "rope":
                out[y][x] = m.tone(3 if (x + y) % 4 < 2 else 2)
                continue
            # Light from above
            if face == "up":
                t = 3
            elif face == "down":
                t = 1
            else:
                t = 3 if y < (h + 1) // 2 else 2
                if h >= 4 and y == 0:
                    t = 4
                elif h >= 4 and y == h - 1:
                    t = 1
            if k == "wood":
                across = y if long_axis == "w" else x
                span = h if long_axis == "w" else w
                if span >= 6 and across % 4 == 3 and 0 < across < span - 1:
                    t = max(0, t - 2)  # board seam
            elif k == "metal":
                if side and y == 0:
                    t = 4
            elif k == "crate":
                border = x == 0 or y == 0 or x == w - 1 or y == h - 1
                if border:
                    t = 4 if (y == 0 and side) else 3
                elif (x + y) % 4 < 2:
                    t = max(1, t - 1)
            out[y][x] = m.tone(t)
    if k == "crate" and w >= 4 and h >= 4:
        for (x, y) in ((0, 0), (w - 1, 0), (0, h - 1), (w - 1, h - 1)):
            out[y][x] = (110, 118, 128, 255)  # corner caps
    return out


class TexMat:
    """A material that is a pack texture tiled as it is (stone, as in the examples)."""

    def __init__(self, px):
        self.kind = "texture"
        self.px = px


# ---------------------------------------------------------------------- model


class Model:
    def __init__(self, name):
        self.name = name
        self.boxes = []

    def box(self, name, frm, to, mat, faces=None, rot=None, skip=()):
        """A part of one material. faces: optional {face: Mat or pixel array} overrides."""
        self.boxes.append({"name": name, "from": list(map(float, frm)), "to": list(map(float, to)), "mat": mat,
                           "faces": faces or {}, "rot": rot, "skip": set(skip)})

    def sprite_y(self, name, x0, x1, y, z0, z1, px):
        """Flat sprite lying at height y (an item picture, kept whole)."""
        self.boxes.append({"name": name, "from": [x0, y, z0], "to": [x1, y, z1], "mat": None,
                           "faces": {"up": px, "down": px}, "rot": None, "skip": set(), "plane": True})


def face_dims(frm, to):
    dx, dy, dz = (to[i] - frm[i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy), "up": (dx, dz),
            "down": (dx, dz)}


def shrink_overlaps(boxes):
    """Shrink elements whose faces share a plane with a larger element by 0.01 per level."""
    def vol(b):
        d = [max(b["to"][i] - b["from"][i], 0.01) for i in range(3)]
        return d[0] * d[1] * d[2]

    order = sorted(range(len(boxes)), key=lambda i: -vol(boxes[i]))
    level = {}
    eps = 1e-6

    def coplanar(a, b):
        for ax in range(3):
            o = [i for i in range(3) if i != ax]
            for ca in (a["from"][ax], a["to"][ax]):
                for cb in (b["from"][ax], b["to"][ax]):
                    if abs(ca - cb) < eps:
                        if all(min(a["to"][i], b["to"][i]) - max(a["from"][i], b["from"][i]) > eps for i in o):
                            return True
        return False

    # Levels from the original coordinates first, so two shrunk elements never meet again
    for rank, i in enumerate(order):
        lv = 0
        for j in order[:rank]:
            # Rotated parts too: faces across a rotation axis stay in their plane (ring fronts)
            if coplanar(boxes[i], boxes[j]):
                lv = max(lv, level[j] + 1)
        level[i] = lv
    for i, lv in level.items():
        b = boxes[i]
        d = 0.01 * lv
        for ax in range(3):
            if lv and b["to"][ax] - b["from"][ax] > 2 * d + eps:
                b["from"][ax] += d
                b["to"][ax] -= d


# ---------------------------------------------------------------------- shapes


def ring(m, name, cx, cy, z0, z1, r, t, mats):
    """Octagonal ring in the x/y plane: straight segments at the top, bottom and sides, diagonal
    ones turned 45 degrees about their centre; materials alternate."""
    seg = 2 * r * math.tan(math.pi / 8) + 0.5
    for i in range(8):
        a = math.radians(i * 45)
        x = cx + math.sin(a) * (r - t / 2)
        y = cy + math.cos(a) * (r - t / 2)
        mat = mats[i % len(mats)]
        if i % 2 == 0:
            if i in (0, 4):
                m.box(f"{name}{i}", [x - seg / 2, y - t / 2, z0], [x + seg / 2, y + t / 2, z1], mat)
            else:
                m.box(f"{name}{i}", [x - t / 2, y - seg / 2, z0], [x + t / 2, y + seg / 2, z1], mat)
        else:
            angle = -45 if i in (1, 5) else 45
            m.box(f"{name}{i}", [x - seg / 2, y - t / 2, z0], [x + seg / 2, y + t / 2, z1], mat,
                  rot=("z", angle, [x, y, (z0 + z1) / 2]))


# ---------------------------------------------------------------------- furniture


def mats(P):
    ex = P.example
    return {
        # Woods: the examples' light box wood, their table wood and their dark bench wood
        "oak": ex("wood", "furniture_wooden_box", warm),
        "spruce": ex("wood", "ni_furniture_table", warm),
        "dark": ex("wood", "furniture_wooden_bench", warm),
        "spruce_log": ex("wood", "ni_furniture_table", warm),
        "oak_log": ex("wood", "furniture_wooden_box", warm),
        "dark_log": ex("wood", "furniture_wooden_bench", warm),
        "barrel": ex("wood", "ni_furniture_table", warm),
        "crate": ex("crate", "furniture_wooden_box", warm),
        # Metals: the examples' benches (blue-grey) and the pack's iron
        "steel": ex("metal", "furniture_bench", steel),
        "iron": P.mat("metal", "block/iron_bars"),
        "anchor": ex("metal", "furniture_wooden_bench", steel),
        "gold": P.mat("metal", "block/gold_block"),
        # Cloth and paint: pack wool, the examples' cone orange
        "blue": P.mat("cloth", "block/blue_wool"),
        "red": P.mat("cloth", "block/red_wool"),
        "white": P.mat("cloth", "block/white_wool"),
        "orange": ex("cloth", "furniture_rubbercone", orange),
        # Stone as the pack draws it (the examples use full stone textures too)
        "stone": P.texture("block/stone_bricks"),
        "smooth": P.texture("block/smooth_stone"),
        "cobble": P.texture("block/cobblestone"),
        "glass": P.mat("glass", "block/glass"),
        "glow": P.mat("glow", "block/glowstone"),
        "rope": P.mat("rope", "block/stripped_oak_log"),
        "net": P.mat("net", "block/stripped_oak_log"),
    }


def item_px(P, name):
    return [row[:] for row in P.pack.tex("item/" + name)[:16]]


def fishing_chair(M, P):
    m = Model("fishing_chair")
    for x in (3, 11.5):
        m.box(f"leg_f{x}", [x, 0, 11.5], [x + 1.5, 7, 13], M["spruce"])
        m.box(f"post_{x}", [x, 0, 3], [x + 1.5, 17, 4.5], M["spruce"])
        m.box(f"arm_{x}", [x - 0.5, 11, 3], [x + 2, 12, 13.5], M["oak"])
        m.box(f"arm_post_{x}", [x, 7, 11.5], [x + 1.5, 11, 13], M["spruce"])
    # Seat frame rails and a sagging canvas
    m.box("rail_f", [3, 6, 12], [13, 7, 13], M["spruce"])
    m.box("rail_b", [3, 6, 3.5], [13, 7, 4.5], M["spruce"])
    m.box("rail_l", [3, 6, 4.5], [4, 7, 12], M["spruce"])
    m.box("rail_r", [12, 6, 4.5], [13, 7, 12], M["spruce"])
    m.box("canvas", [4, 6.5, 4.5], [12, 7.5, 12], M["blue"])
    m.box("back", [4.5, 9, 3.25], [11.5, 16, 4.25], M["blue"])
    m.box("back_rail", [3, 16, 3], [13, 17, 4.5], M["spruce"])
    return m


def net_wall(M, P):
    m = Model("net_wall")
    m.box("post_l", [0.5, 0, 7], [2.5, 18, 9], M["spruce_log"])
    m.box("post_r", [13.5, 0, 7], [15.5, 18, 9], M["spruce_log"])
    m.box("bar", [0, 16, 7.25], [16, 17.5, 8.75], M["spruce"])
    m.box("net", [2.5, 2.5, 8], [13.5, 16, 8], M["net"], skip=("east", "west", "up", "down"))
    for i, x in enumerate((4, 7.25, 10.5)):
        m.box(f"float{i}", [x, 13.5, 7.25], [x + 1.5, 15, 8.75], M["orange"])
    m.box("weight", [3, 1.5, 7.5], [13, 2.5, 8.5], M["steel"])
    m.box("foot_l", [0, 0, 5], [3, 1, 11], M["spruce"])
    m.box("foot_r", [13, 0, 5], [16, 1, 11], M["spruce"])
    return m


def anchor_statue(M, P):
    m = Model("anchor_statue")
    m.box("plinth", [2, 0, 2], [14, 1.5, 14], M["smooth"])
    m.box("pedestal", [3, 1.5, 3], [13, 5, 13], M["stone"])
    m.box("cap", [2.5, 5, 2.5], [13.5, 6, 13.5], M["smooth"])
    s = M["anchor"]
    m.box("shank", [7, 6, 7.25], [9, 27, 8.75], s)
    m.box("stock", [3, 23, 7.5], [13, 24.5, 8.5], s)
    m.box("ring_l", [6, 27, 7.5], [7, 30, 8.5], s)
    m.box("ring_r", [9, 27, 7.5], [10, 30, 8.5], s)
    m.box("ring_top", [6, 30, 7.5], [10, 31, 8.5], s)
    m.box("crown", [4, 6, 7.25], [12, 8, 8.75], s)
    m.box("arm_l", [3, 7, 7.25], [5, 12, 8.75], s, rot=("z", 22.5, [4, 7, 8]))
    m.box("arm_r", [11, 7, 7.25], [13, 12, 8.75], s, rot=("z", -22.5, [12, 7, 8]))
    m.box("fluke_l", [1.5, 11, 7], [4.5, 13, 9], s, rot=("z", 45, [3, 12, 8]))
    m.box("fluke_r", [11.5, 11, 7], [14.5, 13, 9], s, rot=("z", -45, [13, 12, 8]))
    # Rope wound round the shank
    m.box("rope_1", [6.5, 17, 6.75], [9.5, 18.5, 9.25], M["rope"])
    m.box("rope_2", [6.5, 19.5, 6.75], [9.5, 21, 9.25], M["rope"])
    return m


def lighthouse_model(M, P):
    m = Model("lighthouse_model")
    m.box("base", [2, 0, 2], [14, 2, 14], M["cobble"])
    m.box("tower1", [4, 2, 4], [12, 7, 12], M["red"])
    m.box("tower2", [4.5, 7, 4.5], [11.5, 12, 11.5], M["white"])
    m.box("tower3", [5, 12, 5], [11, 17, 11], M["red"])
    m.box("door", [6.5, 2, 11.5], [9.5, 6, 12.5], M["dark"])
    m.box("window", [7, 13.5, 10.5], [9, 15.5, 11.5], M["glass"])
    m.box("gallery", [3.5, 17, 3.5], [12.5, 18, 12.5], M["dark"])
    for i, (x, z) in enumerate(((3.5, 3.5), (12, 3.5), (3.5, 12), (12, 12))):
        m.box(f"rail_post{i}", [x, 18, z], [x + 0.5, 20, z + 0.5], M["steel"])
    m.box("rail_n", [3.5, 19.5, 3.5], [12.5, 20, 4], M["steel"])
    m.box("rail_s", [3.5, 19.5, 12], [12.5, 20, 12.5], M["steel"])
    m.box("lamp", [6.5, 18, 6.5], [9.5, 21.5, 9.5], M["glow"])
    m.box("lantern_room", [5.5, 18, 5.5], [10.5, 22, 10.5], M["glass"], skip=("up", "down"))
    m.box("roof", [5, 22, 5], [11, 23, 11], M["red"])
    m.box("roof_top", [6.5, 23, 6.5], [9.5, 24.5, 9.5], M["red"])
    m.box("vane", [7.5, 24.5, 7.5], [8.5, 26.5, 8.5], M["steel"])
    return m


def barrel_table(M, P):
    m = Model("barrel_table")
    m.box("barrel", [2.5, 0, 2.5], [13.5, 13, 13.5], M["barrel"])
    for i, y in enumerate((2, 10)):
        m.box(f"hoop{i}", [2, y, 2], [14, y + 1.5, 14], M["steel"])
    # Tabletop of four boards with gaps, cleats underneath
    for i in range(4):
        z = 0.5 + i * 3.75
        m.box(f"board{i}", [0.5, 13.5, z], [15.5, 15, z + 3.5], M["oak"])
    m.box("cleat_l", [3, 13, 1], [4.5, 13.5, 15], M["dark"])
    m.box("cleat_r", [11.5, 13, 1], [13, 13.5, 15], M["dark"])
    m.sprite_y("cod", 3, 13, 15.05, 3, 13, item_px(P, "cod"))
    return m


def crate_stack(M, P):
    m = Model("crate_stack")
    m.box("crate", [1, 0, 1], [15, 8, 15], M["crate"])
    x0, x1, z0, z1, y0, y1 = 3, 13, 3, 13, 8, 13
    m.box("box_floor", [x0, y0, z0], [x1, y0 + 1, z1], M["spruce"])
    m.box("wall_n", [x0, y0, z0], [x1, y1, z0 + 1], M["crate"])
    m.box("wall_s", [x0, y0, z1 - 1], [x1, y1, z1], M["crate"])
    m.box("wall_w", [x0, y0, z0 + 1], [x0 + 1, y1, z1 - 1], M["spruce"])
    m.box("wall_e", [x1 - 1, y0, z0 + 1], [x1, y1, z1 - 1], M["spruce"])
    m.sprite_y("fish_a", 4, 12, 10.5, 4, 12, item_px(P, "cod"))
    m.sprite_y("fish_b", 4, 12, 11, 4, 12, boatgen.rot(item_px(P, "salmon")))
    return m


def ship_wheel(M, P):
    m = Model("ship_wheel")
    m.box("foot", [4, 0, 5], [12, 1.5, 11], M["dark"])
    m.box("post", [7, 1.5, 7], [9, 15, 9], M["oak_log"])
    cx, cy, z0, z1 = 8, 19, 9, 10.5
    ring(m, "rim", cx, cy, z0, z1, 6.5, 1.5, [M["oak"], M["spruce"]])
    m.box("hub", [7, 18, 8.5], [9, 20, 11], M["steel"])
    m.box("spoke_v", [7.5, 11, 9.25], [8.5, 27, 10.25], M["spruce"])
    m.box("spoke_h", [0, 18.5, 9.25], [16, 19.5, 10.25], M["spruce"])
    m.box("spoke_d1", [7.5, 11, 9.25], [8.5, 27, 10.25], M["spruce"], rot=("z", 45, [8, 19, 9.75]))
    m.box("spoke_d2", [7.5, 11, 9.25], [8.5, 27, 10.25], M["spruce"], rot=("z", -45, [8, 19, 9.75]))
    return m


def life_ring_stand(M, P):
    m = Model("life_ring_stand")
    m.box("foot", [5, 0, 5], [11, 1.5, 11], M["dark"])
    m.box("post", [7, 0, 7], [9, 20, 9], M["spruce_log"])
    m.box("hook", [7.5, 18, 9], [8.5, 19, 10.5], M["steel"])
    ring(m, "ring", 8, 12, 9, 11, 5.5, 2, [M["red"], M["white"]])
    m.box("rope", [7.5, 15.5, 9.5], [8.5, 18, 10.5], M["rope"])
    return m


def dock_lamp(M, P):
    m = Model("dock_lamp")
    s = M["steel"]
    m.box("base", [5, 0, 5], [11, 1.5, 11], s)
    m.box("collar", [6, 1.5, 6], [10, 3, 10], s)
    m.box("post", [7, 3, 7], [9, 27, 9], s)
    m.box("knob", [6.5, 27, 6.5], [9.5, 28.5, 9.5], s)
    m.box("arm", [9, 25.5, 7.25], [14, 27, 8.75], s)
    m.box("brace", [9, 22, 7.5], [12, 23, 8.5], s, rot=("z", 45, [9, 22, 8]))
    m.box("chain", [12.5, 23, 7.75], [13.5, 25.5, 8.25], s)
    m.box("lamp_cap", [10, 22, 5], [16, 23, 11], s)
    m.box("lamp_top", [11.5, 23, 6.5], [14.5, 24, 9.5], s)
    m.box("lamp_base", [10.5, 16, 5.5], [15.5, 17, 10.5], s)
    m.box("lamp_core", [11.5, 17, 6.5], [14.5, 21, 9.5], M["glow"])
    m.box("lamp_glass", [10.5, 17, 5.5], [15.5, 22, 10.5], M["glass"], skip=("up", "down"))
    return m


def mooring_post(M, P):
    m = Model("mooring_post")
    m.box("post", [4, 0, 4], [12, 13, 12], M["dark_log"])
    m.box("cap", [3.5, 13, 3.5], [12.5, 14.5, 12.5], M["steel"])
    m.box("rope_1", [3.5, 6, 3.5], [12.5, 7.5, 12.5], M["rope"])
    m.box("rope_2", [3.5, 8, 3.5], [12.5, 9.5, 12.5], M["rope"])
    m.box("rope_end", [7, 0, 12], [9, 1.5, 16], M["rope"])
    return m


def rope_coil(M, P):
    m = Model("rope_coil")
    r = M["rope"]
    for i, (a, b, y0, y1) in enumerate(((1.5, 14.5, 0, 1.5), (3, 13, 1.5, 3), (4.5, 11.5, 3, 4.5))):
        m.box(f"turn{i}_n", [a, y0, a], [b, y1, a + 1.5], r)
        m.box(f"turn{i}_s", [a, y0, b - 1.5], [b, y1, b], r)
        m.box(f"turn{i}_w", [a, y0, a + 1.5], [a + 1.5, y1, b - 1.5], r)
        m.box(f"turn{i}_e", [b - 1.5, y0, a + 1.5], [b, y1, b - 1.5], r)
    m.box("end", [14.5, 0, 6], [16, 1.5, 7.5], r)
    return m


def treasure_chest(M, P):
    m = Model("treasure_chest")
    m.box("base", [1, 0, 2], [15, 9, 14], M["dark"])
    m.box("lid", [1, 9, 2], [15, 13, 14], M["dark"])
    m.box("lid_top", [1.5, 13, 2.5], [14.5, 14.5, 13.5], M["dark"])
    for i, x in enumerate((2.5, 12)):
        m.box(f"band{i}", [x, 0, 1.5], [x + 1.5, 14.75, 14.5], M["steel"])
    m.box("rim", [0.5, 8.5, 1.5], [15.5, 9.5, 14.5], M["steel"])
    m.box("lock", [7, 6.5, 14], [9, 10, 15], M["gold"])
    m.box("coins", [5, 14.5, 5], [8, 15.5, 8], M["gold"])
    m.box("coins_b", [9, 14.5, 7], [11, 15, 10], M["gold"])
    return m


def dock_bench(M, P):
    m = Model("dock_bench")
    s = M["steel"]
    for x in (1, 13.5):
        m.box(f"leg_f{x}", [x, 0, 10.5], [x + 1.5, 7, 12], s)
        m.box(f"leg_b{x}", [x, 0, 4.5], [x + 1.5, 7, 6], s)
        m.box(f"frame{x}", [x, 6, 4.5], [x + 1.5, 7, 12], s)
        m.box(f"back_post{x}", [x, 7, 3.5], [x + 1.5, 16, 5], s)
        m.box(f"arm{x}", [x - 0.5, 10.5, 4], [x + 2, 11.5, 11.5], s)
    # Seat and back slats with gaps
    for i in range(3):
        z = 5.5 + i * 2.25
        m.box(f"seat{i}", [0, 7, z], [16, 8.5, z + 2], M["spruce"])
    for i in range(3):
        y = 9 + i * 2.25
        m.box(f"back{i}", [0, y, 2.75], [16, y + 2, 3.75], M["spruce"])
    return m


def buoy(M, P):
    m = Model("buoy")
    m.box("float", [3, 0, 3], [13, 6, 13], M["red"])
    m.box("band", [4, 6, 4], [12, 8, 12], M["white"])
    m.box("cone", [5, 8, 5], [11, 12, 11], M["red"])
    m.box("mast", [7.5, 12, 7.5], [8.5, 16.5, 8.5], M["steel"])
    m.box("light", [6.5, 16.5, 6.5], [9.5, 19.5, 9.5], M["glow"])
    for i, (x, z) in enumerate(((6, 6), (9.5, 6), (6, 9.5), (9.5, 9.5))):
        m.box(f"cage{i}", [x, 16, z], [x + 0.5, 20, z + 0.5], M["steel"])
    m.box("cage_top", [6, 20, 6], [10, 20.5, 10], M["steel"])
    return m


def oar_rack(M, P):
    m = Model("oar_rack")
    m.box("post_l", [1, 0, 7], [3, 20, 9], M["spruce_log"])
    m.box("post_r", [13, 0, 7], [15, 20, 9], M["spruce_log"])
    m.box("rail_low", [3, 5, 7.5], [13, 6.5, 8.5], M["spruce"])
    m.box("rail_high", [3, 17, 7.5], [13, 18.5, 8.5], M["spruce"])
    for i, x in enumerate((5, 9.5)):
        m.box(f"shaft{i}", [x, 7, 9], [x + 1.5, 25, 10.5], M["oak"])  # noqa
        m.box(f"grip{i}", [x - 0.25, 22, 8.75], [x + 1.75, 25.5, 10.75], M["dark"])
        m.box(f"blade{i}", [x - 1.75, 0, 9.5], [x + 3.25, 7.5, 10], M["oak"])
    return m


def lobster_trap(M, P):
    m = Model("lobster_trap")
    w = M["spruce"]
    x0, x1, y0, y1, z0, z1 = 2, 14, 0, 8, 3, 13
    m.box("floor", [x0, y0, z0], [x1, y0 + 1, z1], w)
    for x, z in ((x0, z0), (x1 - 1, z0), (x0, z1 - 1), (x1 - 1, z1 - 1)):
        m.box(f"post_{x}_{z}", [x, y0, z], [x + 1, y1, z + 1], w)
    m.box("rail_n", [x0, y1 - 1, z0], [x1, y1, z0 + 1], w)
    m.box("rail_s", [x0, y1 - 1, z1 - 1], [x1, y1, z1], w)
    m.box("rail_w", [x0, y1 - 1, z0 + 1], [x0 + 1, y1, z1 - 1], w)
    m.box("rail_e", [x1 - 1, y1 - 1, z0 + 1], [x1, y1, z1 - 1], w)
    n = M["net"]
    m.box("net_n", [x0 + 1, y0 + 1, z0 + 0.5], [x1 - 1, y1 - 1, z0 + 0.5], n, skip=("east", "west", "up", "down"))
    m.box("net_s", [x0 + 1, y0 + 1, z1 - 0.5], [x1 - 1, y1 - 1, z1 - 0.5], n, skip=("east", "west", "up", "down"))
    m.box("net_w", [x0 + 0.5, y0 + 1, z0 + 1], [x0 + 0.5, y1 - 1, z1 - 1], n, skip=("north", "south", "up", "down"))
    m.box("net_e", [x1 - 0.5, y0 + 1, z0 + 1], [x1 - 0.5, y1 - 1, z1 - 1], n, skip=("north", "south", "up", "down"))
    m.box("net_top", [x0 + 1, y1 - 0.5, z0 + 1], [x1 - 1, y1 - 0.5, z1 - 1], n,
          skip=("north", "south", "east", "west"))
    ring(m, "mouth", 8, 4, z1, z1 + 1, 3, 1, [M["rope"]])
    m.box("float", [6.5, 8, 6.5], [9.5, 10, 9.5], M["orange"])
    return m


FURNITURE = [fishing_chair, net_wall, anchor_statue, lighthouse_model, barrel_table, crate_stack,
             ship_wheel, life_ring_stand, dock_lamp, mooring_post, rope_coil, treasure_chest,
             dock_bench, buoy, oar_rack, lobster_trap]


# ---------------------------------------------------------------------- output


def display(m):
    """Held/shop views (the placed model uses none): fit the tallest side into a block."""
    top = max(b["to"][1] for b in m.boxes)
    s = round(min(1.0, 16.0 / max(top, 16.0)), 3)
    lift = round((8 - top / 2) * s, 2)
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
    shrink_overlaps(m.boxes)
    atlas = shipgen.Atlas(128)
    els = []
    for b in m.boxes:
        dims = face_dims(b["from"], b["to"])
        size = [b["to"][i] - b["from"][i] for i in range(3)]
        faces = {}
        for face in ("north", "south", "east", "west", "up", "down"):
            if face in b["skip"]:
                continue
            if b.get("plane") and face not in b["faces"]:
                continue
            w, h = dims[face]
            if w < 0.01 or h < 0.01:
                continue
            pw, ph = max(1, round(w)), max(1, round(h))
            src = b["faces"].get(face, b["mat"])
            if isinstance(src, (Mat, TexMat)):
                axis = {"north": (0, 1), "south": (0, 1), "east": (2, 1), "west": (2, 1), "up": (0, 2),
                        "down": (0, 2)}[face]
                long_axis = "w" if size[axis[0]] >= size[axis[1]] else "h"
                pix = paint(src, face, pw, ph, long_axis)
            else:
                pix = src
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
        e = {"name": b["name"], "from": [round(v, 4) for v in b["from"]], "to": [round(v, 4) for v in b["to"]],
             "faces": fj}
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
    return len(elements)


if __name__ == "__main__":
    P = Palette(boatgen.Pack(sys.argv[1]))
    M = mats(P)
    out = sys.argv[2]
    info = {}
    for make in FURNITURE:
        m = make(M, P)
        info[m.name] = build(m, out)
    print(json.dumps(info))
