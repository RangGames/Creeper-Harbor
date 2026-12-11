"""Second rework of every Creeper Harbor fish, after the bought creature packs the user gave as
the reference (MythicMobs/ModelEngine sea creatures: swordfish, pond koi, crabs, rays...).

What changes against fishnew (the rigs, bones and animations stay as they are):
- Volume: a body box is at least WIDTH x its height wide (round fish ~0.8, deep thin fish less),
  centred on the fish's middle plane, so the fish reads as a fat block of a fish, not a slab.
  Every off-centre piece (pectoral and pelvic fins, spikes, barbels...) moves out by as much as
  the body grew at its length, so nothing gets buried; fins on rotated bones move in their own
  frame.
- Texture: no blotches. Each body face is laid in rows like the reference: a darker back, the
  base flank, one lighter lateral-line row, a cream (or species) belly with a soft shade row
  above it, plus fine per-pixel grain (small value jitter, a few one-step pixels). Markings
  (stripes, spots) and glow parts as before. Eyes are a 2x2 black eye with one white catchlight
  toward the front-top. Fins run from a darker root to a lighter tip with faint ray lines.

Usage: python3 fishchunk.py <original_dir> <pack_assets_harbor_dir> [fish_id ...]
"""
import colorsys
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
from fishstyle import ramp  # noqa: E402

FACES = fc.FACES
TEX_WIDTH = 64
WHITE = (246, 246, 240)

# Body width as a share of its height. Deep, laterally thin species stay thinner.
WIDTH_DEFAULT = 0.8
WIDTH = {
    "blue_tang": 0.55, "yellow_butterflyfish": 0.5, "coral_damselfish": 0.6,
    "silk_mandarinfish": 0.65, "celebration_red_snapper": 0.6, "feast_red_seabream": 0.6,
    "sunken_crown_seabream": 0.6, "ruin_grey_seabream": 0.6, "silver_hatchetfish": 0.45,
    "golden_mahi": 0.6, "oarfish": 0.5, "lighthouse_hairtail": 0.45, "napoleon_wrasse": 0.7,
}


# ---------------------------------------------------------------- Grain

def h01(a, b, salt=0):
    """Stable hash of a pixel position to [0, 1)."""
    n = (a * 73856093) ^ (b * 19349663) ^ (salt * 83492791)
    n = (n ^ (n >> 13)) * 1274126177
    return ((n ^ (n >> 16)) & 0xFFFF) / 65536.0


def grain(c, a, b, amount=0.05):
    """Fine value jitter so a flat face is never one flat color."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    v = max(0, min(1, v + (h01(a, b, 1) - 0.5) * 2 * amount))
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, s, v))


def step(tones, i, a, b):
    """Tone i, one step up or down on a few pixels (the reference's speckle)."""
    r = h01(a, b, 2)
    if r < 0.04:
        i -= 1
    elif r > 0.96:
        i += 1
    return grain(tones[max(0, min(3, i))], a, b, 0.035)


# ---------------------------------------------------------------- Geometry

def widen(parts, ratio):
    """Fattens body boxes around x = 8 and returns growth(z) -> how far each side moved out."""
    grow = []  # (z0, z1, g)
    for p in parts:
        if p["kind"] != "box" or not p.get("body") or p["rotation"]:
            continue
        f, t = p["from"], p["to"]
        w, h = t[0] - f[0], t[1] - f[1]
        if h < 2 or abs((f[0] + t[0]) / 2 - 8) > 0.3:
            continue
        nw = max(w, math.ceil(ratio * h))
        if nw <= w:
            continue
        g = (nw - w) / 2
        p["from"][0], p["to"][0] = 8 - nw / 2, 8 + nw / 2
        grow.append((f[2], t[2], g))

    def growth(z):
        best, bd = 0.0, None
        for z0, z1, g in grow:
            d = 0 if z0 <= z <= z1 else min(abs(z - z0), abs(z - z1))
            if bd is None or d < bd or (d == bd and g > best):
                best, bd = g, d
        return best if bd is not None and bd <= 3 else 0.0

    return growth


def push_out(p, dx):
    if dx == 0:
        return
    p["from"][0] += dx
    p["to"][0] += dx
    r = p.get("rotation")
    if r and "origin" in r:
        r["origin"] = [r["origin"][0] + dx, r["origin"][1], r["origin"][2]]


def flatten_fin(p, root_x, sign):
    """Turns a side fin into a flat horizontal plane out from root_x, swept back (wide in front),
    like the reference's pectoral fins."""
    f, t = p["from"], p["to"]
    z0, z1 = math.floor(f[2] * 2) / 2, math.ceil(t[2] * 2) / 2
    zlen = max(1.0, z1 - z0)
    yc = round((f[1] + t[1]) / 2 * 2) / 2
    span = max(2, math.ceil(zlen * 0.7))
    n = max(1, math.ceil(zlen))
    pieces = []
    for k in range(n):
        za, zb = z0 + k * zlen / n, min(z1, z0 + (k + 1) * zlen / n)
        wk = max(1.0, round(span * (1 - 0.55 * k / max(1, n - 1)) * 2) / 2)
        xa, xb = sorted((root_x, root_x + sign * wk))
        pieces.append({"from": [xa, yc, za], "to": [xb, yc, zb]})
    xa, xb = sorted((root_x, root_x + sign * span))
    p.update({"from": [xa, yc, z0], "to": [xb, yc, z1], "kind": "plane", "axis": 1,
              "rotation": None, "pieces": pieces})


def is_side_fin(p):
    n = (p.get("name") or "").lower()
    return p["kind"] == "plane" and n.startswith("fin_pectoral")


def side_of(p):
    cx = (p["from"][0] + p["to"][0]) / 2
    return 0 if abs(cx - 8) <= 0.3 else (1 if cx > 8 else -1)


# ---------------------------------------------------------------- Painting

def flank(col, frac, tones, a, b):
    """Side pixel by height fraction (0 = top row)."""
    if frac >= 0.74:
        return grain(col["belly"], a, b, 0.03)
    if frac >= 0.64:
        return grain(col["belly_shade"], a, b, 0.03)
    if 0.52 <= frac < 0.64:
        return step(tones, 2, a, b)  # lateral line
    if frac < 0.22:
        return step(tones, 0, a, b)
    return step(tones, 1, a, b)


def paint_box(p, face, u, v, w, h, col, eyes, own):
    a, b = fn.world(p, face, u, v, w, h)
    ai, bi = math.floor(a), math.floor(b)
    side = face in ("east", "west", "north", "south")
    if face in ("east", "west") and p.get("body"):
        for ex, ey, ez in eyes:
            if abs(a - ez) < 1.0 and abs(b - ey) < 1.0 and p["from"][2] <= ez <= p["to"][2] \
                    and p["from"][1] <= ey <= p["to"][1]:
                # Catchlight on the front-top pixel (front = -z)
                if a < ez and b > ey:
                    return WHITE
                return fn.BLACK
    if p["glow"] and col["glow"]:
        tones = ramp(col["glow"])
        return step(tones, 2 if face == "up" else 1, ai, bi)
    tones = ramp(own or col["base"])
    if not p.get("body"):
        frac = (v + 0.5) / h if side else (0.0 if face == "up" else 1.0)
        return step(tones, 2 if frac < 0.3 else (1 if frac < 0.8 else 0), ai, bi)
    if col.get("cells"):
        if face == "down":
            return grain(col["belly"], ai, bi, 0.03)
        if face == "up":
            c = col["top"].get(bi) or col["top"].get(bi - 1) or col["top"].get(bi + 1)
            if c is not None:
                t = tramp(pcol(c))
                return step(t, 1 if 0 < u < w - 1 or w <= 2 else 2, ai, bi)
        elif face in ("east", "west"):
            c = projected(col, ai, bi)
            frac = (v + 0.5) / h
            if h >= 3 and frac >= 0.7:
                return grain(col["belly"], ai, bi, 0.03)
            if h >= 3 and frac >= 0.58 and c is not None and fc.dist(c, col["belly"]) > 60 ** 2:
                c = mix(pcol(c), col["belly"], 0.45)
            if c is not None:
                t = tramp(pcol(c))
                frac = (v + 0.5) / h
                # Light from above: the top row a step lighter, the lowest row a step darker
                return step(t, 2 if v == 0 and h > 2 else (0 if v == h - 1 and h > 2 else 1), ai, bi)
    # Markings ride over the flank, not the belly
    if col["mark"] and face != "down":
        frac = (v + 0.5) / h if side else 0.0
        if frac < 0.64:
            mtones = ramp(col["mark"])
            if col["pattern"] == "stripes" and face in ("east", "west", "up"):
                z = ai if face != "up" else bi
                if col["mark_light"]:
                    if z % 5 == 0:
                        return step(mtones, 2, ai, bi)
                    if z % 5 in (1, 4):
                        return step(tones, 0, ai, bi)
                elif frac < 0.45 and (z + (bi // 2)) % 4 == 0:
                    return step(mtones, 1, ai, bi)
            elif col["pattern"] == "spots" and h01(ai // 2, bi // 2, 5) < 0.12 and (ai + bi) % 2 == 0:
                return step(mtones, 2 if col["mark_light"] else 1, ai, bi)
    if face == "up":
        # The back: darkest along the spine, a step lighter at the edges
        return step(tones, 0 if 0 < u < w - 1 or w <= 2 else 1, ai, bi)
    if face == "down":
        return grain(col["belly"], ai, bi, 0.03)
    return flank(col, (v + 0.5) / h, tones, ai, bi)


def paint_plane(p, face, u, v, w, h, col, fish_center):
    a, b = fn.world(p, face, u, v, w, h)
    ax = p["axis"]
    pt = {2: a, 1: b} if ax == 0 else ({0: a, 2: b} if ax == 1 else {0: a, 1: b})
    if not any(all(q["from"][i] - 0.01 <= pt[i] <= q["to"][i] + 0.01 for i in pt) for q in p["pieces"]):
        return None
    tones = ramp(col["glow"] if p["glow"] and col["glow"] else col["fin"])
    f, t = p["from"], p["to"]
    dists = []
    for i, x in pt.items():
        span = t[i] - f[i]
        if span <= 0:
            continue
        lo_d, hi_d = abs(f[i] - fish_center[i]), abs(t[i] - fish_center[i])
        frac = (x - f[i]) / span if lo_d <= hi_d else (t[i] - x) / span
        dists.append((abs(hi_d - lo_d), frac, i))
    frac = max(dists)[1] if dists else 0.5
    tone = 0 if frac < 0.3 else (1 if frac < 0.75 else 2)
    # Faint ray lines across the fin (every other line along the fin's length a step darker)
    ai, bi = math.floor(a), math.floor(b)
    along = ai if ax != 1 else bi
    if tone > 0 and along % 2 == 0:
        tone -= 1
    return grain(tones[tone], ai, bi, 0.04)


# ---------------------------------------------------------------- Pattern projection

def build_projection(img, full):
    """The original flank pattern as color groups on a 1-unit (z, y) grid.

    The original side faces (body, head, snout, their top/bottom pieces) are sampled at world
    (z, y); their colors are grouped (k-means, then groups closer than a shade step merged so the
    old blotches fold into one color) and each cell takes its most common group, with lone cells
    folded into their neighbours. Returns (cells {(z, y): color}, top {z: color}).
    """
    samples = []
    for e in full["elements"]:
        if fc.role(e.get("name")) not in ("body", "back", "belly", "jaw"):
            continue
        f, t = e["from"], e["to"]
        for face in ("east", "west"):
            if face not in e.get("faces", {}):
                continue
            g = fc.face_grid(img, e, face)
            rows = len(g)
            for j, row in enumerate(g):
                cols = len(row)
                for i, c in enumerate(row):
                    if c is None:
                        continue
                    fz = (i + 0.5) / cols
                    z = t[2] - fz * (t[2] - f[2]) if face == "east" else f[2] + fz * (t[2] - f[2])
                    y = t[1] - (j + 0.5) / rows * (t[1] - f[1])
                    samples.append((z, y, c))
    if len(samples) < 8:
        return {}, {}
    centers = fc.kmeans([c for _, _, c in samples], 6)
    merged = True
    while merged:
        merged = False
        for i in range(len(centers)):
            for j in range(i + 1, len(centers)):
                if fc.dist(centers[i], centers[j]) < 95 ** 2:
                    a, b = centers[i], centers[j]
                    centers[i] = tuple((a[k] + b[k]) / 2 for k in range(3))
                    centers.pop(j)
                    merged = True
                    break
            if merged:
                break
    votes = {}
    for z, y, c in samples:
        gi = min(range(len(centers)), key=lambda i: fc.dist(c, centers[i]))
        votes.setdefault((math.floor(z), math.floor(y)), []).append(gi)
    cell = {k: max(set(v), key=v.count) for k, v in votes.items()}
    # Fold lone cells into their neighbours
    for _ in range(2):
        out = dict(cell)
        for (z, y), gi in cell.items():
            nb = [cell[k] for k in ((z - 1, y), (z + 1, y), (z, y - 1), (z, y + 1)) if k in cell]
            if nb and gi not in nb:
                out[(z, y)] = max(set(nb), key=nb.count)
        cell = out
    colors = {k: tuple(int(x) for x in centers[gi]) for k, gi in cell.items()}
    top = {}
    for (z, y), c in colors.items():
        if z not in top or y > top[z][0]:
            top[z] = (y, c)
    return colors, {z: c for z, (y, c) in top.items()}


def projected(col, z, y):
    cells = col.get("cells")
    if not cells:
        return None
    c = cells.get((z, y))
    if c is None:
        for dz, dy in ((0, -1), (0, 1), (-1, 0), (1, 0), (0, -2), (0, 2)):
            c = cells.get((z + dz, y + dy))
            if c is not None:
                break
    return c


# ---------------------------------------------------------------- Convert

def tramp(c):
    """ramp(), but near-white and near-black colors shade by a small step only."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    if s < 0.15:
        def sv(dv):
            return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, s, max(0, min(1, v + dv))))
        return [sv(-0.08), c, sv(0.05), sv(0.09)]
    return ramp(c)


def pcol(c):
    """A projected color: species colors a little livelier, white and black kept as they are."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    if s < 0.15:
        return tuple(int(x) for x in c)
    return calm(fn.saturate(c, 1.2))


def mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def calm(c, k=0.85):
    """Back off fishnew's extra saturation toward the reference's natural colors."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, s * k, v))


def species_colors(img, full):
    col = fn.species_colors(img, full)
    for k in ("base", "fin", "mark", "glow"):
        if col[k]:
            col[k] = calm(col[k])
    # The row above the belly: halfway between the flank and the belly, not a peach band
    col["belly_shade"] = mix(col["base"], col["belly"], 0.6)
    return col


def convert(fid, orig, dest):
    full = json.load(open(os.path.join(orig, "models", "fish", fid + ".json")))
    img = png_util.read(os.path.join(orig, "textures", "fish", fid + ".png"))
    part_dir = os.path.join(orig, "models", "fish", fid)
    parts_old = {n[:-5]: json.load(open(os.path.join(part_dir, n))) for n in sorted(os.listdir(part_dir))} \
        if os.path.isdir(part_dir) else {}
    col = species_colors(img, full)
    col["cells"], col["top"] = build_projection(img, full)
    ratio = WIDTH.get(fid, WIDTH_DEFAULT)

    snapped = []
    for e in full["elements"]:
        f, t = fc.snap_box(e["from"], e["to"])
        snapped.append({"name": e.get("name"), "from": f, "to": t,
                        "rotation": fc.snap_rotation(e.get("rotation")), "src": e})

    owner, offsets, own_frames = {}, {}, {}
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

    by_owner = {}
    for i, e in enumerate(snapped):
        by_owner.setdefault(owner.get(i, "_"), []).append(e)
    full_parts, eyes, part_of = [], [], []
    for pname in sorted(by_owner):
        ps, ey = fn.build_groups(by_owner[pname])
        full_parts += ps
        part_of += [pname] * len(ps)
        eyes += ey

    # Eye points (before widening: the eye sits on the old head side; only y and z are used)
    pupils = [e for e in eyes if (e["name"] or "").lower().startswith("pupil")] or eyes
    eye_pts = [(0, (e["from"][1] + e["to"][1]) / 2, (e["from"][2] + e["to"][2]) / 2) for e in pupils]

    growth = widen(full_parts, ratio)
    for p in full_parts:
        if p.get("body") and p["kind"] == "box" and not p["rotation"] and abs((p["from"][0] + p["to"][0]) / 2 - 8) <= 0.3:
            continue
        s = side_of(p)
        if s:
            push_out(p, s * growth((p["from"][2] + p["to"][2]) / 2))
    body_boxes = [p for p in full_parts if p["kind"] == "box" and p.get("body") and not p["rotation"]]

    def half_at(z):
        best = None
        for b in body_boxes:
            if b["from"][2] <= z <= b["to"][2]:
                w = (b["to"][0] - b["from"][0]) / 2
                best = w if best is None else max(best, w)
        return best or 1.0

    for p in full_parts:
        if is_side_fin(p):
            s = side_of(p) or (1 if "right" in p["name"] else -1)
            z = p["from"][2] + 0.5
            flatten_fin(p, 8 + s * (half_at(z) - 0.5), s)
    boxes = [p for p in full_parts if p["kind"] == "box"]
    fc.resolve_best(boxes)
    allf, allt = fn.union(snapped)
    center = [(allf[i] + allt[i]) / 2 for i in range(3)]

    # Own-frame parts (rotated bones): out by the growth where the bone sits in the full model
    own_parts = {}
    for pname, els in own_frames.items():
        ps, _ = fn.build_groups(els)
        same = [e for e in snapped if (e["name"] or "").startswith(pname)]
        zc = sum((e["from"][2] + e["to"][2]) / 2 for e in same) / len(same) if same else center[2]
        g = growth(zc)
        sign = 1 if "right" in pname else (-1 if "left" in pname else 0)
        for p in ps:
            if is_side_fin(p) and sign:
                flatten_fin(p, 8 + sign * g, sign)
            else:
                push_out(p, sign * g)
        fc.resolve_best([p for p in ps if p["kind"] == "box"])
        own_parts[pname] = ps

    pics = []

    def paint_part(p, key, ctr, eye_list):
        if p["kind"] == "plane":
            for face in fn.plane_faces(p):
                w, h = (max(1, math.ceil(x - 1e-9)) for x in fn.face_dims(p, face))
                pics.append((key, face, [[paint_plane(p, face, u, v, w, h, col, ctr) for u in range(w)]
                                         for v in range(h)]))
            return
        own = None
        if not p.get("body") and not p["glow"]:
            src = p["src"]
            c, _, _ = fc.face_look(img, src, "east") if "faces" in src else (None, None, None)
            own = fn.saturate(c) if c else None
            if own is None or fc.dist(own, col["base"]) < 30 ** 2:
                own = None
        for face in FACES:
            w, h = (max(1, math.ceil(x - 1e-9)) for x in fn.face_dims(p, face))
            pics.append((key, face, [[paint_box(p, face, u, v, w, h, col, eye_list, own) for u in range(w)]
                                     for v in range(h)]))

    for i, p in enumerate(full_parts):
        paint_part(p, ("full", i), center, eye_pts)
    for pname, ps in own_parts.items():
        f, t = fn.union([q for p in ps for q in p["pieces"]]) if ps else ([8, 8, 8], [8, 8, 8])
        ctr = [8, (f[1] + t[1]) / 2, (f[2] + t[2]) / 2]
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


def convert_special(fid, orig, dest):
    """Rays and jellyfish keep fishspecial's shapes, painted the new way: calmer colors and
    a fine speckle in place of the blotches."""
    import fishspecial as fs

    def speckle(a, b):
        r = h01(a, b, 2)
        return -1 if r < 0.05 else (1 if r > 0.95 else 0)

    base_colors = fn.species_colors
    fs.blotch = speckle
    fn.species_colors = lambda img, full: species_colors_from(base_colors, img, full)
    try:
        return fs.write(fid, orig, dest, "ray" if fid in fs.RAYS else "jelly")
    finally:
        fn.species_colors = base_colors


def species_colors_from(base_colors, img, full):
    col = base_colors(img, full)
    for k in ("base", "fin", "mark", "glow"):
        if col[k]:
            col[k] = calm(col[k])
    col["belly_shade"] = mix(col["base"], col["belly"], 0.6)
    return col


if __name__ == "__main__":
    import fishspecial as _fs
    orig, dest = sys.argv[1], sys.argv[2]
    ids = sys.argv[3:] or sorted(n[:-5] for n in os.listdir(os.path.join(orig, "models", "fish"))
                                 if n.endswith(".json"))
    for fid in ids:
        if fid in _fs.RAYS or fid in _fs.JELLIES:
            print(fid, convert_special(fid, orig, dest), flush=True)
        else:
            print(fid, convert(fid, orig, dest), flush=True)
