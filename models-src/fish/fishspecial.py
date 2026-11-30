"""Rays and jellyfish rebuilt like the user's example models (reference photos: manta ray,
jellyfish): few big shapes instead of many stepped cubes.

Ray: a flat body box, a flat head box with two pale cephalic fins in front, each wing bone one
zero-thickness plane cut to a swept, tapering wing (back colors on top, cream belly below), one
thin rod per tail bone, eyes painted on the head's sides.
Jellyfish: one bell box over a slightly inset rim box, each arm bone one 1x1 tentacle with
alternating rings, lighter toward the tip.

Every new part is built in the full model's frame inside the region of its bone (the bone's old
part box), and the rig part models are offset copies (the old parts' offsets), so the rigs and
their animations stay as they are. Colors and shading follow fishnew / fishstyle (hue-shifted
ramps, hand-laid blotches, pure black only for eyes).

Usage: python3 fishspecial.py <original_dir> <pack_assets_harbor_dir> [fish_id ...]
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
RAYS = ["arctic_skate", "ash_skate", "ash_sky_ray", "crying_ray", "ghost_ray", "rainbow_coral_ray"]
JELLIES = ["levitating_jellyfish", "purpur_jellyfish"]
PALE = (236, 230, 216)


def lo(v):
    return math.floor(v * 2) / 2


def hi(v):
    return math.ceil(v * 2) / 2


def bone_regions(full, parts_old):
    """Each bone's old part box in the full model's frame, and its offset."""
    out = {}
    for pname, pm in parts_old.items():
        _, offset = fc.match_parts(full, pm)
        if offset is None:
            raise ValueError(pname + ": part is not an offset copy")
        f = [min(e["from"][i] for e in pm["elements"]) - offset[i] for i in range(3)]
        t = [max(e["to"][i] for e in pm["elements"]) - offset[i] for i in range(3)]
        out[pname] = (f, t, offset)
    return out


def box(name, bone, f, t, paint):
    return {"name": name, "bone": bone, "from": f, "to": t, "kind": "box", "paint": paint}


def plane_y(name, bone, x0, x1, y, z0, z1, mask, top, bottom):
    return {"name": name, "bone": bone, "from": [x0, y, z0], "to": [x1, y, z1], "kind": "plane",
            "mask": mask, "top": top, "bottom": bottom}


# ---------------------------------------------------------------- Painters

def shade(tones, face, v, a, b, extra=0):
    bias = (1 if face == "up" or (face not in ("up", "down") and v == 0) else 0)
    bias -= 1 if face == "down" else 0
    return tones[max(0, min(3, 1 + bias + extra + blotch(a, b)))]


def body_paint(base, belly, belly_shade, eyes=()):
    tones = ramp(base)

    def paint(e, face, u, v, w, h):
        a, b = fn.world(e, face, u, v, w, h)
        ai, bi = math.floor(a), math.floor(b)
        if face in ("east", "west"):
            plane = e["to"][0] if face == "east" else e["from"][0]
            for ex, ey, ez in eyes:
                if abs(ex - plane) < 0.01 and ai == math.floor(ez) and bi == math.floor(ey):
                    return fn.BLACK
        if face == "down":
            return belly_shade if blotch(ai, bi) < 0 else belly
        return shade(tones, face, v, ai, bi)

    return paint


def plain_paint(base):
    tones = ramp(base)

    def paint(e, face, u, v, w, h):
        a, b = fn.world(e, face, u, v, w, h)
        return shade(tones, face, v, math.floor(a), math.floor(b))

    return paint


def ring_paint(base, tip):
    """Tentacle: rings every pixel row pair, the tip end lighter."""
    tones = ramp(base)

    def paint(e, face, u, v, w, h):
        a, b = fn.world(e, face, u, v, w, h)
        if face in ("up", "down"):
            return tones[2 if face == "up" else 0]
        y = math.floor(b)
        ring = 1 if (y // 1) % 2 == 0 else 2
        if tip and y < e["from"][1] + 1.5:
            ring = 3
        return tones[ring]

    return paint


# ---------------------------------------------------------------- Ray

def build_ray(full, regions, col):
    body_f, body_t, _ = regions["body"]
    head_f, head_t, _ = regions["head"]
    yc = round((body_f[1] + body_t[1]) / 2 * 2) / 2
    base, belly, belly_shade = col["base"], fn.CREAM, fn.PEACH
    parts = []
    # Body: one flat box
    bx0, bx1 = lo(body_f[0]), hi(body_t[0])
    bz0, bz1 = lo(body_f[2]), hi(body_t[2])
    parts.append(box("body", "body", [bx0, yc - 1, bz0], [bx1, yc + 1, bz1],
                     body_paint(base, belly, belly_shade)))
    # Head: flatter and narrower, eyes on its sides, two pale cephalic fins in front
    hx0, hx1 = lo(head_f[0]) + 1, hi(head_t[0]) - 1
    hz0 = lo(head_f[2])
    eyes = [(hx1, yc + 0.5, hz0 + 1.5), (hx0, yc + 0.5, hz0 + 1.5)]
    parts.append(box("head", "head", [hx0, yc - 1, hz0], [hx1, yc + 1, bz0],
                     body_paint(base, belly, belly_shade, eyes)))
    fin = plain_paint(PALE)
    parts.append(box("cephalic_right", "head", [hx1 - 1, yc - 0.5, hz0 - 2.5], [hx1, yc + 0.5, hz0], fin))
    parts.append(box("cephalic_left", "head", [hx0, yc - 0.5, hz0 - 2.5], [hx0 + 1, yc + 0.5, hz0], fin))
    # Wings: one swept, tapering plane per wing bone
    chord0, chord1 = bz0 + 0.5, bz1 - 1.5
    for side in ("right", "left"):
        bones = [b for b in (f"wing_{side}_1", f"wing_{side}_2") if b in regions]
        xs = [regions[b][0][0] for b in bones] + [regions[b][1][0] for b in bones]
        outer = max(xs) if side == "right" else min(xs)
        root = bx1 if side == "right" else bx0
        span = abs(outer - root)

        def mask(x, z, root=root, span=span):
            s = min(1.0, abs(x - root) / span)
            front = chord0 + s * 0.45 * (chord1 - chord0)
            back = chord1 - s * s * 0.5 * (chord1 - chord0)
            return front <= z <= back

        # Consecutive spans: inner bone from the body edge to the outer bone's start, outer to tip
        edges = [root]
        for b in bones[1:]:
            f, t, _ = regions[b]
            edges.append(lo(f[0]) if side == "right" else hi(t[0]))
        edges.append(hi(outer) if side == "right" else lo(outer))
        for i, b in enumerate(bones):
            x0, x1 = sorted((edges[i], edges[i + 1]))
            parts.append(plane_y(f"wing_{side}_{i + 1}", b, x0, x1, yc, lo(chord0), hi(chord1), mask,
                                 ramp(base), (belly, belly_shade)))
    # Tail: one thin rod per tail bone
    start = bz1
    for b in sorted(k for k in regions if k.startswith("tail")):
        f, t, _ = regions[b]
        end = max(hi(t[2]), start + 0.5)
        parts.append(box(b, b, [7.75, yc - 0.25, start], [8.25, yc + 0.25, end],
                         plain_paint(ramp(base)[0])))
        start = end
    return parts


# ---------------------------------------------------------------- Jellyfish

def build_jelly(full, regions, col):
    bf, bt, _ = regions["bell"]
    base = col["base"]
    parts = []
    x0, x1 = lo(bf[0]) + 0.5, hi(bt[0]) - 0.5
    z0, z1 = lo(bf[2]) + 0.5, hi(bt[2]) - 0.5
    y1 = hi(bt[1])
    y0 = lo(bf[1])
    rim = y0 + 1.5
    parts.append(box("bell", "bell", [x0, rim, z0], [x1, y1, z1], plain_paint(base)))
    parts.append(box("bell_rim", "bell", [x0 + 0.5, y0, z0 + 0.5], [x1 - 0.5, rim, z1 - 0.5],
                     plain_paint(ramp(base)[0])))
    # Each tentacle: the upper bone from under the rim to where its tip bone starts, the tip below
    for b in sorted(k for k in regions if k.startswith("arm") and not k.endswith("tip")):
        f, t, _ = regions[b]
        cx = round((f[0] + t[0]) / 2 * 2) / 2
        cz = round((f[2] + t[2]) / 2 * 2) / 2
        tip = regions.get(b + "_tip")
        split = hi(tip[1][1]) if tip else lo(f[1])
        split = min(split, y0 - 0.5)
        parts.append(box(b, b, [cx - 0.5, split, cz - 0.5], [cx + 0.5, y0, cz + 0.5],
                         ring_paint(base, False)))
        if tip:
            parts.append(box(b + "_tip", b + "_tip", [cx - 0.5, min(lo(tip[0][1]), split - 0.5), cz - 0.5],
                             [cx + 0.5, split, cz + 0.5], ring_paint(base, True)))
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
    rows = []
    for v in range(h):
        row = []
        for u in range(w):
            x, z = fn.world(p, face, u, v, w, h)
            if not p["mask"](x, z):
                row.append(None)
                continue
            ai, bi = math.floor(x), math.floor(z)
            # Rim: a covered pixel next to an uncovered one is a step darker
            rim = any(not p["mask"](x + dx, z + dz) for dx, dz in ((1, 0), (-1, 0), (0, 1), (0, -1)))
            if face == "up":
                t = p["top"]
                row.append(t[max(0, min(3, (0 if rim else 1) + blotch(ai, bi)))])
            else:
                belly, belly_shade = p["bottom"]
                row.append(belly_shade if rim or blotch(ai, bi) < 0 else belly)
        rows.append(row)
    return rows


def write(fid, orig, dest, kind):
    full = json.load(open(os.path.join(orig, "models", "fish", fid + ".json")))
    img = png_util.read(os.path.join(orig, "textures", "fish", fid + ".png"))
    pdir = os.path.join(orig, "models", "fish", fid)
    parts_old = {n[:-5]: json.load(open(os.path.join(pdir, n))) for n in sorted(os.listdir(pdir))}
    regions = bone_regions(full, parts_old)
    col = fn.species_colors(img, full)
    parts = build_ray(full, regions, col) if kind == "ray" else build_jelly(full, regions, col)
    for p in parts:
        size = [p["to"][i] - p["from"][i] for i in range(3)]
        assert all(abs(s * 2 - round(s * 2)) < 1e-9 and (s >= 0.5 or (p["kind"] == "plane" and s == 0))
                   for s in size), (fid, p["name"], size)
    pics = []
    for i, p in enumerate(parts):
        faces = ("up", "down") if p["kind"] == "plane" else FACES
        for face in faces:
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
    for (i, face), (rx, ry, w, h, pic) in rects.items():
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
        return {"name": p["name"], "from": [p["from"][k] + off[k] for k in range(3)],
                "to": [p["to"][k] + off[k] for k in range(3)], "faces": faces}

    model = {"texture_size": [TEX_WIDTH, th], "textures": full["textures"],
             "elements": [element(i, p) for i, p in enumerate(parts)],
             "display": fc.display(full.get("display", {}))}
    if "gui_light" in full:
        model["gui_light"] = full["gui_light"]
    mdir = os.path.join(dest, "models", "item", "fish")
    os.makedirs(os.path.join(mdir, fid), exist_ok=True)
    json.dump(model, open(os.path.join(mdir, fid + ".json"), "w"), indent=1)
    for pname, pm in parts_old.items():
        off = regions[pname][2]
        els = [element(i, p, off) for i, p in enumerate(parts) if p["bone"] == pname]
        json.dump({"texture_size": [TEX_WIDTH, th], "textures": pm["textures"], "elements": els},
                  open(os.path.join(mdir, fid, pname + ".json"), "w"), indent=1)
    os.makedirs(os.path.join(dest, "textures", "item", "fish"), exist_ok=True)
    png_util.write(os.path.join(dest, "textures", "item", "fish", fid + ".png"), TEX_WIDTH, th, canvas)
    return len(parts), th


if __name__ == "__main__":
    orig, dest = sys.argv[1], sys.argv[2]
    ids = sys.argv[3:] or RAYS + JELLIES
    for fid in ids:
        print(fid, write(fid, orig, dest, "ray" if fid in RAYS else "jelly"), flush=True)
