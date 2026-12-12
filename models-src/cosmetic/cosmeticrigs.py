"""Shop cosmetic rigs (content/rigs/shop.yml): pet seagull and sea otter, and the pirate sail boat
decoration.

Same rules as the fish (models-src/fish/fishnew.py, fishstyle): a few big boxes, wings, tail,
sail and flag as zero-thickness cut-out planes, 1 texture pixel per model unit, sizes on the
0.5 grid, hue-shifted ramps (fishstyle.ramp), hand-laid blotches in world space
(fishstyle.blotch), pure black only for the eyes.

Each part model has its bone pivot at (8, 8, 8) (part offset applied by the rig), its parts
scaled by the bone's part scale in shop.yml:
- seagull: body (bone origin = body centre), wing (one model, the right wing is the same model
  mirrored by scale [-1, 1, 1]; its root sits 0.1 block inside the model, matching offset 0.1)
- otter: body (bone pivot = body centre, 0.25 blocks above the ground at rig scale 1), head
  (pivot at the neck), tail (pivot at its root), arm (front leg, pivot at the shoulder) and leg
  (hind leg with its webbed foot, pivot at the hip). Arm and leg are centred on their pivot in x,
  so the left and right bones share one model. Walking pose on four short legs, head toward -z;
  the rig turns it on its back to swim.
- pirate_sail: mast (scale 2, base at the pivot), sail (scale 1, the yard at the pivot, the
  sail hanging below it, on the bow side of the mast)

Usage: python3 cosmeticrigs.py <pack assets/harbor dir>...
Writes items/rig/<kind>/<id>/<part>.json, models/item/rig/<kind>/<id>/<part>.json and
textures/item/rig/<kind>/<id>.png.
"""
import json
import math
import os
import struct
import sys
import zlib

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "fish", "style"))
from fishstyle import blotch, ramp  # noqa: E402

FACES = ("north", "south", "east", "west", "up", "down")
EYE = (12, 12, 16)

WHITE = ramp((228, 230, 226))
MANTLE = ramp((138, 152, 170))
SLATE = ramp((62, 68, 84))
BEAK = ramp((238, 186, 48))
BEAK_SPOT = (204, 64, 44)
FEET = ramp((232, 138, 64))

WOOD = ramp((122, 84, 48))
DARK_WOOD = ramp((74, 50, 32))
CANVAS = ramp((58, 56, 66))
BONE = ramp((230, 222, 196))
ROPE = ramp((176, 150, 104))
BRASS = ramp((176, 140, 64))


def world(e, face, u, v, w, h):
    """Model-space centre (a, b) of pixel (u, v) on a face (fishnew.world)."""
    f, t = e["from"], e["to"]

    def at(lo, hi, i, n, rev=False):
        x = lo + (i + 0.5) * (hi - lo) / n
        return hi - (x - lo) if rev else x

    if face in ("up", "down"):
        return at(f[0], t[0], u, w), at(f[2], t[2], v, h, face == "down")
    if face in ("east", "west"):
        return at(f[2], t[2], u, w, face == "east"), at(f[1], t[1], v, h, True)
    return at(f[0], t[0], u, w, face == "north"), at(f[1], t[1], v, h, True)


def shaded(tones, face, a, b, top_row=False):
    """fishstyle shading: tops a step lighter, bottoms darker, blotches in world space."""
    bias = 1 if face == "up" or top_row else (-1 if face == "down" else 0)
    return tones[max(0, min(3, 1 + bias + blotch(math.floor(a), math.floor(b))))]


# ---------------------------------------------------------------- Seagull

def gull_body(e, face, u, v, w, h):
    a, b = world(e, face, u, v, w, h)
    name = e["name"]
    if name == "beak":
        # Yellow beak, the red spot of a herring gull on the lower tip
        if face in ("east", "west") and v == h - 1 and u == (0 if face == "west" else w - 1):
            return BEAK_SPOT
        return BEAK[2 if face == "up" else 1]
    if name.startswith("foot"):
        return FEET[1]
    if name == "head" and face in ("east", "west"):
        # Eye: one black pixel high on each side, a pale ring under it
        if math.floor(b) == 10 and math.floor(a) == 4:
            return EYE
    if face == "up" and name == "body":
        return shaded(MANTLE, face, a, b)  # grey mantle on the back
    if face in ("east", "west") and name == "body" and v == 0:
        return MANTLE[2]
    return shaded(WHITE, face, a, b, v == 0 and face not in ("up", "down"))


def gull_tail(e, face, x, z):
    # Fan with a rounded end, white with a slate band near the tip
    s = (z - e["from"][2]) / (e["to"][2] - e["from"][2])
    half = 1.5 + 0.6 * s
    if abs(x - 8) > half or (s > 0.8 and abs(x - 8) > half * (1 - (s - 0.8) * 2.5)):
        return None
    if 0.55 < s < 0.8:
        return SLATE[2]
    return WHITE[2 if face == "up" else 1]


WING_ROOT, WING_TIP = 5.5, 14.5


def wing_shape(x, z):
    """Swept gull wing: chord narrows and sweeps back toward the tip (s = 0 root .. 1 tip)."""
    s = (x - WING_ROOT) / (WING_TIP - WING_ROOT)
    if s < 0 or s > 1:
        return None
    front = 6.0 + 3.5 * s ** 1.5
    back = 11.0 - 0.8 * s - 6.0 * max(0.0, s - 0.85)
    return s if front <= z <= back else None


def gull_wing(e, face, x, z):
    s = wing_shape(x, z)
    if s is None:
        return None
    trailing = wing_shape(x, z + 1) is None
    if face == "down":
        return SLATE[1] if s > 0.82 else WHITE[1 if trailing else 2]
    if s > 0.82:
        # Black-ish wing tip with one white mirror spot
        return WHITE[3] if (math.floor(x), math.floor(z)) == (13, 9) else SLATE[1]
    if trailing:
        return WHITE[2]
    return shaded(MANTLE, "up", x, z)


def seagull():
    body = [
        box("body", [6.5, 6.5, 6], [9.5, 9.5, 11], gull_body),
        box("head", [6.75, 8.5, 3.5], [9.25, 11, 6], gull_body),
        box("beak", [7.5, 9.5, 2], [8.5, 10, 3.5], gull_body),
        box("foot_l", [8.5, 6, 9.5], [9, 6.5, 10.5], gull_body),
        box("foot_r", [7, 6, 9.5], [7.5, 6.5, 10.5], gull_body),
        plane("tail", [6, 8.5, 11], [10, 8.5, 13.5], gull_tail),
    ]
    wing = [plane("wing", [WING_ROOT, 8, 6], [WING_TIP, 8, 11], gull_wing)]
    return "pet/seagull", {"body": body, "wing": wing}


# ---------------------------------------------------------------- Sea otter
#
# Built in "otter space" (model units, origin on the ground under the body centre, head toward
# -z) and moved into each bone's model so that its pivot lands on (8, 8, 8).

# Hand-set ramps (dark, base, light, highlight): fishstyle.ramp turns these browns olive
FUR = [(64, 40, 32), (96, 64, 44), (124, 86, 56), (150, 110, 72)]        # chocolate body
FACE = [(176, 142, 108), (204, 174, 134), (226, 202, 162), (240, 222, 186)]  # pale tan head
MUZZLE = [(214, 194, 160), (236, 220, 188), (248, 238, 214), (255, 248, 230)]
PAW = [(46, 30, 26), (62, 42, 32), (84, 60, 44), (104, 78, 58)]          # paws, ears, nose

OTTER_PIVOTS = {
    "body": (0, 4, 0),
    "head": (0, 5, -4),
    "tail": (0, 4.5, 4),
    "arm": (1.5, 2.5, -2.5),
    "leg": (1.5, 2.5, 2),
}


def otter_box(bone, name, f, t, paint):
    px, py, pz = OTTER_PIVOTS[bone]
    return box(name, [f[0] - px + 8, f[1] - py + 8, f[2] - pz + 8],
               [t[0] - px + 8, t[1] - py + 8, t[2] - pz + 8], paint)


def otter_fur(e, face, u, v, w, h):
    a, b = world(e, face, u, v, w, h)
    if face == "down":
        return FUR[0]
    if face == "north" and e["name"] == "body":
        return FACE[0]  # chest under the chin: the pale head fades into the brown fur
    return shaded(FUR, face, a, b, v == 0 and face not in ("up", "down"))


def otter_head(e, face, u, v, w, h):
    a, b = world(e, face, u, v, w, h)
    if face == "north":
        if v == 1 and u in (1, w - 2):
            return EYE  # two black eyes, one pixel apart over the muzzle
        return FACE[2 if v == 0 else 1]
    if face == "up":
        return FACE[2] if v < h - 1 else FUR[2]  # back of the crown turns brown
    if face == "south":
        return FUR[2]
    if face == "down":
        return FACE[0]
    # Sides: pale cheeks, the back column brown like the neck
    if a > e["to"][2] - 1:
        return FUR[2]
    return FACE[0] if v == h - 1 else FACE[2 if v == 0 else 1]


def otter_muzzle(e, face, u, v, w, h):
    if face == "north" and v == h - 1 and u == w // 2:
        return MUZZLE[0]  # mouth
    if face == "down":
        return MUZZLE[0]
    return MUZZLE[2 if face == "up" or v == 0 else 1]


def otter_dark(e, face, u, v, w, h):
    return PAW[0 if face == "down" else 2 if face == "up" else 1]


def otter_limb(e, face, u, v, w, h):
    if face == "down" or (face not in ("up",) and v == h - 1):
        return PAW[1]  # dark paw at the bottom
    return FUR[1 if face != "up" else 2]


def otter_tail(e, face, u, v, w, h):
    if e["name"] == "tail_tip":
        return FUR[0] if face == "down" else FUR[1]
    a, b = world(e, face, u, v, w, h)
    if face == "down":
        return FUR[0]
    return shaded(FUR, face, a, b, v == 0 and face != "up")


def otter():
    body = [otter_box("body", "body", [-3, 2, -4], [3, 6, 4], otter_fur)]
    head = [
        otter_box("head", "head", [-2.5, 4, -7.5], [2.5, 8, -3.5], otter_head),
        otter_box("head", "muzzle", [-1.5, 4, -8.5], [1.5, 6, -7.5], otter_muzzle),
        otter_box("head", "nose", [-0.5, 5, -9], [0.5, 6, -8.5], otter_dark),
        otter_box("head", "ear_l", [1.5, 7.5, -6], [2.5, 8.5, -5], otter_dark),
        otter_box("head", "ear_r", [-2.5, 7.5, -6], [-1.5, 8.5, -5], otter_dark),
    ]
    tail = [
        otter_box("tail", "tail", [-1.5, 3, 3.5], [1.5, 5, 7.5], otter_tail),
        otter_box("tail", "tail_tip", [-1, 3.5, 7.5], [1, 4.5, 9.5], otter_tail),
    ]
    arm = [otter_box("arm", "arm", [0.5, 0, -3.5], [2.5, 3, -1.5], otter_limb)]
    leg = [
        otter_box("leg", "leg", [0.5, 0, 1], [2.5, 3, 3], otter_limb),
        otter_box("leg", "foot", [0.5, 0, 3], [2.5, 1, 4], otter_dark),
    ]
    return "pet/otter", {"body": body, "head": head, "tail": tail, "arm": arm, "leg": leg}


# ---------------------------------------------------------------- Pirate sail

def wood_paint(tones):
    def paint(e, face, u, v, w, h):
        a, b = world(e, face, u, v, w, h)
        if face in ("up", "down"):
            ring = min(u, v, w - 1 - u, h - 1 - v)
            return tones[2 if ring % 2 == 0 else 1]
        # Grain streaks by rule along the length
        return tones[1 if (u + math.floor(b) // 3) % 3 == 0 else 2]
    return paint


def band_paint(tones):
    def paint(e, face, u, v, w, h):
        return tones[3 if v == 0 else 1]
    return paint


# Skull and crossbones, 9 x 9 pixels, drawn by hand ('#' bone, 'o' eye socket)
JOLLY = [
    "#.......#",
    ".#.###.#.",
    "..#####..",
    "..#o#o#..",
    "..#####..",
    "...#.#...",
    "..#...#..",
    ".#.....#.",
    "#.......#",
]


def sail_paint(e, face, x, y):
    # Charcoal canvas: vertical cloth panels with darker seams, patched hem, jolly roger centred
    x0, x1 = e["from"][0], e["to"][0]
    y0, y1 = e["from"][1], e["to"][1]
    col, row = math.floor(x - x0), math.floor(y1 - y)
    w, h = round(x1 - x0), round(y1 - y0)
    # Ragged bottom edge: every third column a pixel shorter
    if row == h - 1 and col % 3 == 1:
        return None
    jx, jy = col - (w - 9) // 2, row - (h - 9) // 2 - 1
    if 0 <= jx < 9 and 0 <= jy < 9 and JOLLY[jy][jx] != ".":
        if JOLLY[jy][jx] == "o":
            return CANVAS[0]
        return BONE[2 if face == "north" else 1]
    if col % 5 == 4:
        return CANVAS[0]
    if row == 0:
        return CANVAS[2]
    return CANVAS[1 + (1 if blotch(col, row) > 0 else 0)]


def flag_paint(e, face, z, y):
    # Small black pennant with a bone-white cross, swallow-tailed end
    z0, z1 = e["from"][2], e["to"][2]
    y0, y1 = e["from"][1], e["to"][1]
    col, row = math.floor(z - z0), math.floor(y1 - y)
    w, h = round(z1 - z0), round(y1 - y0)
    if col == w - 1 and row == h // 2:
        return None
    if (col == 2 and 0 < row < h - 1) or (row == h // 2 and 0 < col < 4):
        return BONE[2]
    return CANVAS[0 if col == 0 else 1]


def pirate_sail():
    mast = [
        box("mast", [7.5, 8, 7.5], [8.5, 27.5, 8.5], wood_paint(WOOD)),
        box("step", [7, 8, 7], [9, 9, 9], wood_paint(DARK_WOOD)),
        box("band_1", [7.25, 14, 7.25], [8.75, 14.5, 8.75], band_paint(BRASS)),
        box("band_2", [7.25, 22, 7.25], [8.75, 22.5, 8.75], band_paint(BRASS)),
        box("truck", [7.25, 27.5, 7.25], [8.75, 28, 8.75], band_paint(DARK_WOOD)),
        # Pennant streaming aft from the masthead (plane in the y-z plane)
        xplane("flag", [8, 25, 8.5], [8, 27.5, 13.5], flag_paint),
    ]
    sail = [
        box("yard", [-3, 8, 5.5], [19, 9, 6.5], wood_paint(DARK_WOOD)),
        zplane("sail", [-2, -4, 6], [18, 8, 6], sail_paint),
        box("sling", [7.5, 8, 6.5], [8.5, 9, 8], band_paint(ROPE)),
    ]
    return "boat/pirate_sail", {"mast": mast, "sail": sail}


# ---------------------------------------------------------------- Parts and output

def box(name, f, t, paint, rot=None):
    return {"name": name, "from": f, "to": t, "kind": "box", "paint": paint, "rot": rot}


def plane(name, f, t, paint):
    """Horizontal plane (y thickness 0): up and down faces, paint(e, face, x, z)."""
    return {"name": name, "from": f, "to": t, "kind": "y", "paint": paint, "rot": None}


def zplane(name, f, t, paint):
    """Plane facing north/south (z thickness 0): paint(e, face, x, y)."""
    return {"name": name, "from": f, "to": t, "kind": "z", "paint": paint, "rot": None}


def xplane(name, f, t, paint):
    """Plane facing east/west (x thickness 0): paint(e, face, z, y)."""
    return {"name": name, "from": f, "to": t, "kind": "x", "paint": paint, "rot": None}


PLANE_FACES = {"y": ("up", "down"), "z": ("north", "south"), "x": ("east", "west")}


def face_dims(p, face):
    dx, dy, dz = (p["to"][i] - p["from"][i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]


def picture(p, face):
    w, h = (max(1, math.ceil(x - 1e-9)) for x in face_dims(p, face))
    if p["kind"] == "box":
        return [[p["paint"](p, face, u, v, w, h) for u in range(w)] for v in range(h)]
    return [[p["paint"](p, face, *world(p, face, u, v, w, h)) for u in range(w)] for v in range(h)]


def png_bytes(w, h, rows):
    raw = b"".join(b"\0" + b"".join(bytes(c) for c in row) for row in rows)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def build(rig, groups, packs, tex_w=64):
    pics = []
    for gname, parts in groups.items():
        for i, p in enumerate(parts):
            size = [p["to"][k] - p["from"][k] for k in range(3)]
            flat = p["kind"] != "box"
            assert all(abs(s * 2 - round(s * 2)) < 1e-9 and (s >= 0.5 or (flat and s == 0))
                       for s in size), (rig, p["name"], size)
            for v in p["from"] + p["to"]:
                assert -16 <= v <= 32, (rig, p["name"], v)
            for face in (FACES if p["kind"] == "box" else PLANE_FACES[p["kind"]]):
                pics.append(((gname, i, face), picture(p, face)))
    pics.sort(key=lambda t: (-len(t[1]), -len(t[1][0])))
    x = y = shelf = 0
    rects = {}
    for key, pic in pics:
        h, w = len(pic), len(pic[0])
        if x + w > tex_w:
            x, y, shelf = 0, y + shelf, 0
        rects[key] = (x, y, w, h, pic)
        x += w
        shelf = max(shelf, h)
    th = 16
    while th < y + shelf:
        th *= 2
    canvas = [[(0, 0, 0, 0)] * tex_w for _ in range(th)]
    for rx, ry, w, h, pic in rects.values():
        for j in range(h):
            for k in range(w):
                if pic[j][k] is not None:
                    canvas[ry + j][rx + k] = tuple(int(c) for c in pic[j][k][:3]) + (255,)
    tex = "harbor:item/rig/" + rig
    models = {}
    for gname, parts in groups.items():
        els = []
        for i, p in enumerate(parts):
            faces = {}
            for face in FACES:
                r = rects.get((gname, i, face))
                if r:
                    rx, ry, w, h, _ = r
                    faces[face] = {"uv": [round(rx * 16 / tex_w, 4), round(ry * 16 / th, 4),
                                          round((rx + w) * 16 / tex_w, 4),
                                          round((ry + h) * 16 / th, 4)],
                                   "texture": "#0"}
            e = {"name": p["name"], "from": p["from"], "to": p["to"], "faces": faces}
            if p["rot"]:
                e["rotation"] = p["rot"]
            els.append(e)
        models[gname] = {"texture_size": [tex_w, th], "textures": {"0": tex, "particle": tex},
                         "elements": els}
    png = png_bytes(tex_w, th, canvas)
    for pack in packs:
        for gname, model in models.items():
            put(pack, f"items/rig/{rig}/{gname}.json",
                {"model": {"type": "minecraft:model", "model": f"harbor:item/rig/{rig}/{gname}"}})
            put(pack, f"models/item/rig/{rig}/{gname}.json", model)
        path = os.path.join(pack, "textures", "item", "rig", rig + ".png")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as fp:
            fp.write(png)
    return {g: len(m["elements"]) for g, m in models.items()}, (tex_w, th)


# Dyeable item models (Harbor-Shop cosmetics.yml dyeable: true): item -> undyed color. Faces of
# parts marked "tint" get tintindex 0, painted in grey, and the 3D model gets a minecraft:dye tint
# with this default, so the color picked in the dye menu (minecraft:dyed_color) recolors them
DYE_TINTS = {"hat/straw": 0xD04A3A}


def select_item(item):
    """Item definition for harbor:cosmetic/<item>: the flat icon in GUI slots (shop menus,
    inventory; models/item/cosmetic/<item>_icon, made by cosmeticicons.py), the 3D model
    everywhere else (head, hands, fixed ItemDisplays, ground)."""
    base = "harbor:item/cosmetic/" + item
    fallback = {"type": "minecraft:model", "model": base}
    if item in DYE_TINTS:
        # Signed ARGB with full alpha, like vanilla: with a plain RGB default (alpha 0) the
        # tinted faces are written with alpha 0, which leaves a hole in the inventory's player
        # preview wherever the undyed item is worn
        fallback["tints"] = [{"type": "minecraft:dye",
                              "default": (0xFF000000 | DYE_TINTS[item]) - (1 << 32)}]
    return {"model": {"type": "minecraft:select", "property": "minecraft:display_context",
                      "cases": [{"when": "gui",
                                 "model": {"type": "minecraft:model", "model": base + "_icon"}}],
                      "fallback": fallback}}


def tinted(part):
    """Marks a part as dyeable (its faces get tintindex 0)."""
    part["tint"] = True
    return part


def grey(c, tint):
    """Grey tone that gives back colour c when multiplied by the tint colour (0xRRGGBB)."""
    t = ((tint >> 16) & 255, (tint >> 8) & 255, tint & 255)
    lum = 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]
    g = max(0, min(255, round(255 * lum / (0.299 * t[0] + 0.587 * t[1] + 0.114 * t[2]))))
    return (g, g, g)


def put(pack, rel, data):
    path = os.path.join(pack, rel)
    os.makedirs(os.path.dirname(path), exist_ok=True)
    with open(path, "w", newline="\n") as fp:
        json.dump(data, fp, indent=1)
        fp.write("\n")


if __name__ == "__main__":
    for make in (seagull, otter, pirate_sail):
        rig, groups = make()
        print(rig, build(rig, groups, sys.argv[1:]))
