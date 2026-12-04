"""Harbor furniture models in the hand-made style (content/furniture/furniture.yml, harbor:decor/<id>).

The user remade four pieces by hand in Blockbench (ref/: anchor_statue, fishing_chair, dock_lamp,
buoy). Those four go into the pack as drawn. The ship wheel (ref/ship_wheel.bbmodel) keeps its
hand-made shape and is painted here. The treasure chest is left out: it stays the decorgen.py model
with the pack's chest texture, as the user preferred. The other pieces are built here in the same
style:

- Parts on whole or half units, thick and joined (legs and posts 2 x 2, boards 1 thick, no 0.01
  insets); overlapping parts are laid out so no two faces share a plane.
- Every surface is painted from a swatch cut out of the hand-made textures (light planks and the
  dark legs of the chair, the blue cushion, the buoy's red planks and cream band, the lamp's dark
  iron and stone foot, the anchor's stone, iron and rope). Faces sample their swatch in model
  coordinates, like blocks, so neighbouring parts continue each other's pattern; planks and grain
  run along each part's long side. Colours the references lack (dark planks, orange floats, gold)
  are the reference swatches re-coloured, keeping their pattern.
- No extra light is painted in: the game's face shading does it, as in the references.

Model space: one block = 16 units, the floor at y = 0, centered on x/z 8; the front is +z.

Usage: python3 decorstyle.py <server Harbor plugin dir (holds pack/)> <out assets/harbor dir> [bbmodel dir]
Writes items/, models/ and textures/ for every piece, and with a third argument a .bbmodel of each
built piece for editing in Blockbench.
"""
import base64
import colorsys
import json
import math
import os
import sys
import uuid

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "ship"))
import boatgen  # noqa: E402  (Pack: pack sprites, read_png)
import decorgen  # noqa: E402  (display, face_points, AXES, face_dims, ring layout)
import shipgen  # noqa: E402  (Atlas)

CLEAR = (0, 0, 0, 0)
REF = os.path.join(HERE, "ref")
# the user's hand-made models: all four lend swatches; the dock lamp and the buoy are made by
# decorhand.py now, so only the anchor statue and the fishing chair are written to the pack
REFS = ["anchor_statue", "fishing_chair", "dock_lamp", "buoy"]
HAND_MADE = ["anchor_statue", "fishing_chair"]
# ref/ship_wheel.bbmodel is hand-modelled too, but only its shape is used (painted here)


# ---------------------------------------------------------------------- reference textures


def png_pixels(data):
    """RGBA rows of a PNG (8-bit RGB or RGBA, as Blockbench writes)."""
    import struct
    import zlib
    w = h = 0
    idat = b""
    i = 8
    ct = 6
    while i < len(data):
        n = struct.unpack(">I", data[i:i + 4])[0]
        t = data[i + 4:i + 8]
        c = data[i + 8:i + 8 + n]
        i += 12 + n
        if t == b"IHDR":
            w, h, bd, ct = struct.unpack(">IIBB", c[:10])
            if bd != 8 or ct not in (2, 6):
                raise ValueError("unsupported png")
        elif t == b"IDAT":
            idat += c
    bpp = 4 if ct == 6 else 3
    raw = zlib.decompress(idat)
    st = w * bpp
    prev = bytearray(st)
    rows = []
    p = 0
    for _ in range(h):
        f = raw[p]
        p += 1
        line = bytearray(raw[p:p + st])
        p += st
        for x in range(st):
            a = line[x - bpp] if x >= bpp else 0
            b = prev[x]
            c = prev[x - bpp] if x >= bpp else 0
            if f == 1:
                line[x] = (line[x] + a) & 255
            elif f == 2:
                line[x] = (line[x] + b) & 255
            elif f == 3:
                line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                pa, pb, pc = abs(b - c), abs(a - c), abs(a + b - 2 * c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        prev = line
        rows.append([tuple(line[x * bpp:x * bpp + bpp]) + ((255,) if bpp == 3 else ()) for x in range(w)])
    return rows


def load_ref(name):
    with open(os.path.join(REF, name + ".bbmodel"), encoding="utf-8") as fh:
        m = json.load(fh)
    src = m["textures"][0]["source"].split(",", 1)[1]
    return m, png_pixels(base64.b64decode(src))


class Refs:
    def __init__(self):
        self.px = {n: load_ref(n)[1] for n in REFS}

    def crop(self, name, x0, y0, x1, y1):
        t = self.px[name]
        return [list(t[y][x0:x1]) for y in range(y0, y1)]


# ---------------------------------------------------------------------- swatches


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def transpose(px):
    return [list(r) for r in zip(*px)]


class Swatch:
    """A pattern to tile: pixels, the direction its boards/grain run ('u' across, 'v' up),
    and optional separate pixels for top/bottom faces and for end faces (across the grain)."""

    def __init__(self, side, grain="u", top=None, end=None, alpha=False, border=(0, 0, 0, 0),
                 top_border=(0, 0, 0, 0)):
        self.side = side
        self.grain = grain
        self.top = top
        self.end = end
        self.alpha = alpha
        # Edge rows/columns (top, bottom, left, right) kept at the part's edges: the hand-made
        # parts darken their ends and light their top row, so those rows stay at the ends and
        # only the inside repeats
        self.border = border
        self.top_border = top_border


def recolor(px, ramp):
    """The pattern of px in a new colour ramp: each pixel takes the ramp colour at its
    luminance rank, so seams and grain keep their place."""
    lums = sorted({lum(c) for row in px for c in row if c[3]})
    if len(lums) < 2:
        return px
    lo, hi = lums[0], lums[-1]
    out = []
    for row in px:
        r = []
        for c in row:
            if not c[3]:
                r.append(c)
                continue
            t = (lum(c) - lo) / (hi - lo)
            f = t * (len(ramp) - 1)
            i = min(int(f), len(ramp) - 2)
            k = f - i
            a, b = ramp[i], ramp[i + 1]
            r.append(tuple(int(a[j] + (b[j] - a[j]) * k) for j in range(3)) + (c[3],))
        out.append(r)
    return out


def ramp_from(px, n=5):
    cs = sorted((c for row in px for c in row if c[3]), key=lum)
    return [cs[int(i * (len(cs) - 1) / (n - 1))][:3] for i in range(n)]


def hue_shift(px, degrees, sat=1.0, val=1.0):
    out = []
    for row in px:
        r = []
        for c in row:
            h, s, v = colorsys.rgb_to_hsv(c[0] / 255, c[1] / 255, c[2] / 255)
            rr, gg, bb = colorsys.hsv_to_rgb((h + degrees / 360) % 1, min(1, s * sat), min(1, v * val))
            r.append((int(rr * 255), int(gg * 255), int(bb * 255), c[3]))
        out.append(r)
    return out


def swatches(R):
    c = R.crop
    wood = c("fishing_chair", 0, 0, 15, 14)  # seat top: light planks
    dark_side = c("fishing_chair", 25, 0, 29, 17)  # back legs: dark wood, grain up
    dark_end = c("fishing_chair", 25, 17, 27, 19)
    red_top = c("buoy", 0, 0, 12, 12)
    red_side = c("buoy", 22, 0, 34, 6)
    cream_top = c("buoy", 12, 0, 22, 10)
    cream_side = c("buoy", 30, 6, 40, 8)
    rope_side = c("anchor_statue", 35, 25, 38, 27)
    rope_top = c("anchor_statue", 5, 31, 8, 34)
    orange_ramp = [(140, 52, 16), (190, 80, 24), (226, 112, 36), (242, 144, 58), (252, 182, 98)]
    gold_ramp = [(122, 74, 18), (176, 118, 28), (222, 168, 44), (244, 206, 84), (255, 238, 150)]
    return {
        "wood": Swatch(wood, "u"),
        "dark": Swatch(dark_side, "v", top=dark_end, end=dark_end, border=(1, 1, 0, 0)),
        "dark_planks": Swatch(hue_shift(wood, -6, 1.15, 0.6), "u"),
        "blue": Swatch(c("fishing_chair", 15, 0, 25, 10), "u"),
        "red": Swatch(red_side, "u", top=red_top),
        "cream": Swatch(cream_side, "u", top=cream_top, border=(1, 1, 0, 0)),
        "orange": Swatch(recolor(red_side, orange_ramp), "u", top=recolor(red_top, orange_ramp)),
        "iron_dark": Swatch(c("dock_lamp", 0, 0, 8, 26), "v", top=c("dock_lamp", 8, 12, 14, 18),
                            border=(1, 1, 0, 0)),
        "iron": Swatch(c("anchor_statue", 0, 26, 5, 46), "v", top=c("anchor_statue", 25, 14, 35, 18)),
        "stone": Swatch(c("anchor_statue", 25, 0, 36, 8), "u", top=c("anchor_statue", 0, 0, 13, 13),
                        top_border=(1, 1, 1, 1)),
        "stone_light": Swatch(c("dock_lamp", 18, 21, 24, 23), "u", top=c("dock_lamp", 8, 0, 14, 6),
                              border=(1, 1, 0, 0)),
        "rope": Swatch(rope_side, "u", top=rope_top, end=rope_top),
        "gold": Swatch(recolor(cream_side, gold_ramp), "u", top=recolor(cream_top, gold_ramp)),
        # Exact faces of the hand-made lamp: its glass (frame + flame) and its flame
        "lamp_glass": c("dock_lamp", 14, 16, 18, 21),
        "lamp_core": c("dock_lamp", 22, 17, 25, 21),
        "lamp_iron_top": c("dock_lamp", 8, 12, 14, 18),
        "net_ramp": ramp_from(rope_side),
    }


# ---------------------------------------------------------------------- painting


def paint(sw, face, frm, to, pw, ph, axis=None):
    """Pixels of one face from a swatch, sampled in model coordinates."""
    size = [to[i] - frm[i] for i in range(3)]
    long_axis = axis
    if long_axis is None:
        long_axis = max(range(3), key=lambda i: size[i])
        if max(size) < 1.5 * sorted(size)[1]:
            long_axis = None
    h_axis, v_axis, n_axis = decorgen.AXES[face]
    src = sw.side
    grain = sw.grain
    border = sw.border
    if face in ("up", "down") and sw.top is not None and long_axis in (None, 1):
        src, grain, border = sw.top, "u", sw.top_border
    if long_axis == n_axis and sw.end is not None:
        src, grain, border = sw.end, "u", (0, 0, 0, 0)
        long_axis = None
    if long_axis is not None and long_axis != n_axis:
        along_v = long_axis == v_axis
        if (grain == "u") == along_v:
            src = transpose(src)  # turn the boards to run along the long side
            border = (border[2], border[3], border[0], border[1])
    sh, sw_ = len(src), len(src[0])
    bt, bb, bl, br = border
    pts = decorgen.face_points(face, frm, to, pw, ph)

    def pick(k, n, lo, hi, size, world):
        """Index into the swatch: edge rows at the face's edges, the inside repeating."""
        if lo + hi >= n or lo + hi >= size:
            return int(math.floor(world)) % size
        if k < lo:
            return k
        if k >= n - hi:
            return size - (n - k)
        inner = size - lo - hi
        return lo + (int(math.floor(world)) - lo) % inner

    out = []
    for j in range(ph):
        row = []
        for i in range(pw):
            p = pts[j][i]
            u = p[h_axis]
            v = 16 - p[v_axis] if face not in ("up", "down") else p[v_axis]
            c = src[pick(j, ph, bt, bb, sh, v)][pick(i, pw, bl, br, sw_, u)]
            if not sw.alpha and c[3] < 128:
                c = (c[0], c[1], c[2], 255)
            row.append(c)
        out.append(row)
    return out


def paint_net(ramp, pw, ph):
    out = []
    for j in range(ph):
        row = []
        for i in range(pw):
            on = i % 4 == 0 or j % 4 == 0
            knot = i % 4 == 0 and j % 4 == 0
            row.append(ramp[3 if knot else 2] + (255,) if on else CLEAR)
        out.append(row)
    return out


def fit(px, pw, ph):
    """An exact face picture stretched/cropped to the face's pixel size (nearest)."""
    h, w = len(px), len(px[0])
    return [[px[int(j * h / ph)][int(i * w / pw)] for i in range(pw)] for j in range(ph)]


# ---------------------------------------------------------------------- model


class Model:
    def __init__(self, name):
        self.name = name
        self.boxes = []

    def box(self, name, frm, to, mat, faces=None, rot=None, skip=(), axis=None):
        self.boxes.append({"name": name, "from": [float(v) for v in frm], "to": [float(v) for v in to],
                           "mat": mat, "faces": faces or {}, "rot": rot, "skip": set(skip), "axis": axis})

    def plane_z(self, name, x0, x1, y0, y1, z, mat):
        self.box(name, [x0, y0, z], [x1, y1, z], mat, skip=("east", "west", "up", "down"))

    def plane_x(self, name, x, y0, y1, z0, z1, mat):
        self.box(name, [x, y0, z0], [x, y1, z1], mat, skip=("north", "south", "up", "down"))

    def plane_y(self, name, x0, x1, y, z0, z1, mat):
        self.box(name, [x0, y, z0], [x1, y, z1], mat, skip=("north", "south", "east", "west"))


def exact(px):
    return ("exact", px)


# ---------------------------------------------------------------------- furniture


def net_wall(S, P):
    m = Model("net_wall")
    m.box("foot_l", [0, 0, 4], [3, 2, 12], S["dark_planks"])
    m.box("foot_r", [13, 0, 4], [16, 2, 12], S["dark_planks"])
    m.box("post_l", [0.5, 2, 7], [2.5, 18, 9], S["dark"])
    m.box("post_r", [13.5, 2, 7], [15.5, 18, 9], S["dark"])
    m.box("bar_top", [0, 18, 6.5], [16, 20, 9.5], S["wood"])
    m.box("bar_low", [2.5, 6, 7.5], [13.5, 7, 8.5], S["wood"])
    m.plane_z("net", 2.5, 13.5, 2, 18, 8, ("net", S["net_ramp"]))
    for i, x in enumerate((3.5, 7, 10.5)):
        m.box(f"float{i}", [x, 15, 7], [x + 2, 17, 9], S["orange"])
        m.box(f"sinker{i}", [x + 0.5, 2, 7.5], [x + 1.5, 3, 8.5], S["iron"])
    return m


def lighthouse_model(S, P):
    m = Model("lighthouse_model")
    m.box("base", [2, 0, 2], [14, 2, 14], S["stone"])
    m.box("tower1", [3, 2, 3], [13, 7, 13], S["red"])
    m.box("tower2", [4, 7, 4], [12, 12, 12], S["cream"])
    m.box("tower3", [5, 12, 5], [11, 17, 11], S["red"])
    m.box("door", [6, 2, 13], [10, 6, 13.5], S["dark_planks"])
    m.box("window", [7, 13, 11], [9, 15, 11.5], S["iron_dark"],
          faces={"south": exact(fit(S["lamp_glass"], 2, 2))})
    m.box("gallery", [3, 17, 3], [13, 18, 13], S["iron_dark"])
    for i, (x, z) in enumerate(((3, 3), (12, 3), (3, 12), (12, 12))):
        m.box(f"rail_post{i}", [x, 18, z], [x + 1, 20, z + 1], S["iron_dark"])
    m.box("rail_n", [4, 19, 3.25], [12, 20, 3.75], S["iron_dark"])
    m.box("rail_s", [4, 19, 12.25], [12, 20, 12.75], S["iron_dark"])
    m.box("rail_w", [3.25, 19, 4], [3.75, 20, 12], S["iron_dark"])
    m.box("rail_e", [12.25, 19, 4], [12.75, 20, 12], S["iron_dark"])
    glass = exact(S["lamp_glass"])
    m.box("lantern", [6, 18, 6], [10, 23, 10], None,
          faces={"north": glass, "south": glass, "east": glass, "west": glass})
    core = exact(S["lamp_core"])
    m.box("lamp", [6.5, 18, 6.5], [9.5, 22, 9.5], None,
          faces={"north": core, "south": core, "east": core, "west": core}, skip=("up", "down"))
    m.box("roof", [5, 23, 5], [11, 24, 11], S["red"])
    m.box("roof_top", [6, 24, 6], [10, 25, 10], S["red"])
    m.box("finial", [7.5, 25, 7.5], [8.5, 27, 8.5], S["iron_dark"])
    return m


def barrel_table(S, P):
    m = Model("barrel_table")
    m.box("barrel", [3, 0, 3], [13, 13, 13], S["wood"], axis=1)
    m.box("hoop_low", [2.5, 2, 2.5], [13.5, 3, 13.5], S["iron_dark"])
    m.box("hoop_high", [2.5, 10, 2.5], [13.5, 11, 13.5], S["iron_dark"])
    m.box("cleat_l", [2, 12, 1], [4, 13, 15], S["dark"])
    m.box("cleat_r", [12, 12, 1], [14, 13, 15], S["dark"])
    m.box("top", [0, 13, 0], [16, 15, 16], S["wood"], axis=0)
    cod = exact(P.px("item/cod"))
    m.box("cod", [3, 15.05, 3], [13, 15.05, 13], None, faces={"up": cod, "down": cod},
          skip=("north", "south", "east", "west"))
    return m


def crate_stack(S, P):
    m = Model("crate_stack")
    m.box("crate", [2, 0, 2], [14, 8, 14], S["wood"], axis=0)
    for x, z in ((1, 1), (13, 1), (1, 13), (13, 13)):
        m.box(f"corner{x}_{z}", [x, 0, z], [x + 2, 9, z + 2], S["dark"])
    m.box("band", [1.5, 3, 1.5], [14.5, 4, 14.5], S["iron_dark"])
    m.box("box_floor", [3, 8, 3], [13, 9, 13], S["dark_planks"])
    m.box("wall_n", [3, 9, 3], [13, 13, 4], S["dark_planks"], axis=0)
    m.box("wall_s", [3, 9, 12], [13, 13, 13], S["dark_planks"], axis=0)
    m.box("wall_w", [3, 9, 4], [4, 13, 12], S["dark_planks"], axis=2)
    m.box("wall_e", [12, 9, 4], [13, 13, 12], S["dark_planks"], axis=2)
    cod = exact(P.px("item/cod"))
    m.box("fish_a", [4, 10.5, 4], [12, 10.5, 12], None, faces={"up": cod, "down": cod},
          skip=("north", "south", "east", "west"))
    salmon = exact(boatgen.rot(P.px("item/salmon")))
    m.box("fish_b", [4, 11, 4], [12, 11, 12], None, faces={"up": salmon, "down": salmon},
          skip=("north", "south", "east", "west"))
    return m


def octagon(m, name, cx, cy, z0, z1, apothem, t, side, mats, band=0.25):
    """Octagonal ring in the x/y plane, built like the hand-made ship wheel's rim: straight
    pieces of length `side` on the four sides and the same pieces turned 45 degrees on the
    corners. The corner pieces stand `band` proud at the front and back (bands round the ring),
    so no two faces share a plane."""
    r = apothem - t / 2
    d = r * math.cos(math.radians(45))
    e = 0
    pieces = [
        ("top", [cx - side / 2, cy + r - t / 2, z0 + e], [cx + side / 2, cy + r + t / 2, z1 - e], None),
        ("right", [cx + r - t / 2, cy - side / 2, z0 + e], [cx + r + t / 2, cy + side / 2, z1 - e], None),
        ("bottom", [cx - side / 2, cy - r - t / 2, z0 + e], [cx + side / 2, cy - r + t / 2, z1 - e], None),
        ("left", [cx - r - t / 2, cy - side / 2, z0 + e], [cx - r + t / 2, cy + side / 2, z1 - e], None),
    ]
    for i, (sx, sy, angle) in enumerate(((1, 1, -45), (1, -1, 45), (-1, -1, -45), (-1, 1, 45))):
        x, y = cx + sx * d, cy + sy * d
        pieces.append((f"corner{i}", [x - side / 2, y - t / 2, z0 - band], [x + side / 2, y + t / 2, z1 + band],
                       ("z", angle, [x, y, (z0 + z1) / 2])))
    for i, (part, frm, to, rot) in enumerate(pieces):
        mat = mats[0] if i < 4 else mats[1]
        m.box(f"{name}_{part}", [round(v, 4) for v in frm], [round(v, 4) for v in to], mat, rot=rot,
              axis=1 if part in ("left", "right") else 0)


def life_ring_stand(S, P):
    m = Model("life_ring_stand")
    # Stand like the ship wheel's: a flat foot and a 2 x 2 post
    m.box("foot", [4, 0, 5], [12, 2, 11], S["dark_planks"])
    m.box("post", [7, 2, 7], [9, 21, 9], S["dark"])
    m.box("cap", [6.5, 21, 6.5], [9.5, 22, 9.5], S["iron_dark"])
    # Red ring with cream bands on the corners, hanging on a peg under its top
    octagon(m, "ring", 8, 12, 9, 11, 6, 2, 5, [S["red"], S["cream"]])
    m.box("peg", [7.5, 15, 9], [8.5, 16, 12], S["iron_dark"])
    return m


def mooring_post(S, P):
    m = Model("mooring_post")
    m.box("post", [4, 0, 4], [12, 13, 12], S["dark"], axis=1)
    m.box("cap", [3, 13, 3], [13, 15, 13], S["iron_dark"])
    m.box("rope_1", [3, 5, 3], [13, 7, 13], S["rope"])
    m.box("rope_2", [3, 8, 3], [13, 10, 13], S["rope"])
    m.box("rope_end", [7, 0, 13], [9, 2, 16], S["rope"])
    return m


def rope_coil(S, P):
    m = Model("rope_coil")
    r = S["rope"]
    for i, (a, b, y0, y1) in enumerate(((1, 15, 0, 2), (3, 13, 2, 4), (5, 11, 4, 6))):
        m.box(f"turn{i}_n", [a, y0, a], [b, y1, a + 2], r, axis=0)
        m.box(f"turn{i}_s", [a, y0, b - 2], [b, y1, b], r, axis=0)
        m.box(f"turn{i}_w", [a, y0, a + 2], [a + 2, y1, b - 2], r, axis=2)
        m.box(f"turn{i}_e", [b - 2, y0, a + 2], [b, y1, b - 2], r, axis=2)
    m.box("end", [15, 0, 6], [16, 2, 8], r)
    return m


def dock_bench(S, P):
    m = Model("dock_bench")
    s = S["iron_dark"]
    for x in (0.5, 13.5):
        m.box(f"leg_f{x}", [x, 0, 10], [x + 2, 7, 12], s)
        m.box(f"leg_b{x}", [x, 0, 4], [x + 2, 7, 6], s)
        m.box(f"frame{x}", [x, 6, 6], [x + 2, 7, 10], s)
        m.box(f"back_post{x}", [x, 7, 3], [x + 2, 15, 5], s)
    m.box("arm_l", [0, 10, 5], [3, 11, 12], S["wood"])
    m.box("arm_r", [13, 10, 5], [16, 11, 12], S["wood"])
    for i, z in enumerate((4.5, 7, 9.5)):
        m.box(f"seat{i}", [0, 7, z], [16, 8, z + 2], S["wood"])
    for i, y in enumerate((8.5, 11, 13.5)):
        m.box(f"back{i}", [0, y, 2.5], [16, y + 2, 3.5], S["wood"])
    return m


def oar_rack(S, P):
    m = Model("oar_rack")
    m.box("post_l", [1, 0, 7], [3, 20, 9], S["dark"])
    m.box("post_r", [13, 0, 7], [15, 20, 9], S["dark"])
    m.box("rail_low", [3, 5, 7.5], [13, 6, 8.5], S["wood"])
    m.box("rail_high", [3, 17, 7.5], [13, 18, 8.5], S["wood"])
    for i, x in enumerate((5, 10)):
        m.box(f"shaft{i}", [x, 7, 9], [x + 1, 24, 10], S["wood"])
        m.box(f"grip{i}", [x, 24, 9], [x + 1, 26, 10], S["dark"])
        m.box(f"blade{i}", [x - 1.5, 0, 9], [x + 2.5, 7, 10], S["wood"], axis=1)
    return m


def lobster_trap(S, P):
    m = Model("lobster_trap")
    w = S["wood"]
    m.box("floor", [3, 0, 3], [13, 1, 13], S["dark_planks"])
    for x, z in ((2, 3), (13, 3), (2, 12), (13, 12)):
        m.box(f"post{x}_{z}", [x, 0, z], [x + 1, 8, z + 1], S["dark"])
    m.box("rail_n", [3, 7, 3], [13, 8, 4], w)
    m.box("rail_s", [3, 7, 12], [13, 8, 13], w)
    m.box("rail_w", [2, 7, 4], [3, 8, 12], w)
    m.box("rail_e", [13, 7, 4], [14, 8, 12], w)
    n = ("net", S["net_ramp"])
    m.plane_z("net_n", 3, 13, 1, 7, 3.5, n)
    m.plane_z("net_s", 3, 13, 1, 7, 12.5, n)
    m.plane_x("net_w", 2.5, 1, 7, 4, 12, n)
    m.plane_x("net_e", 13.5, 1, 7, 4, 12, n)
    m.plane_y("net_top", 3, 13, 7.5, 4, 12, n)
    # Funnel mouth on the front: a rope frame round the opening
    r = S["rope"]
    m.box("mouth_bottom", [5, 1, 13], [11, 2, 14], r)
    m.box("mouth_top", [5, 6, 13], [11, 7, 14], r)
    m.box("mouth_left", [5, 2, 13], [6, 6, 14], r)
    m.box("mouth_right", [10, 2, 13], [11, 6, 14], r)
    m.box("float", [7, 8, 7], [9, 10, 9], S["orange"])
    return m


def ship_wheel(S, P):
    """The hand-made ship wheel's own parts (ref/ship_wheel.bbmodel) painted in this style."""
    with open(os.path.join(REF, "ship_wheel.bbmodel"), encoding="utf-8") as fh:
        bb = json.load(fh)
    mats = {"foot": S["dark_planks"], "post": S["dark"], "hub": S["iron_dark"], "rim": S["wood"],
            "spoke": S["wood"]}
    m = Model("ship_wheel")
    for el in bb["elements"]:
        mat = next(v for k, v in mats.items() if el["name"].startswith(k))
        rot = el.get("rotation") or [0, 0, 0]
        r = None
        if any(rot):
            i = [k for k in range(3) if rot[k]][0]
            r = ("xyz"[i], rot[i], el["origin"])
        m.box(el["name"], el["from"], el["to"], mat, rot=r)
    return m


# every piece but the treasure chest is made by decorhand.py now
BUILT = []


# ---------------------------------------------------------------------- output


def write_pack(out, name, model, png):
    for d in ("textures/item/decor", "models/item/decor", "items/decor"):
        os.makedirs(os.path.join(out, d), exist_ok=True)
    with open(os.path.join(out, f"textures/item/decor/{name}.png"), "wb") as fh:
        fh.write(png)
    with open(os.path.join(out, f"models/item/decor/{name}.json"), "w", newline="\n") as fh:
        json.dump(model, fh, separators=(",", ":"))
    with open(os.path.join(out, f"items/decor/{name}.json"), "w", newline="\n") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": f"harbor:item/decor/{name}"}}, fh, indent=2)
        fh.write("\n")


def check_range(name, e):
    for v in e["from"] + e["to"]:
        if v < -16 or v > 32:
            raise ValueError(f"{name}/{e['name']} out of range")


def build(m):
    """Paints and packs a built piece: (item model json, png bytes, texture size, elements)."""
    atlas = shipgen.Atlas(64)
    els = []
    for b in m.boxes:
        dims = decorgen.face_dims(b["from"], b["to"])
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
                pix = src[1]  # drawn at its own resolution over the face
            elif isinstance(src, tuple) and src[0] == "net":
                pix = paint_net(src[1], pw, ph)
            else:
                pix = paint(src, face, b["from"], b["to"], pw, ph, b["axis"])
            faces[face] = atlas.place(repr(pix), pix)
        if faces:
            els.append((b, faces))
    H, png = atlas.png()
    W = atlas.w
    tex = f"harbor:item/decor/{m.name}"
    elements = []
    for b, faces in els:
        fj = {face: {"uv": [round(x * 16 / W, 4), round(y * 16 / H, 4), round((x + w) * 16 / W, 4),
                            round((y + h) * 16 / H, 4)], "texture": "#0"}
              for face, (x, y, w, h) in faces.items()}
        e = {"name": b["name"], "from": [round(v, 4) for v in b["from"]], "to": [round(v, 4) for v in b["to"]],
             "faces": fj}
        check_range(m.name, e)
        if b["rot"]:
            axis, angle, origin = b["rot"]
            e["rotation"] = {"angle": angle, "axis": axis, "origin": [round(v, 4) for v in origin]}
        elements.append(e)
    model = {"texture_size": [W, H], "textures": {"0": tex, "particle": tex}, "elements": elements,
             "display": decorgen.display(m)}
    return model, png, (W, H)


def hand_made(name):
    """A hand-made reference piece as an item model, as drawn (texture and faces kept)."""
    with open(os.path.join(REF, name + ".bbmodel"), encoding="utf-8") as fh:
        bb = json.load(fh)
    res = bb["resolution"]
    W, H = res["width"], res["height"]
    tex = f"harbor:item/decor/{name}"
    elements = []
    boxes = []
    for el in bb["elements"]:
        if el.get("type", "cube") != "cube" or el.get("visibility") is False:
            continue
        # The same part twice (a copy left at another place while editing) keeps the copy whose
        # faces are mapped whole pixels
        frac = any(abs(u - round(u)) > 1e-6 for f in el["faces"].values() for u in f["uv"])
        fj = {}
        for face, f in el["faces"].items():
            if f.get("texture") is None:
                continue
            u0, v0, u1, v1 = f["uv"]
            if u0 == u1 or v0 == v1:
                continue
            d = {"uv": [round(u0 * 16 / W, 4), round(v0 * 16 / H, 4), round(u1 * 16 / W, 4),
                        round(v1 * 16 / H, 4)], "texture": "#0"}
            if f.get("rotation"):
                d["rotation"] = f["rotation"]
            fj[face] = d
        e = {"name": el["name"], "from": el["from"], "to": el["to"], "faces": fj}
        rot = el.get("rotation") or [0, 0, 0]
        if any(rot):
            axis = "xyz"[[i for i in range(3) if rot[i]][0]]
            e["rotation"] = {"angle": rot["xyz".index(axis)], "axis": axis, "origin": el["origin"]}
        check_range(name, e)
        boxes.append((frac, e))
    # Drop the fractional duplicates of names that also have a whole-pixel copy
    whole = {e["name"] for frac, e in boxes if not frac}
    for frac, e in boxes:
        if frac and e["name"] in whole and sum(1 for _, x in boxes if x["name"] == e["name"]) > 1:
            continue
        elements.append(e)
    m = Model(name)
    m.boxes = [{"to": e["to"]} for e in elements]
    model = {"texture_size": [W, H], "textures": {"0": tex, "particle": tex}, "elements": elements,
             "display": decorgen.display(m)}
    png = base64.b64decode(bb["textures"][0]["source"].split(",", 1)[1])
    return model, png


def bbmodel(name, model, png, size):
    """A Blockbench project of a built piece (java_block), for editing by hand."""
    W, H = size
    elements = []
    for e in model["elements"]:
        faces = {}
        for face in ("north", "east", "south", "west", "up", "down"):
            f = e["faces"].get(face)
            if f is None:
                faces[face] = {"uv": [0, 0, 0, 0], "texture": None}
            else:
                u0, v0, u1, v1 = f["uv"]
                faces[face] = {"uv": [u0 * W / 16, v0 * H / 16, u1 * W / 16, v1 * H / 16], "texture": 0}
        rot = [0, 0, 0]
        origin = [8, 8, 8]
        if "rotation" in e:
            rot["xyz".index(e["rotation"]["axis"])] = e["rotation"]["angle"]
            origin = e["rotation"]["origin"]
        elements.append({"name": e["name"], "box_uv": False, "rescale": False, "locked": False,
                         "render_order": "default", "allow_mirror_modeling": True, "from": e["from"],
                         "to": e["to"], "autouv": 0, "color": 0, "origin": origin, "rotation": rot,
                         "faces": faces, "type": "cube", "uuid": str(uuid.uuid4())})
    tex = {"path": "", "name": f"{name}.png", "folder": "", "namespace": "", "id": "0", "width": W,
           "height": H, "uv_width": W, "uv_height": H, "particle": False, "use_as_default": False,
           "layers_enabled": False, "render_mode": "default", "render_sides": "auto", "frame_time": 1,
           "frame_order_type": "loop", "frame_order": "", "frame_interpolate": False, "visible": True,
           "internal": True, "saved": True, "uuid": str(uuid.uuid4()),
           "source": "data:image/png;base64," + base64.b64encode(png).decode()}
    return {"meta": {"format_version": "4.10", "model_format": "java_block", "box_uv": False},
            "name": name, "parent": "", "ambientocclusion": True, "front_gui_light": False,
            "visible_box": [1, 1, 0], "variable_placeholders": "", "variable_placeholder_buttons": [],
            "unhandled_root_fields": {}, "resolution": {"width": W, "height": H}, "elements": elements,
            "outliner": [e["uuid"] for e in elements], "textures": [tex], "display": model["display"]}


if __name__ == "__main__":
    P = decorgen.Mats(boatgen.Pack(sys.argv[1]))
    out = sys.argv[2]
    bb_out = sys.argv[3] if len(sys.argv) > 3 else None
    S = swatches(Refs())
    info = {}
    for name in HAND_MADE:
        model, png = hand_made(name)
        write_pack(out, name, model, png)
        info[name] = len(model["elements"])
    for make in BUILT:
        m = make(S, P)
        model, png, size = build(m)
        write_pack(out, m.name, model, png)
        info[m.name] = len(model["elements"])
        if bb_out:
            os.makedirs(bb_out, exist_ok=True)
            with open(os.path.join(bb_out, m.name + ".bbmodel"), "w", encoding="utf-8") as fh:
                json.dump(bbmodel(m.name, model, png, size), fh, ensure_ascii=False)
    print(json.dumps(info))
