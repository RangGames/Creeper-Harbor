"""Flatfish (flounders) after the user's example (Desktop/model/photo/Flounder-Photoroom.webp).

The fish lies on its blind side (+Y is the eyed side). Shape, like the example:
- one flat slab: a box per body bone, all the same width and thickness so neighbouring bones
  meet flush; only the tail stalk bone is narrower
- the dorsal and anal fins are a fringe of fin rays all around the slab: one zero-thickness plane
  per bone at mid height, cut from one smooth outline (rays alternate pale and brown like the
  example) and drawn only outside the slab, so nothing overlaps
- a fanned, striped caudal plane on the tail bone; a small jaw box under the snout
- two 1x1 black eyes painted on top of the head; the pectoral fin a pale strip raised over the
  top (its own bone, rotated by the rig), the blind side's under the belly

Painting (world coordinates, so it runs on over bone joints): olive-brown top with hand-laid
light/dark mottling (fishstyle blotches) and orange-brown 2x2 spots, plain sides, cream blind
side; fin rays alternate pale and pinkish brown with a lighter tip; colors from the example.

The rig and its animations stay as they are: parts are offset copies with the old parts'
offsets (pivots at z 2, 5.75, 9.5, 13.25, 16.5 in the full model's frame).

Usage: python3 fishflat.py <original_dir> <pack_assets_harbor_dir> [fish_id ...]
"""
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "style"))
import fishconv as fc  # noqa: E402
import fishnew as fn  # noqa: E402
import png_util  # noqa: E402
from fishstyle import blotch, hexc  # noqa: E402

FACES = fc.FACES
TEX_WIDTH = 64
FLATFISH = ["sand_flounder"]
CX, CY = 8.0, 8.0
Y0, Y1 = 7.5, 8.5                 # slab thickness
SLAB, STALK_HALF = 4.5, 3.0       # slab half widths: body, tail stalk (body_4)
# Bone z spans of the slab in the full model's frame (0.5 grid, at or next to the rig pivots)
SPANS = {"head": (-1.5, 2.0), "body_1": (2.0, 5.5), "body_2": (5.5, 9.5),
         "body_3": (9.5, 13.5), "body_4": (13.5, 16.5)}
STALK, TAIL_END = 16.5, 20.0
FIN_FRONT, FIN_BACK = -1.5, 16.0

# Colors from the example photo
BODY = [hexc("#6c5a36"), hexc("#7e663c"), hexc("#846c42"), hexc("#8a7848")]
SPOT = [hexc("#724212"), hexc("#7e5418")]
PALE, PALE_TIP = hexc("#a2967e"), hexc("#aca58e")
BROWN, BROWN_TIP = hexc("#8a6648"), hexc("#987a5c")
ROOT = hexc("#725436")
# Orange-brown 2x2 spots (top-left pixel x, z), laid by hand away from the eyes
SPOTS = [(5, 1), (10, 3), (6, 6), (9, 8), (4, 10), (10, 11), (7, 13)]
EYES = [(9, -1), (10, 1)]         # 1x1 painted eyes (pixel x, z) on the head's top


def slab_half(z):
    if z < SPANS["head"][0] or z > STALK:
        return 0.0
    if z > SPANS["body_4"][0]:
        return STALK_HALF
    return SLAB - 1 if z < SPANS["head"][0] + 1 else SLAB


def outline(z):
    """Fin-tip half width at z: an oval around the slab, wrapping in onto the tail stalk."""
    if z < FIN_FRONT or z > FIN_BACK:
        return 0.0
    t = (z - 6.5) / 9.0
    o = SLAB + 3.5 * math.sqrt(max(0.0, 1 - t * t)) ** 0.7
    return min(o, STALK_HALF + (FIN_BACK - z) * 1.3)


def tail_outline(z):
    """Caudal fan: widens from the stalk, rounded end."""
    if z < STALK or z > TAIL_END:
        return 0.0
    s = (z - STALK) / (TAIL_END - STALK)
    w = 2.0 + 1.5 * math.sin(min(1.0, s * 1.4) * math.pi / 2)
    if s > 0.7:
        w *= math.sqrt(max(0.0, 1 - ((s - 0.7) / 0.3) ** 2))
    return w


def fin_ray(x, z):
    """(color) of the fringe at a pixel centre, or None outside the fin."""
    d = abs(x - CX)
    zi = math.floor(z)
    half = slab_half(z)
    reach = outline(z)
    if half == 0 or d <= half or d > reach:
        return None
    pale = zi % 2 == 0
    tip = d > reach - 1
    if pale:
        return PALE_TIP if tip else PALE
    return BROWN_TIP if tip else BROWN


def tail_ray(x, z):
    d = abs(x - CX)
    xi = math.floor(x)
    reach = tail_outline(z) - (0.5 if xi % 2 else 0)
    if d > reach:
        return None
    if z < STALK + 1:
        return ROOT
    tip = not (tail_outline(z + 1) - (0.5 if xi % 2 else 0) >= d)
    if xi % 2 == 0:
        return PALE_TIP if tip else PALE
    return BROWN_TIP if tip else BROWN


# ---------------------------------------------------------------- Painting

def make_painters(col):
    belly, belly_shade = col["belly"], col["belly_shade"]

    def top(x, z):
        xi, zi = math.floor(x), math.floor(z)
        if (xi, zi) in EYES:
            return fn.BLACK
        for sx, sz in SPOTS:
            if sx <= xi <= sx + 1 and sz <= zi <= sz + 1:
                return SPOT[1]
        return BODY[2 + blotch(xi, zi)]

    def bottom(x, z):
        return belly_shade if blotch(math.floor(x), math.floor(z)) < 0 else belly

    def slab(p, face, u, v, w, h):
        a, b = fn.world(p, face, u, v, w, h)
        if face == "up":
            return top(a, b)
        if face == "down":
            return bottom(a, b)
        return BODY[1]

    def fin(p, face, x, z):
        c = tail_ray(x, z) if p["bone"] == "tail" else fin_ray(x, z)
        return c

    def jaw(p, face, u, v, w, h):
        return belly if face == "down" else BODY[0]

    def pectoral(p, face, x, z):
        # 1-wide pale strip, brown root, light tip (in the bone's own frame: root at low z)
        if abs(x - (p["from"][0] + p["to"][0]) / 2) > 0.5:
            return None
        s = z - p["from"][2]
        return BROWN if s < 1 else (PALE if s < p["to"][2] - p["from"][2] - 1 else PALE_TIP)

    return {"slab": slab, "fin": fin, "jaw": jaw, "pectoral": pectoral}


# ---------------------------------------------------------------- Parts

def build(painters):
    parts = []

    def box(name, bone, f, t, paint, frame="full"):
        parts.append({"name": name, "bone": bone, "from": f, "to": t, "kind": "box",
                      "paint": paint, "frame": frame})

    def plane(name, bone, f, t, paint, frame="full", rot=None):
        parts.append({"name": name, "bone": bone, "from": f, "to": t, "kind": "plane",
                      "paint": paint, "frame": frame, "rot": rot})

    for bone, (z0, z1) in SPANS.items():
        half = slab_half((z0 + z1) / 2)
        if bone == "head":
            # Rounded snout: the first row a pixel narrower on each side
            box("snout", bone, [CX - half + 1, Y0, z0], [CX + half - 1, Y1, z0 + 1], painters["slab"])
            box("body_" + bone, bone, [CX - half, Y0, z0 + 1], [CX + half, Y1, z1], painters["slab"])
        else:
            box("body_" + bone, bone, [CX - half, Y0, z0], [CX + half, Y1, z1], painters["slab"])
        fz0 = FIN_FRONT if bone == "head" else z0
        zs = [fz0 + 0.05 * i * (z1 - fz0) for i in range(21)]
        # Whole pixels out from the slab edge, so the fin pixels line up with the slab
        reach = half + math.ceil(max(outline(z) for z in zs) - half)
        if reach > half and fz0 < min(z1, FIN_BACK):
            plane("fins_" + bone, bone, [CX - reach, CY, fz0], [CX + reach, CY, min(z1, math.ceil(FIN_BACK))],
                  painters["fin"])
    plane("caudal", "tail", [CX - 3.5, CY, STALK], [CX + 3.5, CY, TAIL_END], painters["fin"])
    box("jaw", "jaw", [8.5, Y0, -2.5], [11.5, CY, -1.5], painters["jaw"])
    # Pectoral fins: in their own bone frame (as the old parts); tilted copies for the full
    # model only (hand / GUI view)
    for side, y, ang in (("right", Y1 + 0.25, -22.5), ("left", Y0 - 0.25, 22.5)):
        b = "fin_pectoral_" + side
        plane(b, b, [7.0, 8.0, 8.0], [8.0, 8.0, 11.0], painters["pectoral"], frame="own")
        plane(b, None, [7.0, y, 2.5], [8.0, y, 5.5], painters["pectoral"], frame="display",
              rot={"angle": ang, "axis": "x", "origin": [7.5, y, 2.5]})
    return parts


# ---------------------------------------------------------------- Output

def face_dims(p, face):
    dx, dy, dz = (p["to"][i] - p["from"][i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]


def picture(p, face):
    w, h = (max(1, math.ceil(x - 1e-9)) for x in face_dims(p, face))
    if p["kind"] == "box":
        return [[p["paint"](p, face, u, v, w, h) for u in range(w)] for v in range(h)]
    return [[p["paint"](p, face, *fn.world(p, face, u, v, w, h)) for u in range(w)] for v in range(h)]


def offsets(orig, fid):
    full = json.load(open(os.path.join(orig, "models", "fish", fid + ".json")))
    pdir = os.path.join(orig, "models", "fish", fid)
    out = {}
    for n in sorted(os.listdir(pdir)):
        pm = json.load(open(os.path.join(pdir, n)))
        _, off = fc.match_parts(full, pm)
        out[n[:-5]] = (off, pm)
    return full, out


def write(fid, orig, dest):
    full, parts_old = offsets(orig, fid)
    img = png_util.read(os.path.join(orig, "textures", "fish", fid + ".png"))
    col = fn.species_colors(img, full)
    parts = build(make_painters(col))
    for p in parts:
        size = [p["to"][i] - p["from"][i] for i in range(3)]
        assert all(abs(s * 2 - round(s * 2)) < 1e-9 and (s >= 0.5 or (p["kind"] == "plane" and s == 0))
                   for s in size), (fid, p["name"], size)
    pics = []
    for i, p in enumerate(parts):
        for face in (("up", "down") if p["kind"] == "plane" else FACES):
            pics.append((i, face, picture(p, face)))
    pics.sort(key=lambda t: (-len(t[2]), -len(t[2][0])))
    x = y = shelf = 0
    rects = {}
    for i, face, pic in pics:
        h, w = len(pic), len(pic[0])
        if x + w > TEX_WIDTH:
            x, y, shelf = 0, y + shelf, 0
        rects[(i, face)] = (x, y, w, h, pic)
        x += w
        shelf = max(shelf, h)
    th = 16
    while th < y + shelf:
        th *= 2
    canvas = [[(0, 0, 0, 0)] * TEX_WIDTH for _ in range(th)]
    for (rx, ry, w, h, pic) in rects.values():
        for j in range(h):
            for k in range(w):
                if pic[j][k] is not None:
                    canvas[ry + j][rx + k] = tuple(int(c) for c in pic[j][k]) + (255,)

    def element(i, p, off=(0, 0, 0)):
        faces = {}
        for face in FACES:
            r = rects.get((i, face))
            if r:
                rx, ry, w, h, _ = r
                faces[face] = {"uv": [round(rx * 16 / TEX_WIDTH, 4), round(ry * 16 / th, 4),
                                      round((rx + w) * 16 / TEX_WIDTH, 4), round((ry + h) * 16 / th, 4)],
                               "texture": "#0"}
        e = {"name": p["name"], "from": [p["from"][k] + off[k] for k in range(3)],
             "to": [p["to"][k] + off[k] for k in range(3)], "faces": faces}
        if p.get("rot"):
            r = dict(p["rot"])
            r["origin"] = [r["origin"][k] + off[k] for k in range(3)]
            e["rotation"] = r
        return e

    model = {"texture_size": [TEX_WIDTH, th], "textures": full["textures"],
             "elements": [element(i, p) for i, p in enumerate(parts) if p["frame"] != "own"],
             "display": fc.display(full.get("display", {}))}
    if "gui_light" in full:
        model["gui_light"] = full["gui_light"]
    mdir = os.path.join(dest, "models", "item", "fish")
    os.makedirs(os.path.join(mdir, fid), exist_ok=True)
    json.dump(model, open(os.path.join(mdir, fid + ".json"), "w"), indent=1)
    for pname, (off, pm) in parts_old.items():
        els = []
        for i, p in enumerate(parts):
            if p["bone"] != pname:
                continue
            if p["frame"] == "own":
                els.append(element(i, p))
            else:
                assert off is not None, pname
                els.append(element(i, p, off))
        assert els, pname
        json.dump({"texture_size": [TEX_WIDTH, th], "textures": pm["textures"], "elements": els},
                  open(os.path.join(mdir, fid, pname + ".json"), "w"), indent=1)
    os.makedirs(os.path.join(dest, "textures", "item", "fish"), exist_ok=True)
    png_util.write(os.path.join(dest, "textures", "item", "fish", fid + ".png"), TEX_WIDTH, th, canvas)
    return len(parts), th


if __name__ == "__main__":
    orig, dest = sys.argv[1], sys.argv[2]
    for fid in sys.argv[3:] or FLATFISH:
        print(fid, write(fid, orig, dest), flush=True)
