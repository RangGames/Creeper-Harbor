"""Re-models the Creeper Harbor fish in the style of the server's hand-made tools
(reference tools) while keeping every rig: bone names, pivots, part frames and animations stay
as they are, only the geometry is snapped and the texture is redrawn.

Rules (same as the fishing rods):
- element sizes are multiples of 0.5 (coordinates snapped to the 0.5 grid in the full model's
  frame; rig parts reuse their exact offset from the full model, so joints stay closed)
- one-axis rotations in 22.5 degree steps
- no two faces on the same plane overlap (the smaller part shrinks by 0.5)
- texture at 1 pixel per unit; colors come from the original markings, reduced to a small
  muted palette like the reference textures; lone pixels are merged into their neighbors
  (no random dots)
- held items at 1:1 with the player's pixels, dropped items at the vanilla half size; GUI,
  item frame and shelf keep the original fit

Usage: python3 fishconv.py <original_dir> <pack_assets_harbor_dir> [fish_id ...]
  original_dir holds models/fish, textures/fish (the backup of the old assets)
"""
import colorsys
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import png_util  # noqa: E402

FACES = ("north", "south", "east", "west", "up", "down")
PALETTE_SIZE = 8
BANDS = 4
ROT_STEPS = (-45.0, -22.5, 0.0, 22.5, 45.0)
TEX_WIDTH = 64


# ---------------------------------------------------------------- Geometry

def snap(v):
    return round(v * 2) / 2


def snap_box(frm, to):
    """Sizes become multiples of 0.5 by growing outward on the 0.25 grid (never shrinking, so
    neighbors that touched still touch). On x the extra quarter goes away from the center
    line, so left and right parts stay mirror images."""
    f, t = [], []
    for axis, (a, b) in enumerate(zip(frm, to)):
        lo = math.floor(min(a, b) * 4 + 1e-6) / 4
        hi = math.ceil(max(a, b) * 4 - 1e-6) / 4
        if hi - lo < 0.5:
            hi = lo + 0.5 if axis or (lo + hi) / 2 >= 8 else hi
            lo = hi - 0.5
        if round((hi - lo) * 4) % 2:
            if axis == 0 and (lo + hi) / 2 < 8:
                lo -= 0.25
            else:
                hi += 0.25
        f.append(lo)
        t.append(hi)
    return f, t


def snap_rotation(r):
    """One axis, 22.5 degree steps (None when it rounds to no rotation)."""
    if not r:
        return None
    if "axis" in r:
        axis, angle = r["axis"], r.get("angle", 0)
    else:
        axis = max("xyz", key=lambda k: abs(r.get(k, 0)))
        angle = r.get(axis, 0)
    angle = min(ROT_STEPS, key=lambda s: abs(s - angle))
    if angle == 0:
        return None
    return {"angle": angle, "axis": axis, "origin": r["origin"]}


def face_rect(e, face):
    """(axis, plane, direction, rect on the other two axes) of a face of an unrotated box."""
    f, t = e["from"], e["to"]
    axis, side = {"east": (0, 1), "west": (0, 0), "up": (1, 1), "down": (1, 0),
                  "south": (2, 1), "north": (2, 0)}[face]
    others = [i for i in range(3) if i != axis]
    plane = t[axis] if side else f[axis]
    rect = [(f[i], t[i]) for i in others]
    return axis, plane, side, rect


def trim_out(small, big, axis):
    """Cuts the part of a thin box that is buried in the bigger box (on another axis than the
    shared plane), keeping its size a multiple of 0.5. False when it cannot."""
    for k in range(3):
        if k == axis:
            continue
        s0, s1 = small["from"][k], small["to"][k]
        b0, b1 = big["from"][k], big["to"][k]
        if s0 < b1 < s1:  # sticks out past the big box's high side
            n0, n1 = b1, s1
            if round((n1 - n0) * 4) % 2:
                n1 += 0.25
        elif s0 < b0 < s1:  # sticks out past the low side
            n0, n1 = s0, b0
            if round((n1 - n0) * 4) % 2:
                n0 -= 0.25
        else:
            continue
        if n1 - n0 >= 0.5:
            small["from"][k], small["to"][k] = n0, n1
            return True
    return False


def count_conflicts(elements):
    boxes = [e for e in elements if not e.get("rotation")]
    n = 0
    for ai in range(len(boxes)):
        for bi in range(ai + 1, len(boxes)):
            for face in FACES:
                _, pa, _, ra = face_rect(boxes[ai], face)
                _, pb, _, rb = face_rect(boxes[bi], face)
                if abs(pa - pb) > 1e-6:
                    continue
                ov = 1.0
                for (a0, a1), (b0, b1) in zip(ra, rb):
                    ov *= max(0.0, min(a1, b1) - max(a0, b0))
                if ov > 1e-6:
                    n += 1
    return n


def resolve_best(elements):
    """Runs both clean-up orders on copies and keeps the one with fewer shared faces."""
    import copy
    best = None
    for rule in (resolve_coplanar, resolve_by_side):
        trial = copy.deepcopy([{k: v for k, v in e.items() if k != "src"} for e in elements])
        rule(trial)
        score = count_conflicts(trial)
        if best is None or score < best[0]:
            best = (score, trial)
    for e, t in zip(elements, best[1]):
        e["from"], e["to"] = t["from"], t["to"]
    return best[0]


def resolve_by_side(elements, passes=24):
    """The other order: surface details step out by the face's side, thin parts sink first."""
    vol = lambda e: math.prod(e["to"][i] - e["from"][i] for i in range(3))
    for _ in range(passes):
        changed = False
        boxes = [e for e in elements if not e.get("rotation")]
        for ai in range(len(boxes)):
            for bi in range(ai + 1, len(boxes)):
                a, b = boxes[ai], boxes[bi]
                for face in FACES:
                    ax, pa, sa, ra = face_rect(a, face)
                    _, pb, _, rb = face_rect(b, face)
                    if abs(pa - pb) > 1e-6:
                        continue
                    ov = 1.0
                    for (a0, a1), (b0, b1) in zip(ra, rb):
                        ov *= max(0.0, min(a1, b1) - max(a0, b0))
                    if ov <= 1e-6:
                        continue
                    small, big = (a, b) if vol(a) <= vol(b) else (b, a)
                    if small["to"][ax] - small["from"][ax] >= 1.0:
                        small["from"][ax] += 0.25
                        small["to"][ax] -= 0.25
                    elif role(small["name"]) in ("pupil", "eye", "gill"):
                        out = 0.25 if sa else -0.25
                        small["from"][ax] += out
                        small["to"][ax] += out
                    elif not trim_out(small, big, ax):
                        inward = 0.25 if big["from"][ax] + big["to"][ax] > small["from"][ax] + small["to"][ax] else -0.25
                        small["from"][ax] += inward
                        small["to"][ax] += inward
                    changed = True
        if not changed:
            return


def resolve_coplanar(elements, passes=60):
    """Removes faces that share a plane and overlap: the smaller box shrinks by 0.5 (0.25 per
    side); a thin one has its buried part cut off, or else surface details (pupil, eye, gill)
    step a quarter unit out of the bigger box and anything else sinks into it. Each pair is
    fixed once per pass; passes repeat until nothing changes."""
    vol = lambda e: math.prod(e["to"][i] - e["from"][i] for i in range(3))
    for _ in range(passes):
        changed = False
        boxes = [e for e in elements if not e.get("rotation")]
        for ai in range(len(boxes)):
            for bi in range(ai + 1, len(boxes)):
                a, b = boxes[ai], boxes[bi]
                for face in FACES:
                    ax, pa, _, ra = face_rect(a, face)
                    _, pb, _, rb = face_rect(b, face)
                    if abs(pa - pb) > 1e-6:
                        continue
                    ov = 1.0
                    for (a0, a1), (b0, b1) in zip(ra, rb):
                        ov *= max(0.0, min(a1, b1) - max(a0, b0))
                    if ov <= 1e-6:
                        continue
                    small, big = (a, b) if vol(a) <= vol(b) else (b, a)
                    if small["to"][ax] - small["from"][ax] >= 1.0:
                        small["from"][ax] += 0.25
                        small["to"][ax] -= 0.25
                    elif not trim_out(small, big, ax):
                        toward = 1 if big["from"][ax] + big["to"][ax] > small["from"][ax] + small["to"][ax] else -1
                        detail = role(small["name"]) in ("pupil", "eye", "gill")
                        step = (-0.25 if detail else 0.25) * toward
                        small["from"][ax] += step
                        small["to"][ax] += step
                    changed = True
                    break
        if not changed:
            return


# ---------------------------------------------------------------- Texture

def face_box(img, e, face):
    iw, ih, _ = img
    u1, v1, u2, v2 = e["faces"][face]["uv"]
    return u1 * iw / 16.0, v1 * ih / 16.0, u2 * iw / 16.0, v2 * ih / 16.0


def face_pixels(img, e, face):
    """Opaque source pixels of a face (for the palette)."""
    iw, ih, px = img
    x1, y1, x2, y2 = face_box(img, e, face)
    out = []
    for yy in range(int(min(y1, y2)), int(math.ceil(max(y1, y2)))):
        for xx in range(int(min(x1, x2)), int(math.ceil(max(x1, x2)))):
            if 0 <= xx < iw and 0 <= yy < ih and px[yy][xx][3] > 0:
                out.append(px[yy][xx][:3])
    return out


def sample_face(img, e, face, w, h, centers):
    """The original face resampled to w x h palette indices: each target pixel takes the most
    common palette color of the source pixels it covers (keeps stripes and spots that an
    average would blur), None where the source is transparent."""
    iw, ih, px = img
    x1, y1, x2, y2 = face_box(img, e, face)
    out = []
    for j in range(h):
        row = []
        for i in range(w):
            lo_x, hi_x = sorted((x1 + (x2 - x1) * i / w, x1 + (x2 - x1) * (i + 1) / w))
            lo_y, hi_y = sorted((y1 + (y2 - y1) * j / h, y1 + (y2 - y1) * (j + 1) / h))
            votes = {}
            for yy in range(int(math.floor(lo_y)), max(int(math.floor(lo_y)) + 1, int(math.ceil(hi_y)))):
                for xx in range(int(math.floor(lo_x)), max(int(math.floor(lo_x)) + 1, int(math.ceil(hi_x)))):
                    if 0 <= xx < iw and 0 <= yy < ih and px[yy][xx][3] > 0:
                        k = nearest(px[yy][xx][:3], centers)
                        votes[k] = votes.get(k, 0) + 1
            row.append(max(sorted(votes), key=lambda k: votes[k]) if votes else None)
        out.append(row)
    return out


_NEAREST = {}


def nearest(c, centers):
    key = (c, id(centers))
    hit = _NEAREST.get(key)
    if hit is None:
        hit = min(range(len(centers)), key=lambda i: dist(c, centers[i]))
        _NEAREST[key] = hit
    return hit


def kmeans(colors, k):
    colors = sorted(colors, key=lambda c: 0.3 * c[0] + 0.59 * c[1] + 0.11 * c[2])
    k = min(k, len(set(colors)))
    centers = [colors[int((i + 0.5) * len(colors) / k)] for i in range(k)]
    for _ in range(10):
        groups = [[] for _ in centers]
        for c in colors:
            groups[min(range(len(centers)), key=lambda i: dist(c, centers[i]))].append(c)
        centers = [tuple(sum(c[d] for c in g) / len(g) for d in range(3)) if g else centers[i]
                   for i, g in enumerate(groups)]
    return centers


def dist(a, b):
    return (a[0] - b[0]) ** 2 + (a[1] - b[1]) ** 2 + (a[2] - b[2]) ** 2


def mute(c):
    """Toward the reference palette: less saturation, values kept off pure black/white."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    s *= 0.85
    v = 0.1 + 0.8 * v
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, s, v))


def clean(grid):
    """Merges lone pixels (no equal 4-neighbor) into the most common neighbor."""
    h, w = len(grid), len(grid[0])
    if w < 3 or h < 3:
        return grid
    out = [row[:] for row in grid]
    for y in range(h):
        for x in range(w):
            c = grid[y][x]
            if c is None:
                continue
            nb = [grid[yy][xx] for yy, xx in ((y - 1, x), (y + 1, x), (y, x - 1), (y, x + 1))
                  if 0 <= yy < h and 0 <= xx < w and grid[yy][xx] is not None]
            if len(nb) >= 3 and c not in nb:
                out[y][x] = max(set(nb), key=nb.count)
    return out


# ---------------------------------------------------------------- Painting by rule

def role(name):
    n = (name or "").lower()
    if n.startswith("pupil"):
        return "pupil"
    if n.startswith("eye"):
        return "eye"
    if n.startswith("gill"):
        return "gill"
    if n.startswith(("fin_", "tail_fin", "fin")):
        return "fin"
    if n.startswith("body") or n.startswith("head") or n.startswith("snout"):
        if n.endswith("_top"):
            return "back"
        if n.endswith("_bot"):
            return "belly"
        return "body"
    if n.startswith("jaw") or n.startswith("mouth") or n.startswith("lip"):
        return "jaw"
    return "other"


def dominant(colors):
    """Average of the most common coarse color bin (None for no pixels)."""
    if not colors:
        return None
    bins = {}
    for c in colors:
        k = tuple(v // 24 for v in c)
        bins.setdefault(k, []).append(c)
    best = max(bins.values(), key=len)
    return tuple(sum(c[i] for c in best) / len(best) for i in range(3))


def shade(c, d):
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    v = max(0.05, min(0.97, v + d))
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, s, v))


def face_grid(img, e, face):
    """Original face pixels as rows (None where transparent)."""
    iw, ih, px = img
    x1, y1, x2, y2 = face_box(img, e, face)
    rows = []
    for yy in range(int(min(y1, y2)), int(math.ceil(max(y1, y2)))):
        rows.append([px[yy][xx][:3] if 0 <= xx < iw and 0 <= yy < ih and px[yy][xx][3] else None
                     for xx in range(int(min(x1, x2)), int(math.ceil(max(x1, x2))))])
    return rows


def read_look(img, full):
    """Species colors and marking from the original texture."""
    by_role = {}
    flank_rows_all = []
    for e in full["elements"]:
        r = role(e.get("name"))
        for face in FACES:
            px = [c for row in face_grid(img, e, face) for c in row if c]
            by_role.setdefault((r, face), []).extend(px)
            by_role.setdefault((r, "*"), []).extend(px)
        if r == "body" and not (e.get("name") or "").startswith(("head", "snout")):
            for face in ("east", "west"):
                g = face_grid(img, e, face)
                if len(g) >= 2:
                    flank_rows_all.append(g)

    def pick(*keys):
        for k in keys:
            c = dominant(by_role.get(k, []))
            if c:
                return c
        return (128, 128, 128)

    body = pick(("body", "east"), ("body", "*"), ("other", "*"))
    look = {
        "flank": body,
        "back": pick(("body", "up"), ("back", "*"), ("body", "*"), ("other", "up")),
        "belly": pick(("body", "down"), ("belly", "*"), ("body", "*"), ("other", "down")),
        "fin": pick(("fin", "*"), ("body", "*")),
        "eye": pick(("eye", "*")),
        "pupil": pick(("pupil", "*")),
        "mark": None,
        "pattern": None,
    }
    # Flank by height: 4 bands from belly (0) to back (3), each with a base color and maybe a
    # marking (a second color) laid out as stripes (varies along the body) or spots
    bands = []
    for b in range(BANDS):
        pix, grids = [], []
        for g in flank_rows_all:
            rows = len(g)
            sel = [row for j, row in enumerate(g) if min(BANDS - 1, int((1 - (j + 0.5) / rows) * BANDS)) == b]
            if sel:
                grids.append(sel)
                pix.extend(c for row in sel for c in row if c)
        band = {"base": dominant(pix) or body, "mark": None, "pattern": None}
        if len(pix) >= 12:
            a, c2 = kmeans(pix, 2)
            near_a = sum(1 for c in pix if dist(c, a) <= dist(c, c2))
            if near_a >= len(pix) / 2:
                major, minor, frac = a, c2, 1 - near_a / len(pix)
            else:
                major, minor, frac = c2, a, near_a / len(pix)
            if 0.12 <= frac <= 0.45 and dist(minor, major) > 40 ** 2:
                band["base"], band["mark"] = major, minor
                col_var = row_var = 0.0
                for g in grids:
                    mask = [[1 if c and dist(c, minor) < dist(c, major) else 0 for c in row] for row in g]
                    if mask and mask[0]:
                        cols = [sum(r[i] for r in mask) / len(mask) for i in range(len(mask[0]))]
                        col_var += variance(cols) * len(cols)
                        row_var += variance([sum(r) / len(r) for r in mask]) * len(mask)
                band["pattern"] = "stripes" if col_var > 1.4 * row_var else "spots"
        bands.append(band)
    tops = [face_grid(img, e, "up") for e in full["elements"] if role(e.get("name")) in ("body", "back")]
    look["top"] = grids_look([g for g in tops if g])
    look["bands"] = [{"base": mute(b["base"]), "mark": mute(b["mark"]) if b["mark"] else None,
                      "pattern": b["pattern"]} for b in bands]
    marked = [b for b in look["bands"] if b["mark"]]
    if marked:
        look["mark"], look["pattern"] = marked[0]["mark"], marked[0]["pattern"]
    for k in ("flank", "back", "belly", "fin", "eye", "pupil"):
        look[k] = mute(look[k])
    return look


def variance(xs):
    if not xs:
        return 0.0
    m = sum(xs) / len(xs)
    return sum((x - m) ** 2 for x in xs) / len(xs)


def world_z(e, face, u, w):
    """World z of pixel column u on a side face (east runs +z -> -z, west -z -> +z)."""
    f, t = e["from"][2], e["to"][2]
    span = (t - f) / w
    return t - (u + 0.5) * span if face == "east" else f + (u + 0.5) * span


def face_look(img, src, face):
    """Base color of one original face and maybe a second color laid out as stripes or spots."""
    return grids_look([face_grid(img, src, face)])


def grids_look(grids):
    """Base color of some face pictures and maybe a second color as stripes or spots: the
    most common color group that clearly differs from the base and covers 4-40% of it."""
    pix = [c for g in grids for row in g for c in row if c]
    base = dominant(pix)
    if base is None:
        return None, None, None
    if len(pix) < 9:
        return mute(base), None, None
    centers = kmeans(pix[::max(1, len(pix) // 3000)], 4)
    groups = [[] for _ in centers]
    for c in pix:
        groups[min(range(len(centers)), key=lambda i: dist(c, centers[i]))].append(c)
    cands = [(len(g) / len(pix), i) for i, g in enumerate(groups)
             if g and dist(centers[i], base) > 35 ** 2 and 0.04 <= len(g) / len(pix) <= 0.4]
    if not cands:
        return mute(base), None, None
    minor = centers[max(cands)[1]]
    col_var = row_var = 0.0
    for g in grids:
        mask = [[1 if c and dist(c, minor) < dist(c, base) else 0 for c in row] for row in g]
        if mask and mask[0]:
            col_var += variance([sum(r[i] for r in mask) / len(mask) for i in range(len(mask[0]))])
            row_var += variance([sum(r) / len(r) for r in mask])
    pattern = "stripes" if col_var > 1.8 * row_var and col_var > 0.04 * len(grids) else "spots"
    return mute(base), mute(minor), pattern


def grid_coords(e, face, u, v, w, h):
    """World-aligned integer coordinates of a face pixel (so patterns line up across parts)."""
    f, t = e["from"], e["to"]

    def along(lo, hi, i, n, rev=False):
        x = lo + (i + 0.5) * (hi - lo) / n
        return math.floor(hi - (x - lo) if rev else x)

    if face in ("up", "down"):
        return along(f[0], t[0], u, w), along(f[2], t[2], v, h, face == "down")
    if face in ("east", "west"):
        return along(f[2], t[2], u, w, face == "east"), along(f[1], t[1], v, h, True)
    return along(f[0], t[0], u, w, face == "north"), along(f[1], t[1], v, h, True)


def paint_face(look, img, e, face, w, h):
    r = role(e["name"])
    side = face in ("east", "west")
    out = [[None] * w for _ in range(h)]
    own = own_mark = own_pattern = None
    if r in ("other", "jaw"):
        src = e.get("own") or e["src"]
        own, own_mark, own_pattern = face_look(img, src, face)
        own = own or look["flank"]
    suffix = "".join(ch for ch in (e["name"] or "") if ch.isdigit())
    piece = int(suffix[-2:]) if suffix else 0
    for v in range(h):
        for u in range(w):
            if r == "pupil":
                c = shade(look["pupil"], -0.1)
            elif r == "eye":
                c = look["eye"]
            elif r == "fin":
                c = look["fin"] if piece % 2 == 0 else shade(look["fin"], -0.08)
                if side and v == 0:
                    c = shade(c, 0.08)
            elif r == "gill":
                c = shade(look["flank"], -0.12)
            elif r == "back":
                c = look["back"] if face != "down" else look["flank"]
            elif r == "belly":
                c = look["belly"] if face != "up" else look["flank"]
            elif r == "jaw":
                c = look["belly"] if face in ("down", "east", "west") else own
            elif r == "other":
                c = own if face not in ("up", "down") else shade(own, 0.06 if face == "up" else -0.08)
                if own_mark and w >= 2 and h >= 2:
                    a, b = grid_coords(e, face, u, v, w, h)
                    if own_pattern == "stripes" and a % 3 == 0:
                        c = own_mark
                    elif own_pattern == "spots" and (a + 2 * b) % 5 == 0:
                        c = own_mark
            else:  # body
                if face == "up":
                    base, mark, pat = look["top"]
                    c = base or look["back"]
                    if mark:
                        a, b = grid_coords(e, face, u, v, w, h)
                        if (pat == "stripes" and a % 3 == 0) or (pat == "spots" and (a + 2 * b) % 5 == 0):
                            c = mark
                elif face == "down":
                    c = look["belly"]
                elif not side:
                    c = look["flank"]
                else:
                    band = look["bands"][min(BANDS - 1, int((1 - (v + 0.5) / h) * BANDS))]
                    c = band["base"]
                    if band["mark"]:
                        z = math.floor(world_z(e, face, u, w))
                        if band["pattern"] == "stripes" and z % 3 == 0:
                            c = band["mark"]
                        elif band["pattern"] == "spots" and (z + 2 * v) % 4 == 0:
                            c = band["mark"]
            out[v][u] = tuple(int(x) for x in c)
    return out


# ---------------------------------------------------------------- Model files

def px_size(n):
    return max(1, math.ceil(n - 1e-9))


def face_px(e, face):
    dx, dy, dz = (e["to"][i] - e["from"][i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]


def match_parts(full_old, part_old):
    """Index of the full-model element for each part element and the part's offset."""
    used = set()
    offsets = []
    pairs = []
    for pe in part_old["elements"]:
        psize = [pe["to"][i] - pe["from"][i] for i in range(3)]
        best = None
        for fi, fe in enumerate(full_old["elements"]):
            if fi in used or fe.get("name") != pe.get("name"):
                continue
            fsize = [fe["to"][i] - fe["from"][i] for i in range(3)]
            if all(abs(a - b) < 1e-4 for a, b in zip(psize, fsize)):
                d = tuple(round(pe["from"][i] - fe["from"][i], 4) for i in range(3))
                if best is None or (offsets and d == max(set(offsets), key=offsets.count)):
                    best = (fi, d)
        if best is not None:
            used.add(best[0])
            offsets.append(best[1])
        pairs.append(best)
    common = max(set(offsets), key=offsets.count) if offsets else None
    # Rotated bones (fins) store their elements unrotated: every element differs, no offset
    uniform = common is not None and all(p is not None and p[1] == common for p in pairs)
    return pairs, (common if uniform else None)


def convert(fid, orig, dest):
    full_path = os.path.join(orig, "models", "fish", fid + ".json")
    full = json.load(open(full_path))
    img = png_util.read(os.path.join(orig, "textures", "fish", fid + ".png"))
    part_dir = os.path.join(orig, "models", "fish", fid)
    parts = {}
    if os.path.isdir(part_dir):
        for name in sorted(os.listdir(part_dir)):
            parts[name[:-5]] = json.load(open(os.path.join(part_dir, name)))

    # 1. Snap the full model; remember each new element's source element
    new_full = []
    for e in full["elements"]:
        f, t = snap_box(e["from"], e["to"])
        new_full.append({"name": e.get("name"), "from": f, "to": t,
                         "rotation": snap_rotation(e.get("rotation")), "src": e})
    resolve_best(new_full)

    # 2. Parts: offset copies of the snapped full elements, or snapped in their own frame
    new_parts = {}
    for pname, pm in parts.items():
        pairs, offset = match_parts(full, pm)
        els = []
        for pe, pair in zip(pm["elements"], pairs):
            if offset is not None:
                ne = new_full[pair[0]]
                els.append({"name": ne["name"], "from": [ne["from"][i] + offset[i] for i in range(3)],
                            "to": [ne["to"][i] + offset[i] for i in range(3)],
                            "rotation": shift_rot(ne["rotation"], offset), "src": ne["src"]})
            else:
                f, t = snap_box(pe["from"], pe["to"])
                src = full["elements"][pair[0]] if pair else pe
                els.append({"name": pe.get("name"), "from": f, "to": t,
                            "rotation": snap_rotation(pe.get("rotation")), "src": src,
                            "own": pe})
        if offset is None:
            resolve_best(els)
        new_parts[pname] = els

    # 3. Texture: species colors and marking read from the original, painted by rule
    look = read_look(img, full)
    faces = []
    by_src = {}
    for e in new_full + [x for els in new_parts.values() for x in els]:
        key = (id(e["src"]), tuple(round(e["to"][i] - e["from"][i], 3) for i in range(3)))
        e["uv_key"] = key
        if key in by_src:
            continue
        by_src[key] = True
        for face in FACES:
            dims = face_px(e, face)
            w, h = px_size(dims[0]), px_size(dims[1])
            faces.append((key, face, w, h, paint_face(look, img, e, face, w, h)))

    items = sorted(faces, key=lambda t: (-t[3], -t[2]))
    x = y = shelf = 0
    rects = {}
    for key, face, w, h, pic in items:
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
            for i in range(w):
                canvas[ry + j][rx + i] = pic[j][i] + (255,)

    def element_json(e):
        out = {"name": e["name"], "from": e["from"], "to": e["to"]}
        if e["rotation"]:
            out["rotation"] = e["rotation"]
        fj = {}
        for face in FACES:
            rx, ry, w, h, _ = rects[(e["uv_key"], face)]
            fj[face] = {"uv": [round(rx * 16 / TEX_WIDTH, 4), round(ry * 16 / th, 4),
                               round((rx + w) * 16 / TEX_WIDTH, 4), round((ry + h) * 16 / th, 4)],
                        "texture": "#0"}
        out["faces"] = fj
        return out

    textures = full["textures"]
    model = {"texture_size": [TEX_WIDTH, th], "textures": textures,
             "elements": [element_json(e) for e in new_full],
             "display": display(full.get("display", {}))}
    if "groups" in full:
        model["groups"] = full["groups"]
    if "gui_light" in full:
        model["gui_light"] = full["gui_light"]
    os.makedirs(os.path.join(dest, "models", "item", "fish", fid), exist_ok=True)
    os.makedirs(os.path.join(dest, "textures", "item", "fish"), exist_ok=True)
    json.dump(model, open(os.path.join(dest, "models", "item", "fish", fid + ".json"), "w"),
              indent=1)
    for pname, els in new_parts.items():
        pm = {"texture_size": [TEX_WIDTH, th], "textures": parts[pname]["textures"],
              "elements": [element_json(e) for e in els]}
        json.dump(pm, open(os.path.join(dest, "models", "item", "fish", fid, pname + ".json"), "w"),
                  indent=1)
    png_util.write(os.path.join(dest, "textures", "item", "fish", fid + ".png"), TEX_WIDTH, th,
                   canvas)
    return len(new_full), len(new_parts), th


def shift_rot(r, offset):
    if not r:
        return None
    return {"angle": r["angle"], "axis": r["axis"],
            "origin": [r["origin"][i] + offset[i] for i in range(3)]}


HELD = ("thirdperson_righthand", "thirdperson_lefthand", "firstperson_righthand",
        "firstperson_lefthand", "head")


def display(d):
    """Held and worn at 1:1 with the player's pixels, dropped at the vanilla half size."""
    out = json.loads(json.dumps(d))
    for name in HELD:
        if name in out:
            out[name]["scale"] = [1.0, 1.0, 1.0]
    if "ground" in out:
        out["ground"]["scale"] = [0.5, 0.5, 0.5]
    return out


if __name__ == "__main__":
    orig, dest = sys.argv[1], sys.argv[2]
    ids = sys.argv[3:] or sorted(n[:-5] for n in os.listdir(os.path.join(orig, "models", "fish"))
                                 if n.endswith(".json"))
    for fid in ids:
        print(fid, convert(fid, orig, dest))
