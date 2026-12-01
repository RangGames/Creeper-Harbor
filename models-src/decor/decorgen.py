"""Harbor furniture models (content/furniture/furniture.yml, model harbor:decor/<id>).

Made like the ship models: the surfaces are the server resource pack's own textures (planks, logs
with their end rings, wool, stone, iron, the barrel, the chest, the boat's paddle), so furniture
has the same texture as the blocks around it. The build and the light follow the hand-made example
furniture (Desktop/model/furniture): each piece is split into its real parts (legs, slats with
gaps, frames, bands), and a clean light from above is laid over the texture (upper part brighter,
a bright top row and a dark bottom row on taller faces, top faces brighter, bottom faces darker),
with no outlines or extra marks.

Texture placement: faces sample their texture in model coordinates, like blocks, so neighbouring
parts continue each other's texture; planks and wood grain run along each part's long side, and
log ends show the log top. One texture pixel per model unit (furniture matches the blocks).
Rope and fishing net are drawn by rule in colours taken from the pack.

Overlaps: an element whose faces share a plane with a larger element (rotated parts included) is
made 0.02 smaller and moved 0.01 in, per level, on every axis, so no faces fight.

Model space: one block = 16 units, the floor at y = 0, centered on x/z 8 (offset_y 0.5 lifts the
model onto the floor). The front is +z: placed furniture faces the player who placed it.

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


# ---------------------------------------------------------------------- materials


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def ramp_of(px, lo=0.08, hi=0.92):
    """Five tones (dark -> light) at luminance quantiles of a texture's opaque pixels."""
    cs = sorted((c for row in px for c in row if c[3] > 200), key=lum)
    if not cs:
        return [(128, 128, 128, 255)] * 5
    return [cs[min(len(cs) - 1, int((lo + (hi - lo) * i / 4) * (len(cs) - 1)))][:3] + (255,) for i in range(5)]


class Tex:
    """A pack texture: side pixels, optional end pixels (log tops), grain direction in the
    texture ('u' = boards run across like planks, 'v' = grain runs up like logs), a tint and
    whether see-through pixels stay see-through."""

    def __init__(self, side, end=None, grain="u", tint=1.0, alpha=False):
        self.side = side
        self.end = end
        self.grain = grain
        self.tint = tint
        self.alpha = alpha


class Rule:
    """Rule-drawn material (rope, net) in colours from the pack."""

    def __init__(self, kind, ramp):
        self.kind = kind
        self.r = ramp


class Mats:
    def __init__(self, pack):
        self.pack = pack

    def px(self, rel):
        return [row[:] for row in self.pack.tex(rel)[:16]]

    def tex(self, name, end=None, grain="u", tint=1.0, alpha=False):
        return Tex(self.px("block/" + name), self.px("block/" + end) if end else None, grain, tint, alpha)

    def crop(self, rel, x, y, w, h):
        return self.pack.crop(rel, x, y, w, h)


def materials(P):
    t = P.tex
    rope_ramp = ramp_of(P.px("block/stripped_oak_log"))
    return {
        "spruce": t("spruce_planks"),
        "oak": t("oak_planks"),
        "dark": t("dark_oak_planks"),
        "spruce_log": t("spruce_log", "spruce_log_top", grain="v"),
        "oak_log": t("oak_log", "oak_log_top", grain="v"),
        "dark_log": t("dark_oak_log", "dark_oak_log_top", grain="v"),
        "barrel": t("barrel_side", "barrel_top", grain="v"),
        "iron": t("iron_block"),
        "dark_iron": t("polished_blackstone"),
        "gold": t("gold_block"),
        "blue": t("blue_wool"),
        "red": t("red_wool"),
        "white": t("white_wool"),
        "orange": t("orange_wool"),
        "bricks": t("stone_bricks"),
        "cobble": t("cobblestone"),
        "smooth": t("smooth_stone"),
        "andesite": t("polished_andesite"),
        "glass": t("glass", alpha=True),
        "bars": t("iron_bars", alpha=True),
        "glow": t("glowstone"),
        "rope": Rule("rope", rope_ramp),
        "net": Rule("net", rope_ramp),
    }


# ---------------------------------------------------------------------- painting


def light(face, j, ph):
    """Light from above, as the example furniture draws it."""
    if face == "up":
        return 1.1
    if face == "down":
        return 0.72
    if ph >= 3 and j == 0:
        return 1.16
    if ph >= 3 and j == ph - 1:
        return 0.8
    return 1.04 - 0.2 * (j / max(ph - 1, 1))


def lit(c, k):
    return (min(255, int(c[0] * k)), min(255, int(c[1] * k)), min(255, int(c[2] * k)), c[3])


def face_points(face, frm, to, pw, ph):
    """Model coordinates of each pixel centre of a face, row by row (image top first)."""
    sx = (to[0] - frm[0]) / pw if face in ("north", "south", "up", "down") else 0
    sz = (to[2] - frm[2]) / pw if face in ("east", "west") else (to[2] - frm[2]) / ph
    sy = (to[1] - frm[1]) / ph
    pts = []
    for j in range(ph):
        row = []
        for i in range(pw):
            if face == "north":
                p = (to[0] - (i + 0.5) * sx, to[1] - (j + 0.5) * sy, frm[2])
            elif face == "south":
                p = (frm[0] + (i + 0.5) * sx, to[1] - (j + 0.5) * sy, to[2])
            elif face == "west":
                p = (frm[0], to[1] - (j + 0.5) * sy, frm[2] + (i + 0.5) * sz)
            elif face == "east":
                p = (to[0], to[1] - (j + 0.5) * sy, to[2] - (i + 0.5) * sz)
            elif face == "up":
                p = (frm[0] + (i + 0.5) * sx, to[1], frm[2] + (j + 0.5) * sz)
            else:
                p = (frm[0] + (i + 0.5) * sx, frm[1], to[2] - (j + 0.5) * sz)
            row.append(p)
        pts.append(row)
    return pts


AXES = {"north": (0, 1, 2), "south": (0, 1, 2), "east": (2, 1, 0), "west": (2, 1, 0), "up": (0, 2, 1),
        "down": (0, 2, 1)}


def paint_tex(m, face, frm, to, pw, ph):
    size = [to[i] - frm[i] for i in range(3)]
    long_axis = max(range(3), key=lambda i: size[i])
    if max(size) < 1.5 * sorted(size)[1]:
        long_axis = None  # no clear long side: leave the texture as it is
    h_axis, v_axis, n_axis = AXES[face]
    src = m.side
    swap = False
    if long_axis is not None:
        if long_axis == n_axis:
            if m.end is not None:
                src = m.end  # log end
        elif m.grain == "u":
            swap = long_axis == v_axis  # boards run along the long side
        else:
            swap = long_axis == h_axis  # grain runs along the long side
    out = []
    pts = face_points(face, frm, to, pw, ph)
    for j in range(ph):
        row = []
        k = light(face, j, ph) * m.tint
        for i in range(pw):
            p = pts[j][i]
            u = p[h_axis]
            v = 16 - p[v_axis] if face not in ("up", "down") else p[v_axis]
            if swap:
                u, v = v, u
            c = src[int(math.floor(v)) % 16][int(math.floor(u)) % 16]
            if c[3] < 128 and not m.alpha:
                c = (c[0], c[1], c[2], 255)
            row.append(lit(c, k) if c[3] > 0 else CLEAR)
        out.append(row)
    return out


def paint_rule(m, face, pw, ph):
    out = []
    for j in range(ph):
        k = light(face, j, ph)
        row = []
        for i in range(pw):
            if m.kind == "net":
                # One-pixel cords every 4 pixels, knots a shade lighter: mostly see-through
                on = i % 4 == 0 or j % 4 == 0
                row.append(lit(m.r[3 if i % 4 == 0 and j % 4 == 0 else 2], k) if on else CLEAR)
            else:  # rope: two twisted strands
                row.append(lit(m.r[3] if (i + j) % 4 < 2 else m.r[1], k))
        out.append(row)
    return out


def exact(px):
    """A face that shows these pixels as they are (pack sprites: paddle, chest, items)."""
    return ("exact", px)


# ---------------------------------------------------------------------- model


class Model:
    def __init__(self, name):
        self.name = name
        self.boxes = []

    def box(self, name, frm, to, mat, faces=None, rot=None, skip=()):
        """A part of one material. faces: optional {face: material or exact(...)} overrides."""
        self.boxes.append({"name": name, "from": list(map(float, frm)), "to": list(map(float, to)), "mat": mat,
                           "faces": faces or {}, "rot": rot, "skip": set(skip)})

    def plane_y(self, name, x0, x1, y, z0, z1, mat):
        self.boxes.append({"name": name, "from": [x0, y, z0], "to": [x1, y, z1], "mat": mat, "faces": {},
                           "rot": None, "skip": {"north", "south", "east", "west"}})

    def plane_z(self, name, x0, x1, y0, y1, z, mat):
        self.boxes.append({"name": name, "from": [x0, y0, z], "to": [x1, y1, z], "mat": mat, "faces": {},
                           "rot": None, "skip": {"east", "west", "up", "down"}})

    def plane_x(self, name, x, y0, y1, z0, z1, mat):
        self.boxes.append({"name": name, "from": [x, y0, z0], "to": [x, y1, z1], "mat": mat, "faces": {},
                           "rot": None, "skip": {"north", "south", "up", "down"}})


def face_dims(frm, to):
    dx, dy, dz = (to[i] - frm[i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy), "up": (dx, dz),
            "down": (dx, dz)}


def shrink_overlaps(boxes):
    """An element whose faces share a plane with a larger element (rotated parts too) is made
    0.02 smaller and moved 0.01 in per level on every axis; levels come from the original
    coordinates so two shrunk elements never meet again."""
    def vol(b):
        d = [max(b["to"][i] - b["from"][i], 0.01) for i in range(3)]
        return d[0] * d[1] * d[2]

    order = sorted(range(len(boxes)), key=lambda i: -vol(boxes[i]))
    eps = 1e-6

    def coplanar(a, b):
        for ax in range(3):
            o = [i for i in range(3) if i != ax]
            for ca in (a["from"][ax], a["to"][ax]):
                for cb in (b["from"][ax], b["to"][ax]):
                    if abs(ca - cb) < eps and all(
                            min(a["to"][i], b["to"][i]) - max(a["from"][i], b["from"][i]) > eps for i in o):
                        return True
        return False

    level = {}
    for rank, i in enumerate(order):
        lv = 0
        for j in order[:rank]:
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


def ring(m, name, cx, cy, z0, z1, r, t, mats):
    """Octagonal ring standing in the x/y plane, materials alternating round it."""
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


def item(P, name):
    return exact(P.px("item/" + name))


def fishing_chair(M, P):
    m = Model("fishing_chair")
    for x in (3, 11.5):
        m.box(f"leg_front{x}", [x, 0, 11.5], [x + 1.5, 7, 13], M["spruce_log"])
        m.box(f"leg_back{x}", [x, 0, 3.5], [x + 1.5, 17, 5], M["spruce_log"])
        m.box(f"stretcher{x}", [x + 0.25, 2, 5], [x + 1.25, 3, 11.5], M["spruce"])
        m.box(f"arm{x}", [x - 0.5, 11, 3.5], [x + 2, 12, 13.5], M["oak"])
        m.box(f"arm_post{x}", [x + 0.25, 7, 11.75], [x + 1.25, 11, 12.75], M["spruce_log"])
    m.box("seat_base", [3, 6, 5], [13, 7, 12.5], M["oak"])
    m.box("cushion", [4, 7, 5.5], [12, 8, 12], M["blue"])
    for i, y in enumerate((8.5, 11, 13.5)):
        m.box(f"back_slat{i}", [4.5, y, 3.75], [11.5, y + 1.75, 4.75], M["spruce"])
    m.box("back_cap", [2.75, 17, 3.25], [13.25, 18, 5.25], M["oak"])
    return m


def net_wall(M, P):
    m = Model("net_wall")
    m.box("foot_l", [0, 0, 4], [3, 1.5, 12], M["oak"])
    m.box("foot_r", [13, 0, 4], [16, 1.5, 12], M["oak"])
    m.box("post_l", [0.5, 1.5, 7], [2.5, 19, 9], M["spruce_log"])
    m.box("post_r", [13.5, 1.5, 7], [15.5, 19, 9], M["spruce_log"])
    m.box("bar_top", [0, 17, 7.25], [16, 18.5, 8.75], M["spruce_log"])
    m.box("bar_low", [2.5, 6, 7.5], [13.5, 7, 8.5], M["spruce"])
    m.plane_z("net", 2.5, 13.5, 2, 17, 8, M["net"])
    for i, x in enumerate((4, 7.25, 10.5)):
        m.box(f"float{i}", [x, 15, 7.25], [x + 1.5, 16.5, 8.75], M["orange"])
        m.box(f"sinker{i}", [x + 0.25, 2, 7.5], [x + 1.25, 3, 8.5], M["iron"])
    return m


def anchor_statue(M, P):
    m = Model("anchor_statue")
    m.box("base", [1.5, 0, 1.5], [14.5, 1.5, 14.5], M["andesite"])
    m.box("pedestal", [2.5, 1.5, 2.5], [13.5, 6, 13.5], M["bricks"])
    m.box("cap", [2, 6, 2], [14, 7, 14], M["smooth"])
    s = M["iron"]
    m.box("shank", [7, 7, 7.25], [9, 27, 8.75], s)
    m.box("stock", [3, 23, 7.5], [13, 24.5, 8.5], s)
    m.box("ring_l", [6, 27, 7.5], [7, 30, 8.5], s)
    m.box("ring_r", [9, 27, 7.5], [10, 30, 8.5], s)
    m.box("ring_top", [6, 30, 7.5], [10, 31, 8.5], s)
    m.box("crown", [4, 7, 7.25], [12, 9, 8.75], s)
    m.box("arm_l", [3, 8, 7.25], [5, 13, 8.75], s, rot=("z", 22.5, [4, 8, 8]))
    m.box("arm_r", [11, 8, 7.25], [13, 13, 8.75], s, rot=("z", -22.5, [12, 8, 8]))
    m.box("fluke_l", [1.5, 12, 7], [4.5, 14, 9], s, rot=("z", 45, [3, 13, 8]))
    m.box("fluke_r", [11.5, 12, 7], [14.5, 14, 9], s, rot=("z", -45, [13, 13, 8]))
    m.box("rope_1", [6.5, 17, 6.75], [9.5, 18.5, 9.25], M["rope"])
    m.box("rope_2", [6.5, 19.5, 6.75], [9.5, 21, 9.25], M["rope"])
    m.box("rope_tail", [8.5, 12, 8.75], [9.5, 17, 9.75], M["rope"])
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
    m.plane_z("rail_n", 3.5, 12.5, 18, 20, 3.75, M["bars"])
    m.plane_z("rail_s", 3.5, 12.5, 18, 20, 12.25, M["bars"])
    m.plane_x("rail_w", 3.75, 18, 20, 3.5, 12.5, M["bars"])
    m.plane_x("rail_e", 12.25, 18, 20, 3.5, 12.5, M["bars"])
    m.box("lamp", [6.5, 18, 6.5], [9.5, 21.5, 9.5], M["glow"])
    m.box("lantern_room", [5.5, 18, 5.5], [10.5, 22, 10.5], M["glass"], skip=("up", "down"))
    m.box("roof", [5, 22, 5], [11, 23, 11], M["red"])
    m.box("roof_top", [6.5, 23, 6.5], [9.5, 24.5, 9.5], M["red"])
    m.box("finial", [7.5, 24.5, 7.5], [8.5, 26.5, 8.5], M["dark_iron"])
    return m


def barrel_table(M, P):
    m = Model("barrel_table")
    m.box("barrel", [2.5, 0, 2.5], [13.5, 13, 13.5], M["barrel"])
    for i in range(4):
        z = 0.5 + i * 3.8
        m.box(f"board{i}", [0.5, 13.5, z], [15.5, 15, z + 3.5], M["oak"])
    m.box("cleat_l", [3, 13, 1], [4.5, 13.5, 15], M["spruce"])
    m.box("cleat_r", [11.5, 13, 1], [13, 13.5, 15], M["spruce"])
    m.box("cod", [3, 15.05, 3], [13, 15.05, 13], None, faces={"up": item(P, "cod"), "down": item(P, "cod")},
          skip=("north", "south", "east", "west"))
    return m


def crate_stack(M, P):
    m = Model("crate_stack")
    m.box("crate", [1.5, 0, 1.5], [14.5, 8, 14.5], M["spruce"])
    for x, z in ((1, 1), (13.5, 1), (1, 13.5), (13.5, 13.5)):
        m.box(f"corner{x}_{z}", [x, 0, z], [x + 1.5, 8, z + 1.5], M["oak_log"])
    m.box("band", [1.25, 3.5, 1.25], [14.75, 4.5, 14.75], M["oak"])
    x0, x1, z0, z1, y0, y1 = 3, 13, 3, 13, 8, 13
    m.box("box_floor", [x0, y0, z0], [x1, y0 + 1, z1], M["spruce"])
    m.box("wall_n", [x0, y0, z0], [x1, y1, z0 + 1], M["spruce"])
    m.box("wall_s", [x0, y0, z1 - 1], [x1, y1, z1], M["spruce"])
    m.box("wall_w", [x0, y0, z0 + 1], [x0 + 1, y1, z1 - 1], M["spruce"])
    m.box("wall_e", [x1 - 1, y0, z0 + 1], [x1, y1, z1 - 1], M["spruce"])
    m.box("fish_a", [4, 10.5, 4], [12, 10.5, 12], None, faces={"up": item(P, "cod"), "down": item(P, "cod")},
          skip=("north", "south", "east", "west"))
    salmon = exact(boatgen.rot(P.px("item/salmon")))
    m.box("fish_b", [4, 11, 4], [12, 11, 12], None, faces={"up": salmon, "down": salmon},
          skip=("north", "south", "east", "west"))
    return m


def ship_wheel(M, P):
    m = Model("ship_wheel")
    m.box("foot", [4, 0, 5], [12, 1.5, 11], M["dark"])
    m.box("post", [7, 1.5, 7], [9, 15, 9], M["spruce_log"])
    ring(m, "rim", 8, 19, 9, 10.5, 6.5, 1.5, [M["oak"], M["spruce"]])
    m.box("hub", [6.75, 17.75, 8.5], [9.25, 20.25, 11], M["iron"])
    m.box("spoke_v", [7.5, 10.5, 9.25], [8.5, 27.5, 10.25], M["spruce"])
    m.box("spoke_h", [-0.5, 18.5, 9.25], [16.5, 19.5, 10.25], M["spruce"])
    m.box("spoke_d1", [7.5, 10.5, 9.25], [8.5, 27.5, 10.25], M["spruce"], rot=("z", 45, [8, 19, 9.75]))
    m.box("spoke_d2", [7.5, 10.5, 9.25], [8.5, 27.5, 10.25], M["spruce"], rot=("z", -45, [8, 19, 9.75]))
    return m


def life_ring_stand(M, P):
    m = Model("life_ring_stand")
    m.box("foot", [5, 0, 5], [11, 1.5, 11], M["dark"])
    m.box("post", [7, 1.5, 7], [9, 20, 9], M["spruce_log"])
    m.box("peg", [7.5, 18, 9], [8.5, 19, 10.5], M["iron"])
    ring(m, "ring", 8, 12, 9, 11, 5.5, 2, [M["red"], M["white"]])
    m.box("rope", [7.5, 15.5, 9.5], [8.5, 18, 10.5], M["rope"])
    return m


def dock_lamp(M, P):
    m = Model("dock_lamp")
    s = M["dark_iron"]
    m.box("base", [5, 0, 5], [11, 1.5, 11], M["andesite"])
    m.box("collar", [6, 1.5, 6], [10, 3, 10], s)
    m.box("post", [7, 3, 7], [9, 27, 9], s)
    m.box("knob", [6.5, 27, 6.5], [9.5, 28.5, 9.5], s)
    m.box("arm", [9, 25.5, 7.25], [14, 27, 8.75], s)
    m.box("brace", [9, 22, 7.5], [12, 23, 8.5], s, rot=("z", 45, [9, 22, 8]))
    m.box("hanger", [12.5, 23, 7.75], [13.5, 25.5, 8.25], s)
    m.box("lamp_cap", [10, 22, 5], [16, 23, 11], s)
    m.box("lamp_top", [11.5, 23, 6.5], [14.5, 24, 9.5], s)
    m.box("lamp_base", [10.5, 16, 5.5], [15.5, 17, 10.5], s)
    m.box("lamp_core", [11.5, 17, 6.5], [14.5, 21, 9.5], M["glow"])
    m.box("lamp_glass", [10.5, 17, 5.5], [15.5, 22, 10.5], M["glass"], skip=("up", "down"))
    return m


def mooring_post(M, P):
    m = Model("mooring_post")
    m.box("post", [4, 0, 4], [12, 13, 12], M["dark_log"])
    m.box("cap", [3.5, 13, 3.5], [12.5, 14.5, 12.5], M["dark_iron"])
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
    c = "entity/chest/normal"
    cr = P.crop
    # The pack's chest (vanilla chest UVs: base 14x10x14 at (0, 19), lid 14x5x14 at (0, 0))
    m.box("base", [1, 0, 1], [15, 10, 15], None,
          faces={"south": exact(cr(c, 14, 33, 14, 10)), "north": exact(cr(c, 42, 33, 14, 10)),
                 "east": exact(cr(c, 28, 33, 14, 10)), "west": exact(cr(c, 0, 33, 14, 10)),
                 "down": exact(cr(c, 28, 19, 14, 14))})
    m.box("lid", [1, 10, 1], [15, 15, 15], None,
          faces={"south": exact(cr(c, 14, 14, 14, 5)), "north": exact(cr(c, 42, 14, 14, 5)),
                 "east": exact(cr(c, 28, 14, 14, 5)), "west": exact(cr(c, 0, 14, 14, 5)),
                 "up": exact(cr(c, 14, 0, 14, 14))})
    m.box("latch", [7, 8, 15], [9, 12, 16], None,
          faces={"south": exact(cr(c, 1, 1, 2, 4)), "east": exact(cr(c, 0, 1, 1, 4)), "west": exact(cr(c, 3, 1, 1, 4)),
                 "up": exact(cr(c, 1, 0, 2, 1)), "down": exact(cr(c, 3, 0, 2, 1))})
    m.box("gold", [4, 15, 5], [8, 16.5, 9], M["gold"])
    m.box("gold_b", [9, 15, 8], [11.5, 16, 10.5], M["gold"])
    m.box("nuggets", [8, 15.05, 4], [13, 15.05, 9], None,
          faces={"up": item(P, "gold_nugget"), "down": item(P, "gold_nugget")}, skip=("north", "south", "east", "west"))
    return m


def dock_bench(M, P):
    m = Model("dock_bench")
    s = M["dark_iron"]
    for x in (1, 13.5):
        m.box(f"leg_f{x}", [x, 0, 10.5], [x + 1.5, 7, 12], s)
        m.box(f"leg_b{x}", [x, 0, 4.5], [x + 1.5, 7, 6], s)
        m.box(f"frame{x}", [x, 6, 6], [x + 1.5, 7, 10.5], s)
        m.box(f"back_post{x}", [x, 7, 3.5], [x + 1.5, 16, 5], s)
        m.box(f"arm{x}", [x - 0.5, 10.5, 4], [x + 2, 11.5, 11.5], s)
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
    m.box("mast", [7.5, 12, 7.5], [8.5, 16.5, 8.5], M["dark_iron"])
    m.box("light", [6.5, 16.5, 6.5], [9.5, 19.5, 9.5], M["glow"])
    m.box("cage", [6, 16, 6], [10, 20, 10], M["bars"], skip=("up", "down"))
    m.box("cage_top", [6, 20, 6], [10, 20.5, 10], M["dark_iron"])
    return m


def oar_rack(M, P):
    m = Model("oar_rack")
    m.box("post_l", [1, 0, 7], [3, 20, 9], M["spruce_log"])
    m.box("post_r", [13, 0, 7], [15, 20, 9], M["spruce_log"])
    m.box("rail_low", [3, 5, 7.5], [13, 6.5, 8.5], M["spruce"])
    m.box("rail_high", [3, 17, 7.5], [13, 18.5, 8.5], M["spruce"])
    b = "entity/boat/oak"
    shaft = exact(boatgen.rot(P.crop(b, 62, 18, 18, 2)))
    end = exact(P.crop(b, 80, 18, 2, 2))
    blade = boatgen.rot(P.crop(b, 62, 7, 7, 6))
    edge = exact(P.crop(b, 69, 7, 1, 6))
    for i, x in enumerate((5, 9.5)):
        m.box(f"shaft{i}", [x, 7, 9], [x + 1.5, 25, 10.5], None,
              faces={"north": shaft, "south": shaft, "east": shaft, "west": shaft, "up": end, "down": end})
        m.box(f"blade{i}", [x - 2.25, 0, 9.5], [x + 3.75, 7, 10], None,
              faces={"south": exact(blade), "north": exact(boatgen.flip(blade)), "east": edge, "west": edge})
    return m


def lobster_trap(M, P):
    m = Model("lobster_trap")
    w = M["spruce"]
    x0, x1, y0, y1, z0, z1 = 2, 14, 0, 8, 3, 13
    m.box("floor", [x0, y0, z0], [x1, y0 + 1, z1], w)
    for x, z in ((x0, z0), (x1 - 1, z0), (x0, z1 - 1), (x1 - 1, z1 - 1)):
        m.box(f"post{x}_{z}", [x, y0, z], [x + 1, y1, z + 1], M["spruce_log"])
    m.box("rail_n", [x0, y1 - 1, z0], [x1, y1, z0 + 1], w)
    m.box("rail_s", [x0, y1 - 1, z1 - 1], [x1, y1, z1], w)
    m.box("rail_w", [x0, y1 - 1, z0 + 1], [x0 + 1, y1, z1 - 1], w)
    m.box("rail_e", [x1 - 1, y1 - 1, z0 + 1], [x1, y1, z1 - 1], w)
    n = M["net"]
    m.plane_z("net_n", x0 + 1, x1 - 1, y0 + 1, y1 - 1, z0 + 0.5, n)
    m.plane_z("net_s", x0 + 1, x1 - 1, y0 + 1, y1 - 1, z1 - 0.5, n)
    m.plane_x("net_w", x0 + 0.5, y0 + 1, y1 - 1, z0 + 1, z1 - 1, n)
    m.plane_x("net_e", x1 - 0.5, y0 + 1, y1 - 1, z0 + 1, z1 - 1, n)
    m.plane_y("net_top", x0 + 1, x1 - 1, y1 - 0.5, z0 + 1, z1 - 1, n)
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
        faces = {}
        for face in ("north", "south", "east", "west", "up", "down"):
            if face in b["skip"]:
                continue
            w, h = dims[face]
            if w < 0.01 or h < 0.01:
                continue
            pw, ph = max(1, round(w)), max(1, round(h))
            src = b["faces"].get(face, b["mat"])
            if src is None:
                continue
            if isinstance(src, tuple) and src[0] == "exact":
                pix = src[1]
            elif isinstance(src, Tex):
                pix = paint_tex(src, face, b["from"], b["to"], pw, ph)
            else:
                pix = paint_rule(src, face, pw, ph)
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
        if not faces:
            continue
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
    P = Mats(boatgen.Pack(sys.argv[1]))
    M = materials(P)
    out = sys.argv[2]
    info = {}
    for make in FURNITURE:
        m = make(M, P)
        info[m.name] = build(m, out)
    print(json.dumps(info))
