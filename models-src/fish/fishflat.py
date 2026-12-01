"""Flatfish (flounders) rebuilt with as few seams as possible.

The fish lies on its blind side (+Y is the eyed side). Shape:
- one spine box per body bone, all the same width and thickness, so neighbouring bones meet
  flush (no steps between segments)
- the disc (body edge + the dorsal/anal fin fringe all around) is one zero-thickness plane per
  bone at mid height, cut from a single smooth outline, so the silhouette runs on across bones
- a fanned caudal plane on the tail bone, a small jaw box on the snout
- two eyes on top of the head (black top, pale socket sides) like a real flounder
- pectoral fins: a small rounded plane in each fin bone's own frame (the rig rotates them)

Painting is in world coordinates, so patterns continue over bone joints: sandy hue-shifted
ramp with the fishstyle blotches, a hand-laid list of dark-rimmed spots, fin-ray stripes on the
fringe (dark at the root, light at the edge), cream blind side.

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
from fishstyle import blotch, ramp  # noqa: E402

FACES = fc.FACES
TEX_WIDTH = 64
FLATFISH = ["sand_flounder"]
CX, CY = 8.0, 8.25   # CY: disc height (the spine ridge rises 0.25 above it)
SPINE = 2.0          # spine box half width
Y0, Y1 = 7.5, 8.5    # spine box thickness
# Bone z spans in the full model's frame (0.5 grid, at or next to the rig pivots)
SPANS = {"head": (-2.5, 2.0), "body_1": (2.0, 5.5), "body_2": (5.5, 9.5),
         "body_3": (9.5, 13.5), "body_4": (13.5, 16.5)}
NOSE, STALK, TAIL_END = -3.5, 16.5, 19.5
FRINGE = 1.5
# Dark-rimmed spots on the eyed side (x, z centres), laid by hand
SPOTS = [(4.5, 3.5), (11.5, 4.5), (5.0, 10.0), (11.0, 11.0), (8.0, 7.0), (6.5, 14.0), (10.0, 0.5)]
EYES = [(6.5, -1.5), (8.0, 0.0)]   # 1x1 eye boxes (x0, z0) on top of the head


def outline(z):
    """Half width of the disc at z (smooth oval: blunt rounded head, long taper to the stalk)."""
    if z < NOSE or z > STALK:
        return 0.0
    if z <= 6.0:
        t = (z - 6.0) / (6.0 - NOSE)
        return 6.5 * max(0.0, 1 - t * t) ** 0.55
    t = (z - 6.0) / (STALK - 6.0)
    return 2.0 + 4.5 * max(0.0, 1 - t * t) ** 0.7


def tail_outline(z):
    """Half width of the caudal fan: widens from the stalk, rounded end."""
    if z < STALK or z > TAIL_END:
        return 0.0
    s = (z - STALK) / (TAIL_END - STALK)
    w = 2.0 + 1.2 * math.sin(min(1.0, s * 1.3) * math.pi / 2)
    if s > 0.75:
        w *= math.sqrt(max(0.0, 1 - ((s - 0.75) / 0.25) ** 2))
    return w


def in_disc(x, z):
    return abs(x - CX) <= outline(z)


def in_tail(x, z):
    return abs(x - CX) <= tail_outline(z)


# ---------------------------------------------------------------- Painting

def make_painters(col):
    tones = ramp(col["base"])
    fin = ramp(col["fin"])
    mark = ramp(col["mark"] or tones[0])
    belly, belly_shade = col["belly"], col["belly_shade"]

    def spot(x, z):
        for sx, sz in SPOTS:
            d = max(abs(x - sx), abs(z - sz))
            if d < 0.75:
                return "core"
            if d < 1.25:
                return "rim"
        return None

    def top(x, z, lift=0):
        """Eyed-side colour at a world point (x, z)."""
        xi, zi = math.floor(x), math.floor(z)
        fringe = abs(x - CX) > outline(z) - FRINGE and abs(x - CX) > SPINE
        if fringe:
            rim = not in_disc(x + (1 if x > CX else -1), z)
            if rim:
                return fin[3]
            # Fin rays: stripes across the fringe, every other row a step darker
            return fin[1 if zi % 2 else 2] if not lift else fin[2]
        s = spot(x, z)
        if s == "core":
            return mark[0]
        if s == "rim":
            return tones[2]
        return tones[max(0, min(3, 1 + lift + blotch(xi, zi)))]

    def bottom(x, z):
        return belly_shade if blotch(math.floor(x), math.floor(z)) < 0 else belly

    def spine(p, face, u, v, w, h):
        a, b = fn.world(p, face, u, v, w, h)
        if face == "up":
            return top(a, b)
        if face == "down":
            return bottom(a, b)
        # Sides: upper pixel row in the body colour, lower in the blind side's
        return tones[1] if v == 0 else belly_shade

    def disc(p, face, x, z):
        mask = in_tail if p["bone"] == "tail" else in_disc
        if not mask(x, z):
            return None
        if face == "down":
            edge = not mask(x + (1 if x > CX else -1), z)
            return belly_shade if edge else bottom(x, z)
        if p["bone"] == "tail":
            s = (z - STALK) / (TAIL_END - STALK)
            edge = not in_tail(x, z + 1) or not in_tail(x + (1 if x > CX else -1), z)
            if edge:
                return fin[3]
            return fin[0 if s < 0.25 else (1 if math.floor(x) % 2 else 2)]
        return top(x, z)

    def eye(p, face, u, v, w, h):
        return fn.BLACK if face == "up" else (236, 230, 216)

    def jaw(p, face, u, v, w, h):
        a, b = fn.world(p, face, u, v, w, h)
        if face == "down":
            return belly
        if face == "north":
            return tones[0] if v == 0 else belly_shade
        return tones[2] if face == "up" else (tones[1] if v == 0 else belly_shade)

    def pectoral(p, face, x, z):
        # Rounded fan in the bone's own frame: root at z 8, tip toward +z
        s = (z - p["from"][2]) / (p["to"][2] - p["from"][2])
        half = 0.75 * math.sin(min(1.0, 0.35 + s) * math.pi / 2) * (1 if s < 0.8 else 0.6)
        if abs(x - (p["from"][0] + p["to"][0]) / 2) > half + 0.01:
            return None
        return fin[0] if s < 0.34 else (fin[1] if s < 0.67 else fin[3])

    return {"spine": spine, "disc": disc, "eye": eye, "jaw": jaw, "pectoral": pectoral}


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
        box("spine_" + bone, bone, [CX - SPINE, Y0, z0], [CX + SPINE, Y1, z1], painters["spine"])
        zs = [z0 + 0.05 * i * (z1 - z0) for i in range(21)]
        if bone == "head":
            zs.append(NOSE)
            z0 = NOSE
        half = math.ceil(max(outline(z) for z in zs) * 2) / 2
        plane("disc_" + bone, bone, [CX - half, CY, z0], [CX + half, CY, z1], painters["disc"])
    plane("caudal", "tail", [CX - 3.5, CY, STALK], [CX + 3.5, CY, TAIL_END], painters["disc"])
    for i, (ex, ez) in enumerate(EYES):
        box(f"eye_{i}", "head", [ex, Y1, ez], [ex + 1, Y1 + 0.5, ez + 1], painters["eye"])
    box("jaw", "jaw", [CX - 0.5, Y0, -3.5], [CX + 1.5, Y1, -2.5], painters["jaw"])
    # Pectoral fins: in their own bone frame (as the old parts), and tilted copies for the
    # full model only (hand / GUI view)
    for side, y, ang in (("right", Y1 + 0.25, -22.5), ("left", Y0 - 0.25, 22.5)):
        b = "fin_pectoral_" + side
        plane(b, b, [7.0, 8.0, 8.0], [8.5, 8.0, 11.0], painters["pectoral"], frame="own")
        plane(b, None, [7.0, y, 2.5], [8.5, y, 5.5], painters["pectoral"], frame="display",
              rot={"angle": ang, "axis": "x", "origin": [7.75, y, 2.5]})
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
