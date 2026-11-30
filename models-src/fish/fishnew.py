"""Re-designs every Creeper Harbor fish in the style of the approved examples
(models-src/fish/style: harbor_mackerel, clown_coralfish) while keeping each rig as it is.

Shape (by bone, so the swim animations still fit):
- the core/top/bottom pieces of a body segment merge into one box
- a run of fin pieces becomes one zero-thickness plane cut out to the same silhouette
- eye cubes go; a 1x2 black eye is painted where they were (pure black only there)
- other parts (wings, arms, spikes, horns, barbels...) stay boxes on the 0.5 grid
Rig part models are offset copies of the full model's merged parts (same offsets as the old
parts); bones whose parts are stored unrotated (pectoral fins...) are rebuilt in their own frame.

Texture (like the examples): saturated colors on hue-shifted ramps, hand-laid light and dark
blotches in world space (fishstyle.BLOTCH), lighter tops, a cream or species belly, markings as
dark bars over the back, light bands with darker rims, or spot lattices; fins dark at the root and
light at the tip; glowing parts in their glow color.

Usage: python3 fishnew.py <original_dir> <pack_assets_harbor_dir> [fish_id ...]
"""
import colorsys
import copy
import json
import math
import os
import re
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "style"))
import fishconv as fc  # noqa: E402
import png_util  # noqa: E402
from fishstyle import BLOTCH, ramp, blotch  # noqa: E402

FACES = fc.FACES
TEX_WIDTH = 64
BLACK = (12, 12, 16)
CREAM = (241, 230, 207)
PEACH = (227, 185, 163)


# ---------------------------------------------------------------- Naming

def kind(name):
    """(group key, is fin, is glow) for an element name; None for eye cubes."""
    n = (name or "").lower()
    glow = "glow" in n
    n = n.replace("_glow", "").replace("glow_", "")
    if n.startswith(("eye", "pupil")):
        return None
    if n.startswith("gill"):
        return None
    m = re.match(r"body_([sm]\d+)_(core|top|bot)$", n)
    if m:
        return "seg:" + m.group(1), False, glow
    if n.startswith("fin_"):
        base = re.sub(r"(_\d+)+$", "", n)
        base = re.sub(r"_[ab]$", "", base)
        return "fin:" + base, True, glow
    return "solo:" + n, False, glow


def saturate(c, k=1.4):
    """Toward the examples' vivid colors: more saturation, a little brighter."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    # Floor the value so very dark species stay a deep color that still shows shading (pure
    # black is for the eyes only)
    v = max(0.32, min(1, v * 1.08 + 0.03))
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, min(1, s * k), v))


def luminance(c):
    return 0.3 * c[0] + 0.59 * c[1] + 0.11 * c[2]


# ---------------------------------------------------------------- Grouping

def thin_axis(boxes):
    """Axis along which every piece is at most half a unit thick (a fin), else None."""
    for ax in (0, 1, 2):
        if all(b["to"][ax] - b["from"][ax] <= 0.51 for b in boxes):
            return ax
    return None


def split_runs(pieces):
    """Splits fin pieces into touching runs (two dorsal fins with the same names part here)."""
    runs = []
    for p in pieces:
        for run in runs:
            if any(touch(p, q) for q in run):
                run.append(p)
                break
        else:
            runs.append([p])
    merged = True
    while merged:
        merged = False
        for i in range(len(runs)):
            for j in range(i + 1, len(runs)):
                if any(touch(a, b) for a in runs[i] for b in runs[j]):
                    runs[i] += runs.pop(j)
                    merged = True
                    break
            if merged:
                break
    return runs


def touch(a, b):
    return all(a["from"][i] <= b["to"][i] + 0.26 and b["from"][i] <= a["to"][i] + 0.26 for i in range(3))


def union(boxes):
    f = [min(b["from"][i] for b in boxes) for i in range(3)]
    t = [max(b["to"][i] for b in boxes) for i in range(3)]
    return f, t


def build_groups(elements):
    """Merged parts from snapped source elements of one frame.

    elements: dicts with name, from, to, rotation (snapped), src (original element).
    Returns parts: {name, from, to, rotation, kind ('box'|'plane'), glow, pieces, src}.
    """
    buckets = {}
    eyes = []
    for e in elements:
        k = kind(e["name"])
        if k is None:
            if (e["name"] or "").lower().startswith(("eye", "pupil")):
                eyes.append(e)
            continue
        key, fin, glow = k
        rot = e["rotation"]
        rkey = (rot["axis"], rot["angle"]) if rot else None
        buckets.setdefault((key, rkey), []).append(e)
    parts = []
    for (key, rkey), es in sorted(buckets.items(), key=lambda kv: str(kv[0])):
        glow = all("glow" in (e["name"] or "") for e in es)
        if key.startswith("fin:"):
            for run in split_runs(es):
                ax = thin_axis(run)
                f, t = union(run)
                if ax is None:
                    for e in run:
                        parts.append(solo(e, glow))
                    continue
                center = sum((e["from"][ax] + e["to"][ax]) / 2 for e in run) / len(run)
                center = round(center * 4) / 4
                f = [math.floor(f[i] * 2) / 2 if i != ax else center for i in range(3)]
                t = [math.ceil(t[i] * 2) / 2 if i != ax else center for i in range(3)]
                parts.append({"name": key[4:], "from": f, "to": t, "rotation": rot_of(run),
                              "kind": "plane", "axis": ax, "glow": glow, "pieces": run,
                              "src": run[0]["src"]})
        elif key.startswith("seg:") and not rkey:
            f, t = union(es)
            f, t = fc.snap_box(f, t)
            parts.append({"name": "body_" + key[4:], "from": f, "to": t, "rotation": None,
                          "kind": "box", "glow": glow, "pieces": es, "src": es[0]["src"],
                          "body": True})
        else:
            for e in es:
                parts.append(solo(e, glow))
    return parts, eyes


def solo(e, glow):
    n = (e["name"] or "").lower()
    return {"name": e["name"], "from": list(e["from"]), "to": list(e["to"]),
            "rotation": e["rotation"], "kind": "box", "glow": glow, "pieces": [e],
            "src": e["src"], "body": n.startswith(("body", "head", "snout", "jaw"))}


def rot_of(run):
    r = run[0]["rotation"]
    if not r:
        return None
    o = r["origin"]
    return {"angle": r["angle"], "axis": r["axis"], "origin": list(o)}


# ---------------------------------------------------------------- Colors

def species_colors(img, full):
    look = fc.read_look(img, full)
    bands = look["bands"]
    base = saturate(bands[2]["base"])
    belly_src = bands[0]["base"]
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in belly_src))
    pale = v > 0.62 and s < 0.35
    marked = [b for b in bands if b["mark"]]
    mark = saturate(marked[0]["mark"]) if marked else None
    pattern = marked[0]["pattern"] if marked else None
    glow_px = []
    for e in full["elements"]:
        if "glow" in (e.get("name") or ""):
            for face in FACES:
                glow_px += [c for row in fc.face_grid(img, e, face) for c in row if c]
    glow = saturate(fc.dominant(glow_px), 1.2) if glow_px else None
    return {
        "base": base,
        "belly": CREAM if pale else saturate(belly_src),
        "belly_shade": PEACH if pale else ramp(saturate(belly_src))[0],
        "fin": saturate(look["fin"]),
        "mark": mark,
        "mark_light": mark is not None and luminance(mark) > luminance(base) + 25,
        "pattern": pattern,
        "glow": glow,
    }


# ---------------------------------------------------------------- Painting

def world(e, face, u, v, w, h):
    f, t = e["from"], e["to"]

    def at(lo, hi, i, n, rev=False):
        x = lo + (i + 0.5) * (hi - lo) / n
        return hi - (x - lo) if rev else x

    if face in ("up", "down"):
        return at(f[0], t[0], u, w), at(f[2], t[2], v, h, face == "down")
    if face in ("east", "west"):
        return at(f[2], t[2], u, w, face == "east"), at(f[1], t[1], v, h, True)
    return at(f[0], t[0], u, w, face == "north"), at(f[1], t[1], v, h, True)


def paint_box(p, face, u, v, w, h, col, eyes, own):
    a, b = world(p, face, u, v, w, h)
    ai, bi = math.floor(a), math.floor(b)
    side = face in ("east", "west", "north", "south")
    # Painted eyes on the head's sides
    if face in ("east", "west"):
        plane = p["to"][0] if face == "east" else p["from"][0]
        for ex, ey, ez in eyes:
            if abs(ex - plane) <= 1.01 and ai == math.floor(ez) and bi in (math.floor(ey), math.floor(ey) - 1):
                return BLACK
    if p["glow"] and col["glow"]:
        tones = ramp(col["glow"])
        bias = 1 if face == "up" or (side and v == 0) else 0
        return tones[max(1, min(3, 1 + bias + max(0, blotch(ai, bi))))]
    base = own or col["base"]
    tones = ramp(base)
    body = p.get("body")
    if body and (face == "down" or (side and v >= h - max(1, h // 4))):
        return col["belly_shade"] if blotch(ai, bi) < 0 else col["belly"]
    bias = 1 if face == "up" or (side and v == 0) else 0
    if body and col["mark"]:
        mtones = ramp(col["mark"])
        if col["pattern"] == "stripes":
            if col["mark_light"]:
                if face in ("east", "west", "up"):
                    z = ai if face != "up" else bi
                    if z % 5 == 0:
                        return mtones[max(0, min(3, 1 + bias + blotch(ai, bi)))]
                    if z % 5 in (1, 4):
                        return tones[0]
            elif face in ("east", "west") and v in (1, 2) and (ai + v) % 4 == 0:
                return tones[0] if luminance(col["mark"]) > luminance(tones[0]) else mtones[1]
            elif face == "up" and ai % 4 == 0:
                return tones[0]
        elif col["pattern"] == "spots" and (face == "up" or side):
            if (ai + 2 * bi) % 5 == 0:
                return mtones[max(0, min(3, 1 + bias))]
    return tones[max(0, min(3, 1 + bias + blotch(ai, bi)))]


def paint_plane(p, face, u, v, w, h, col, fish_center):
    """Fin plane pixel (None = cut out): covered where a source piece was, dark at the root."""
    a, b = world(p, face, u, v, w, h)
    ax = p["axis"]
    # Coordinates of the pixel on the plane's two axes
    if ax == 0:
        pt = {2: a, 1: b}
    elif ax == 1:
        pt = {0: a, 2: b}
    else:
        pt = {0: a, 1: b}
    covered = any(all(q["from"][i] - 0.01 <= pt[i] <= q["to"][i] + 0.01 for i in pt) for q in p["pieces"])
    if not covered:
        return None
    tones = ramp(col["glow"] if p["glow"] and col["glow"] else col["fin"])
    f, t = p["from"], p["to"]
    # Root side: the side of the fin nearest the fish's middle
    dists = []
    for i, x in pt.items():
        span = t[i] - f[i]
        if span <= 0:
            continue
        lo_d = abs(f[i] - fish_center[i])
        hi_d = abs(t[i] - fish_center[i])
        frac = (x - f[i]) / span if lo_d <= hi_d else (t[i] - x) / span
        dists.append((abs(hi_d - lo_d), frac))
    frac = max(dists)[1] if dists else 0.5
    step = 0 if frac < 0.34 else (1 if frac < 0.7 else 2)
    return tones[max(0, min(3, step + (1 if blotch(math.floor(a), math.floor(b)) > 0 else 0)))]


# ---------------------------------------------------------------- Convert

def face_dims(p, face):
    dx, dy, dz = (p["to"][i] - p["from"][i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]


def plane_faces(p):
    return {0: ("east", "west"), 1: ("up", "down"), 2: ("north", "south")}[p["axis"]]


def convert(fid, orig, dest):
    full = json.load(open(os.path.join(orig, "models", "fish", fid + ".json")))
    img = png_util.read(os.path.join(orig, "textures", "fish", fid + ".png"))
    part_dir = os.path.join(orig, "models", "fish", fid)
    parts_old = {n[:-5]: json.load(open(os.path.join(part_dir, n))) for n in sorted(os.listdir(part_dir))} \
        if os.path.isdir(part_dir) else {}
    col = species_colors(img, full)

    snapped = []
    for e in full["elements"]:
        f, t = fc.snap_box(e["from"], e["to"])
        snapped.append({"name": e.get("name"), "from": f, "to": t,
                        "rotation": fc.snap_rotation(e.get("rotation")), "src": e})

    # Which part (bone) each full element belongs to, and the uniform offsets
    owner = {}
    offsets = {}
    own_frames = {}
    for pname, pm in parts_old.items():
        pairs, offset = fc.match_parts(full, pm)
        for pair in pairs:
            if pair:
                owner[pair[0]] = pname
        if offset is not None:
            offsets[pname] = offset
        else:
            els = []
            for pe in pm["elements"]:
                f, t = fc.snap_box(pe["from"], pe["to"])
                els.append({"name": pe.get("name"), "from": f, "to": t,
                            "rotation": fc.snap_rotation(pe.get("rotation")), "src": pe})
            own_frames[pname] = els

    # Merge within each bone so no merged part spans two bones
    by_owner = {}
    for i, e in enumerate(snapped):
        by_owner.setdefault(owner.get(i, "_"), []).append(e)
    full_parts, eyes = [], []
    part_of = []
    for pname in sorted(by_owner):
        ps, ey = build_groups(by_owner[pname])
        full_parts += ps
        part_of += [pname] * len(ps)
        eyes += ey
    boxes = [p for p in full_parts if p["kind"] == "box"]
    fc.resolve_best(boxes)
    eye_pts = [((e["from"][0] + e["to"][0]) / 2 if False else (e["to"][0] if (e["from"][0] + e["to"][0]) / 2 > 8 else e["from"][0]),
                (e["from"][1] + e["to"][1]) / 2, (e["from"][2] + e["to"][2]) / 2)
               for e in eyes if (e["name"] or "").lower().startswith("pupil")] or \
              [(e["to"][0] if (e["from"][0] + e["to"][0]) / 2 > 8 else e["from"][0],
                (e["from"][1] + e["to"][1]) / 2, (e["from"][2] + e["to"][2]) / 2) for e in eyes]
    allf, allt = union(snapped)
    center = [(allf[i] + allt[i]) / 2 for i in range(3)]

    # Own-frame parts (rotated bones): build their groups in their frame
    own_parts = {}
    for pname, els in own_frames.items():
        ps, _ = build_groups(els)
        fc.resolve_best([p for p in ps if p["kind"] == "box"])
        own_parts[pname] = ps

    # Paint: one picture per distinct part (full-model parts are shared with offset copies)
    pics = []

    def paint_part(p, key, ctr, eye_list):
        if p["kind"] == "plane":
            for face in plane_faces(p):
                w, h = (max(1, math.ceil(x - 1e-9)) for x in face_dims(p, face))
                pic = [[paint_plane(p, face, u, v, w, h, col, ctr) for u in range(w)] for v in range(h)]
                pics.append((key, face, pic))
            return
        own = None
        if not p.get("body") and not p["glow"]:
            src = p["src"]
            c, _, _ = fc.face_look(img, src, "east") if "faces" in src else (None, None, None)
            own = saturate(c) if c else None
            if own is None or fc.dist(own, col["base"]) < 30 ** 2:
                own = None
        for face in FACES:
            w, h = (max(1, math.ceil(x - 1e-9)) for x in face_dims(p, face))
            pic = [[paint_box(p, face, u, v, w, h, col, eye_list, own) for u in range(w)] for v in range(h)]
            pics.append((key, face, pic))

    for i, p in enumerate(full_parts):
        paint_part(p, ("full", i), center, eye_pts)
    for pname, ps in own_parts.items():
        f, t = union([q for p in ps for q in p["pieces"]]) if ps else ([8, 8, 8], [8, 8, 8])
        ctr = [(f[i] + t[i]) / 2 for i in range(3)]
        for j, p in enumerate(ps):
            paint_part(p, ("own", pname, j), ctr, [])

    pics.sort(key=lambda t: (-len(t[2]), -len(t[2][0])))
    x = y = shelf = 0
    rects = {}
    for key, face, pic in pics:
        h, w = len(pic), len(pic[0])
        if x + w > TEX_WIDTH:
            x, y, shelf = 0, y + shelf, 0
        rects[(key, face)] = (x, y, w, h, pic)
        x += w
        shelf = max(shelf, h)
    th = 16
    while th < y + shelf:
        th *= 2
    canvas = [[(0, 0, 0, 0)] * TEX_WIDTH for _ in range(th)]
    for (key, face), (rx, ry, w, h, pic) in rects.items():
        for j in range(h):
            for k in range(w):
                if pic[j][k] is not None:
                    canvas[ry + j][rx + k] = tuple(int(c) for c in pic[j][k]) + (255,)

    def element(p, key, offset=(0, 0, 0)):
        out = {"name": p["name"], "from": [p["from"][i] + offset[i] for i in range(3)],
               "to": [p["to"][i] + offset[i] for i in range(3)]}
        if p["rotation"]:
            r = p["rotation"]
            out["rotation"] = {"angle": r["angle"], "axis": r["axis"],
                               "origin": [r["origin"][i] + offset[i] for i in range(3)]}
        faces = {}
        for face in FACES:
            r = rects.get((key, face))
            if r is None:
                continue
            rx, ry, w, h, _ = r
            faces[face] = {"uv": [round(rx * 16 / TEX_WIDTH, 4), round(ry * 16 / th, 4),
                                  round((rx + w) * 16 / TEX_WIDTH, 4), round((ry + h) * 16 / th, 4)],
                           "texture": "#0"}
        out["faces"] = faces
        return out

    model = {"texture_size": [TEX_WIDTH, th], "textures": full["textures"],
             "elements": [element(p, ("full", i)) for i, p in enumerate(full_parts)],
             "display": fc.display(full.get("display", {}))}
    if "gui_light" in full:
        model["gui_light"] = full["gui_light"]
    mdir = os.path.join(dest, "models", "item", "fish")
    os.makedirs(os.path.join(mdir, fid), exist_ok=True)
    json.dump(model, open(os.path.join(mdir, fid + ".json"), "w"), indent=1)
    for pname, pm in parts_old.items():
        if pname in offsets:
            els = [element(p, ("full", i), offsets[pname]) for i, p in enumerate(full_parts)
                   if part_of[i] == pname]
        else:
            els = [element(p, ("own", pname, j)) for j, p in enumerate(own_parts.get(pname, []))]
        json.dump({"texture_size": [TEX_WIDTH, th], "textures": pm["textures"], "elements": els},
                  open(os.path.join(mdir, fid, pname + ".json"), "w"), indent=1)
    os.makedirs(os.path.join(dest, "textures", "item", "fish"), exist_ok=True)
    png_util.write(os.path.join(dest, "textures", "item", "fish", fid + ".png"), TEX_WIDTH, th, canvas)
    return len(model["elements"]), len(parts_old), th


if __name__ == "__main__":
    orig, dest = sys.argv[1], sys.argv[2]
    ids = sys.argv[3:] or sorted(n[:-5] for n in os.listdir(os.path.join(orig, "models", "fish"))
                                 if n.endswith(".json"))
    for fid in ids:
        print(fid, convert(fid, orig, dest), flush=True)
