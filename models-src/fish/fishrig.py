"""Third fish rework: new skeletons and bodies after the reference creature packs.

The old rigs (head, jaw, body_1..4, tail, pectoral fins; one thin box per segment) are dropped.
Each fish is rebuilt like the reference swordfish / koi:

  body (torso box + dorsal fin + pelvic fins)
  +- head (head box, snout parts, painted eyes)
  +- tail_1 (box + fins over it) -> tail_2 (box + fins) -> tail_fin (caudal fin plane)
  +- fin_left / fin_right (flat, swept-back pectoral planes)

Four big boxes make the body: head, torso, tail_1, tail_2, split along the old body length, each
as tall as the old body there and about WIDTH x its height wide. Fins keep the old fin outlines
(projected onto the new boxes), side parts (barbels, spikes, lures) ride on the bone at their
length. Texture: the old flank pattern projected onto the new boxes and shaded in rows (fishchunk).

Animations are generated for the new bones: swim, idle, flop, and each extra animation the old rig
had (dart, bite, turn, leap, ...) as a generic move of the same length and mode, with the old
animation events kept (ink, teleport, ...).

Writes, per fish:
  <pack>/models/item/fish/<id>.json, <pack>/models/item/fish/<id>/<bone>.json,
  <pack>/items/fish/<id>/<bone>.json, <pack>/textures/item/fish/<id>.png,
  <content>/rigs/fish/<id>.yml, and a Blockbench preview <preview>/<id>.bbmodel.

Usage: python3 fishrig.py <original_dir> <pack_assets_harbor_dir> <content_dir> <preview_dir> [id ...]
"""
import base64
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "style"))
import fishchunk as fk  # noqa: E402
import fishconv as fc  # noqa: E402
import fishnew as fn  # noqa: E402
import png_util  # noqa: E402

FACES = fc.FACES
TEX_WIDTH = 64
STEP = 2  # animation sample interval (ticks)

# Share of the body length (snout to tail stalk end) per box
SPLIT = (("head", 0.24), ("body", 0.30), ("tail_1", 0.26), ("tail_2", 0.20))


# ---------------------------------------------------------------- Old model reading

def old_parts(orig, fid):
    full = json.load(open(os.path.join(orig, "models", "fish", fid + ".json")))
    img = png_util.read(os.path.join(orig, "textures", "fish", fid + ".png"))
    snapped = []
    for e in full["elements"]:
        f, t = fc.snap_box(e["from"], e["to"])
        snapped.append({"name": e.get("name"), "from": f, "to": t,
                        "rotation": fc.snap_rotation(e.get("rotation")), "src": e})
    parts, eyes = fn.build_groups(snapped)
    for p in parts:
        # Middle fins thin in x but cut into thin z slices read as z planes: lay them in x
        n = (p["name"] or "").lower()
        if p["kind"] == "plane" and p["axis"] != 0 and not n.startswith(("fin_pectoral", "fin_pelvic")):
            f, t = p["from"], p["to"]
            xs = [q["from"][0] for q in p["pieces"]] + [q["to"][0] for q in p["pieces"]]
            if max(xs) - min(xs) <= 1.51 and abs((max(xs) + min(xs)) / 2 - 8) <= 0.3:
                ys = [q["from"][1] for q in p["pieces"]] + [q["to"][1] for q in p["pieces"]]
                zs = [q["from"][2] for q in p["pieces"]] + [q["to"][2] for q in p["pieces"]]
                p.update({"axis": 0, "from": [8, math.floor(min(ys) * 2) / 2, math.floor(min(zs) * 2) / 2],
                          "to": [8, math.ceil(max(ys) * 2) / 2, math.ceil(max(zs) * 2) / 2]})
    return full, img, parts, eyes


def is_trunk(p):
    """A body box on the middle plane, part of the fish's outline."""
    if p["kind"] != "box" or not p.get("body") or p["rotation"]:
        return False
    f, t = p["from"], p["to"]
    return abs((f[0] + t[0]) / 2 - 8) <= 0.3 and t[1] - f[1] >= 2


def profile(trunk):
    """(y0, y1) of the old body at a length z (tallest box there; nearest box past the ends)."""
    def at(z):
        best = None
        for p in trunk:
            if p["from"][2] - 1e-6 <= z <= p["to"][2] + 1e-6:
                h = p["to"][1] - p["from"][1]
                if best is None or h > best[1] - best[0]:
                    best = (p["from"][1], p["to"][1])
        if best is None:
            near = min(trunk, key=lambda p: min(abs(z - p["from"][2]), abs(z - p["to"][2])))
            best = (near["from"][1], near["to"][1])
        return best
    return at


def median(xs):
    xs = sorted(xs)
    return xs[len(xs) // 2]


# ---------------------------------------------------------------- Build (model px, x centred 0)

def build(fid, orig):
    full, img, parts, eyes = old_parts(orig, fid)
    col = fk.species_colors(img, full)
    col["cells"], col["top"] = fk.build_projection(img, full)
    # The belly is never darker than the flank (the reference lights its fish from below too)
    if fn.luminance(col["belly"]) < fn.luminance(col["base"]) + 20:
        col["belly"] = fk.ramp(col["base"])[3]
        col["belly_shade"] = fk.mix(col["base"], col["belly"], 0.6)
    ratio = fk.WIDTH.get(fid, fk.WIDTH_DEFAULT)
    trunk = [p for p in parts if is_trunk(p)]
    if not trunk:
        raise ValueError(fid + ": no body boxes")
    at = profile(trunk)
    zf = min(p["from"][2] for p in trunk)
    zb = max(p["to"][2] for p in trunk)
    length = zb - zf

    # Section bounds on whole units
    bounds, z = [], zf
    for i, (name, share) in enumerate(SPLIT):
        z1 = zb if i == len(SPLIT) - 1 else round(z + length * share)
        bounds.append((name, z, max(z + 1, z1)))
        z = max(z + 1, z1)
    boxes = {}
    for name, z0, z1 in bounds:
        samples = [at(z0 + (k + 0.5) * (z1 - z0) / 8) for k in range(8)]
        h = max(2, round(median([b - a for a, b in samples])))
        yc = median([(a + b) / 2 for a, b in samples])
        boxes[name] = {"z0": z0, "z1": z1, "h": h, "yc": yc}
    # The torso is the biggest; the tail narrows; the head a little under the torso
    tb = boxes["body"]
    tb["h"] = max(tb["h"], boxes["head"]["h"], boxes["tail_1"]["h"])
    boxes["head"]["h"] = min(boxes["head"]["h"], tb["h"])
    boxes["tail_1"]["h"] = min(boxes["tail_1"]["h"], tb["h"] - 1) if tb["h"] > 3 else boxes["tail_1"]["h"]
    boxes["tail_2"]["h"] = max(2, min(boxes["tail_2"]["h"], boxes["tail_1"]["h"] - 1))
    for b in boxes.values():
        b["w"] = max(2, round(b["h"] * ratio))
    tb["w"] = max(tb["w"], boxes["head"]["w"] + 1)
    boxes["head"]["w"] = min(boxes["head"]["w"], tb["w"] - 1)
    boxes["tail_1"]["w"] = min(boxes["tail_1"]["w"], tb["w"] - 1)
    boxes["tail_2"]["w"] = max(2, min(boxes["tail_2"]["w"], boxes["tail_1"]["w"] - 2))
    for b in boxes.values():
        # y on the half grid, the box centred on the old body's middle there
        y0 = round((b["yc"] - b["h"] / 2) * 2) / 2
        b["y0"], b["y1"] = y0, y0 + b["h"]

    out = []  # elements: {bone, name, from, to (px, x centred 0), kind, ...}

    def add_box(bone, name, f, t, body=True, glow=False, src=None, rot=None):
        out.append({"bone": bone, "name": name, "from": f, "to": t, "kind": "box", "body": body,
                    "glow": glow, "rotation": rot, "src": src or {}, "pieces": []})

    for name, b in boxes.items():
        add_box(name, name, [-b["w"] / 2, b["y0"], b["z0"]], [b["w"] / 2, b["y1"], b["z1"]])

    def bone_at(z):
        if z < boxes["head"]["z1"]:
            return "head"
        if z < boxes["body"]["z1"]:
            return "body"
        if z < boxes["tail_1"]["z1"]:
            return "tail_1"
        if z <= zb + 0.01:
            return "tail_2"
        return "tail_fin"

    def box_at(z):
        return boxes.get(bone_at(min(max(z, zf), zb - 0.01)))

    # Old parts onto the new body
    for p in parts:
        n = (p["name"] or "").lower()
        if is_trunk(p) or n.startswith("fin_pectoral"):
            continue
        f = [p["from"][0] - 8, p["from"][1], p["from"][2]]
        t = [p["to"][0] - 8, p["to"][1], p["to"][2]]
        zc = (f[2] + t[2]) / 2
        nb = box_at(zc)
        oy0, oy1 = at(min(max(zc, zf), zb))
        if p["kind"] == "plane":
            if n.startswith("fin_pectoral"):
                continue  # rebuilt below
            if n.startswith("fin_caudal") or zc > zb:
                bone = "tail_fin"
                dy = 0
            else:
                bone = bone_at(zc)
                # Sit the fin on the new outline: dorsal fins on the top, anal/pelvic below
                cy = (f[1] + t[1]) / 2
                dy = nb["y1"] - oy1 if cy >= (oy0 + oy1) / 2 else nb["y0"] - oy0
            cx = (f[0] + t[0]) / 2
            dx = 0 if abs(cx) <= 0.3 else math.copysign(max(0, nb["w"] / 2 - abs(cx) - 0.5), cx)
            q = dict(p)
            q.update({"bone": bone, "from": [f[0] + dx, f[1] + dy, f[2]], "to": [t[0] + dx, t[1] + dy, t[2]],
                      "pieces": [{"from": [pc["from"][0] - 8 + dx, pc["from"][1] + dy, pc["from"][2]],
                                  "to": [pc["to"][0] - 8 + dx, pc["to"][1] + dy, pc["to"][2]]}
                                 for pc in p["pieces"]]})
            if q["rotation"]:
                r = q["rotation"]
                q["rotation"] = {"angle": r["angle"], "axis": r["axis"],
                                 "origin": [r["origin"][0] - 8 + dx, r["origin"][1] + dy, r["origin"][2]]}
            out.append(q)
            continue
        # Boxes: snout pieces and bills on the head, other parts out to the new side
        bone = "head" if zc < boxes["head"]["z1"] or (p.get("body") and zc < zf + 1) else bone_at(zc)
        if bone == "tail_fin":
            bone = "tail_2"
        cx = (f[0] + t[0]) / 2
        hb = boxes[bone]
        dx = 0 if abs(cx) <= 0.3 else math.copysign(max(0, hb["w"] / 2 - (abs(cx) - (t[0] - f[0]) / 2)), cx) \
            if abs(cx) < hb["w"] / 2 else 0
        cy = (f[1] + t[1]) / 2
        dy = 0
        if not p.get("body"):
            dy = (hb["y1"] - oy1) if cy >= (oy0 + oy1) / 2 else (hb["y0"] - oy0)
        q = dict(p)
        q.update({"bone": bone, "from": [f[0] + dx, f[1] + dy, f[2]], "to": [t[0] + dx, t[1] + dy, t[2]]})
        if q["rotation"]:
            r = q["rotation"]
            q["rotation"] = {"angle": r["angle"], "axis": r["axis"],
                             "origin": [r["origin"][0] - 8 + dx, r["origin"][1] + dy, r["origin"][2]]}
        out.append(q)

    # Long middle fins follow the body: cut them where the bones meet
    cuts = [boxes["head"]["z1"], boxes["body"]["z1"], boxes["tail_1"]["z1"]]
    split = []
    for q in out:
        if q["kind"] != "plane" or q.get("axis") != 0 or q["bone"] == "tail_fin" or q.get("rotation"):
            split.append(q)
            continue
        edges = [q["from"][2]] + [c for c in cuts if q["from"][2] < c < q["to"][2]] + [q["to"][2]]
        for za, zb2 in zip(edges, edges[1:]):
            pcs = []
            for pc in q["pieces"]:
                a, b = max(za, pc["from"][2]), min(zb2, pc["to"][2])
                if b > a:
                    pcs.append({"from": [pc["from"][0], pc["from"][1], a], "to": [pc["to"][0], pc["to"][1], b]})
            if not pcs:
                continue
            r = dict(q)
            r.update({"bone": bone_at((za + zb2) / 2), "pieces": pcs,
                      "from": [q["from"][0], min(c["from"][1] for c in pcs), za],
                      "to": [q["to"][0], max(c["to"][1] for c in pcs), zb2]})
            r["from"][1] = math.floor(r["from"][1] * 2) / 2
            r["to"][1] = math.ceil(r["to"][1] * 2) / 2
            split.append(r)
    out[:] = split

    # Pectoral fins: flat planes swept back from the torso's lower side
    old_pec = [p for p in parts if (p["name"] or "").lower().startswith("fin_pectoral")]
    if old_pec:
        span = max(3, round(length * 0.2))
        zlen = max(3, round(length * 0.16))
        z0 = tb["z0"] + 1
        y = round((tb["y0"] + tb["h"] * 0.35) * 2) / 2
        for side, bone in ((1, "fin_right"), (-1, "fin_left")):
            root = side * tb["w"] / 2
            pieces = []
            for k in range(zlen):
                wk = max(1.0, round(span * (1 - 0.6 * k / max(1, zlen - 1))))
                # The tip sweeps back: the outer edge starts further back than the root
                xa, xb = sorted((root, root + side * wk))
                pieces.append({"from": [xa, y, z0 + k], "to": [xb, y, z0 + k + 1]})
            xa, xb = sorted((root, root + side * span))
            out.append({"bone": bone, "name": bone, "from": [xa, y, z0], "to": [xb, y, z0 + zlen],
                        "kind": "plane", "axis": 1, "glow": False, "rotation": None, "pieces": pieces})
    # Eyes on the head's sides (y, z), kept inside the head box
    hb = boxes["head"]
    pupils = [e for e in eyes if (e["name"] or "").lower().startswith("pupil")] or eyes
    eye_pts = []
    for e in pupils[:1]:
        ey = min(max((e["from"][1] + e["to"][1]) / 2, hb["y0"] + 1.5), hb["y1"] - 1)
        ez = min(max((e["from"][2] + e["to"][2]) / 2, hb["z0"] + 1.5), hb["z1"] - 1)
        eye_pts.append((0, ey, ez))
    if not eye_pts:
        eye_pts.append((0, hb["y1"] - 1.5, hb["z0"] + 2))

    pivots = {
        "body": [0, tb["y0"] + tb["h"] / 2, (tb["z0"] + tb["z1"]) / 2],
        "head": [0, hb["y0"] + hb["h"] / 2, hb["z1"]],
        "tail_1": [0, boxes["tail_1"]["y0"] + boxes["tail_1"]["h"] / 2, boxes["tail_1"]["z0"]],
        "tail_2": [0, boxes["tail_2"]["y0"] + boxes["tail_2"]["h"] / 2, boxes["tail_2"]["z0"]],
        "tail_fin": [0, boxes["tail_2"]["y0"] + boxes["tail_2"]["h"] / 2, zb],
        "fin_right": [tb["w"] / 2, round((tb["y0"] + tb["h"] * 0.35) * 2) / 2, tb["z0"] + 1],
        "fin_left": [-tb["w"] / 2, round((tb["y0"] + tb["h"] * 0.35) * 2) / 2, tb["z0"] + 1],
    }
    parents = {"body": None, "head": "body", "tail_1": "body", "tail_2": "tail_1",
               "tail_fin": "tail_2", "fin_right": "body", "fin_left": "body"}
    used = {e["bone"] for e in out}
    bones = [b for b in ("body", "head", "tail_1", "tail_2", "tail_fin", "fin_right", "fin_left") if b in used]
    return {"full": full, "col": col, "elements": out, "eyes": eye_pts, "boxes": boxes,
            "pivots": pivots, "parents": parents, "bones": bones, "zf": zf, "zb": zb}


# ---------------------------------------------------------------- Paint + write models

def to_full(p):
    """Element in old full-model coordinates (x + 8) for the shared painters."""
    q = dict(p)
    q["from"] = [p["from"][0] + 8, p["from"][1], p["from"][2]]
    q["to"] = [p["to"][0] + 8, p["to"][1], p["to"][2]]
    if p.get("pieces"):
        q["pieces"] = [{"from": [c["from"][0] + 8, c["from"][1], c["from"][2]],
                        "to": [c["to"][0] + 8, c["to"][1], c["to"][2]]} for c in p["pieces"]]
    return q


def plane_pixel(q, face, u, v, w, h, ctr):
    """(covered, root fraction, on the outline) for a fin plane pixel."""
    a, b = fn.world(q, face, u, v, w, h)
    ax = q["axis"]
    keys = (2, 1) if ax == 0 else ((0, 2) if ax == 1 else (0, 1))

    def cov(pa, pb):
        pt = {keys[0]: pa, keys[1]: pb}
        return any(all(c["from"][i] - 0.01 <= pt[i] <= c["to"][i] + 0.01 for i in pt) for c in q["pieces"])

    if not cov(a, b):
        return False, 0, False, a, b, False
    f, t = q["from"], q["to"]
    dists = []
    pt = {keys[0]: a, keys[1]: b}
    for i, x in pt.items():
        span = t[i] - f[i]
        if span <= 0:
            continue
        lo_d, hi_d = abs(f[i] - ctr[i]), abs(t[i] - ctr[i])
        frac = (x - f[i]) / span if lo_d <= hi_d else (t[i] - x) / span
        dists.append((abs(hi_d - lo_d), frac))
    frac = max(dists)[1] if dists else 0.5
    edge = not all(cov(a + da, b + db) for da, db in ((1, 0), (-1, 0), (0, 1), (0, -1)))
    # leading edge: the pixel in front of it (-z) is outside the fin
    front = (a - 1, b) if keys[0] == 2 else (a, b - 1)
    leading = edge and not cov(*front)
    return True, frac, edge, a, b, leading


def paint(model):
    col, eyes = model["col"], model["eyes"]
    pics = []
    kp = model.get("koi")
    if kp:
        heads = [e for e in model["elements"] if e["bone"] == "head" and e["kind"] == "box"]
        front = min(heads, key=lambda e: e["from"][2]) if heads else None
    for i, p in enumerate(model["elements"]):
        q = to_full(p)
        if p["kind"] == "plane":
            pv = model["pivots"].get(p["bone"], [0, 0, 0])
            ctr = [8 + pv[0], pv[1], pv[2]] if p["bone"].startswith("fin_") else [8, q["from"][1], q["from"][2]]
            if p["bone"] == "tail_fin":
                ctr = [8, (q["from"][1] + q["to"][1]) / 2, q["from"][2] - 100]
            elif p["axis"] == 0:
                # dorsal / anal: the root is the edge nearest the body's middle height
                b = model["boxes"].get(p["bone"]) or model["boxes"]["body"]
                ctr = [8, (b["y0"] + b["y1"]) / 2, (q["from"][2] + q["to"][2]) / 2]
            for face in fn.plane_faces(q):
                w, h = (max(1, math.ceil(x - 1e-9)) for x in fn.face_dims(q, face))
                if kp:
                    pic = []
                    for v in range(h):
                        row = []
                        for u in range(w):
                            ok, frac, edge, pa, pb, lead = plane_pixel(q, face, u, v, w, h, ctr)
                            row.append(kp.plane(p["bone"], face, u, v, w, h, frac, edge, pa, pb, lead)
                                       if ok else None)
                        pic.append(row)
                    pics.append((i, face, pic))
                    continue
                pics.append((i, face, [[fk.paint_plane(q, face, u, v, w, h, col, ctr) for u in range(w)]
                                       for v in range(h)]))
            continue
        if kp:
            eye = None
            if p["bone"] == "head" and p["name"] == "head" and eyes:
                eye = (eyes[0][1], eyes[0][2])
            for face in FACES:
                w, h = (max(1, math.ceil(x - 1e-9)) for x in fn.face_dims(q, face))
                pic = []
                for v in range(h):
                    row = []
                    for u in range(w):
                        a, b = fn.world(q, face, u, v, w, h)
                        row.append(kp.box(p["bone"], q, face, u, v, w, h, a, b, eye, p is front))
                    pic.append(row)
                pics.append((i, face, pic))
            continue
        own = None
        if not p.get("body") and not p.get("glow") and p.get("src", {}).get("faces"):
            c, _, _ = fc.face_look(model["img"], p["src"], "east")
            own = fn.saturate(c) if c else None
            if own is None or fc.dist(own, col["base"]) < 30 ** 2:
                own = None
        eye_list = eyes if p["bone"] == "head" and p["name"] == "head" else []
        for face in FACES:
            w, h = (max(1, math.ceil(x - 1e-9)) for x in fn.face_dims(q, face))
            pics.append((i, face, [[fk.paint_box(q, face, u, v, w, h, col, eye_list, own) for u in range(w)]
                                   for v in range(h)]))
    pics.sort(key=lambda t: (-len(t[2]), -len(t[2][0])))
    x = y = shelf = 0
    rects = {}
    for i, face, pic in pics:
        h, w = len(pic), len(pic[0])
        if x + w > TEX_WIDTH:
            x, y, shelf = 0, y + shelf, 0
        rects[(i, face)] = (x, y, w, h)
        for j in range(h):
            for k in range(w):
                pass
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
    return rects, canvas, th


def element_json(p, faces_uv, offset):
    out = {"name": p["name"], "from": [round(p["from"][k] + offset[k], 4) for k in range(3)],
           "to": [round(p["to"][k] + offset[k], 4) for k in range(3)]}
    if p.get("rotation"):
        r = p["rotation"]
        out["rotation"] = {"angle": r["angle"], "axis": r["axis"],
                           "origin": [round(r["origin"][k] + offset[k], 4) for k in range(3)]}
    out["faces"] = faces_uv
    return out


def write_models(fid, model, dest):
    rects, canvas, th = paint(model)

    def faces(i):
        fs = {}
        for face in FACES:
            r = rects.get((i, face))
            if r:
                rx, ry, w, h, _ = r
                fs[face] = {"uv": [round(rx * 16 / TEX_WIDTH, 4), round(ry * 16 / th, 4),
                                   round((rx + w) * 16 / TEX_WIDTH, 4), round((ry + h) * 16 / th, 4)],
                            "texture": "#0"}
        return fs

    tex = "harbor:item/fish/" + fid
    textures = {"0": tex, "particle": tex}
    els = model["elements"]
    full = {"texture_size": [TEX_WIDTH, th], "textures": textures,
            "elements": [element_json(p, faces(i), (8, 0, 0)) for i, p in enumerate(els)],
            "display": fc.display(model["full"].get("display", {}))}
    if "gui_light" in model["full"]:
        full["gui_light"] = model["full"]["gui_light"]
    mdir = os.path.join(dest, "models", "item", "fish")
    idir = os.path.join(dest, "items", "fish", fid)
    # Old bone models and item definitions go: the bones are new
    for d in (os.path.join(mdir, fid), idir):
        if os.path.isdir(d):
            for n in os.listdir(d):
                os.remove(os.path.join(d, n))
        os.makedirs(d, exist_ok=True)
    json.dump(full, open(os.path.join(mdir, fid + ".json"), "w"), indent=1)
    for bone in model["bones"]:
        pv = model["pivots"][bone]
        off = (8 - pv[0], 8 - pv[1], 8 - pv[2])
        part = {"texture_size": [TEX_WIDTH, th], "textures": textures,
                "elements": [element_json(p, faces(i), off) for i, p in enumerate(els) if p["bone"] == bone]}
        json.dump(part, open(os.path.join(mdir, fid, bone + ".json"), "w"), indent=1)
        json.dump({"model": {"type": "minecraft:model", "model": "harbor:item/fish/%s/%s" % (fid, bone)}},
                  open(os.path.join(idir, bone + ".json"), "w"), indent=2)
    os.makedirs(os.path.join(dest, "textures", "item", "fish"), exist_ok=True)
    png_util.write(os.path.join(dest, "textures", "item", "fish", fid + ".png"), TEX_WIDTH, th, canvas)
    return rects, canvas, th


# ---------------------------------------------------------------- Animations

def wave(t, length, lag=0.0, cycles=1):
    return math.sin(2 * math.pi * (cycles * t / length - lag))


def tracks(model, kind, length, amp=1.0):
    """{bone: {"rotation": [[x,y,z] per sample], "position": [...]}} for a generic move."""
    n = length // STEP + 1
    bones = model["bones"]
    tb = model["boxes"]["body"]
    out = {b: {"rotation": [[0, 0, 0] for _ in range(n)], "position": [[0, 0, 0] for _ in range(n)]}
           for b in bones}

    def rot(b, i, v):
        if b in out:
            r = out[b]["rotation"][i]
            for k in range(3):
                r[k] += v[k]

    def pos(b, i, v):
        if b in out:
            p = out[b]["position"][i]
            for k in range(3):
                p[k] += v[k]

    for i in range(n):
        t = i * STEP
        if kind in ("swim", "dart", "idle"):
            a = amp * (0.45 if kind == "idle" else (1.6 if kind == "dart" else 1.0))
            cyc = 2 if kind == "dart" and length >= 16 else 1
            rot("body", i, [0, 3 * a * wave(t, length, 0, cyc), 0])
            rot("head", i, [0, -2 * a * wave(t, length, 0, cyc), 0])
            rot("tail_1", i, [0, 12 * a * wave(t, length, 0.15, cyc), 0])
            rot("tail_2", i, [0, 16 * a * wave(t, length, 0.3, cyc), 0])
            rot("tail_fin", i, [0, 20 * a * wave(t, length, 0.45, cyc), 0])
            flap = (8 if kind == "idle" else 14) * wave(t, length, 0.1, cyc * (2 if kind == "idle" else 1))
            rot("fin_right", i, [0, -6 * a * wave(t, length, 0.2, cyc), flap])
            rot("fin_left", i, [0, 6 * a * wave(t, length, 0.2, cyc), -flap])
            if kind == "idle":
                pos("body", i, [0, 0.02 * wave(t, length, 0.25), 0])
                rot("body", i, [1.5 * wave(t, length, 0.5), 0, 0])
        elif kind == "flop":
            lie = (tb["y0"] + tb["h"] / 2 - tb["w"] / 2) / 16
            rot("body", i, [0, 10 * wave(t, length), 90])
            pos("body", i, [0, -lie + 0.06 * abs(wave(t, length)), 0])
            rot("tail_1", i, [0, 25 * wave(t, length, 0.15), 0])
            rot("tail_2", i, [0, 20 * wave(t, length, 0.3), 0])
            rot("tail_fin", i, [0, 15 * wave(t, length, 0.45), 0])
            rot("head", i, [0, -8 * wave(t, length), 0])
        elif kind == "bite":
            k = math.sin(math.pi * min(1, t / max(1, length)))
            rot("head", i, [-12 * k, 0, 0])
            pos("body", i, [0, 0, -0.12 * k])
            rot("tail_1", i, [0, 10 * wave(t, length, 0, 2), 0])
            rot("tail_2", i, [0, 14 * wave(t, length, 0.2, 2), 0])
        elif kind == "turn":
            k = math.sin(math.pi * t / max(1, length))
            rot("body", i, [0, 35 * k, 0])
            rot("tail_1", i, [0, -18 * k, 0])
            rot("tail_2", i, [0, -12 * k, 0])
            rot("head", i, [0, 8 * k, 0])
        elif kind in ("leap", "jump", "rise", "levitate", "glide", "teleport", "bow"):
            k = math.sin(math.pi * t / max(1, length))
            rot("body", i, [-25 * math.cos(math.pi * t / max(1, length)) * k, 0, 0])
            pos("body", i, [0, 0.35 * k, 0])
            rot("tail_1", i, [0, 14 * wave(t, length, 0, 2), 0])
            rot("tail_2", i, [0, 18 * wave(t, length, 0.2, 2), 0])
        else:
            # Any other move: a quick shiver with a flick of the tail
            k = math.sin(math.pi * t / max(1, length))
            rot("body", i, [0, 0, 8 * k * wave(t, length, 0, 3)])
            rot("tail_1", i, [0, 18 * k * wave(t, length, 0.15, 3), 0])
            rot("tail_2", i, [0, 22 * k * wave(t, length, 0.3, 3), 0])
            rot("fin_right", i, [0, 0, 20 * k])
            rot("fin_left", i, [0, 0, -20 * k])
    return out


def old_rig(content, fid):
    import yaml
    path = os.path.join(content, "rigs", "fish", fid + ".yml")
    if not os.path.exists(path):
        return None
    data = yaml.safe_load(open(path))
    return data[0] if data else None


def yml_num(v):
    r = round(v, 3)
    if r == 0:
        r = 0
    s = ("%.3f" % r).rstrip("0").rstrip(".")
    return "0" if s in ("-0", "") else s


def vec(v):
    return "[" + ", ".join(yml_num(x) for x in v) + "]"


def write_rig(fid, model, content):
    old = old_rig(content, fid) or {}
    anims = {"swim": (20, "loop", []), "idle": (40, "loop", []), "flop": (10, "loop", [])}
    for name, a in (old.get("animations") or {}).items():
        anims[name] = (int(a.get("length", 20)), a.get("mode", "loop"), a.get("events") or [])
    for name in ("swim", "idle", "flop"):
        o = (old.get("animations") or {}).get(name)
        if o:
            anims[name] = (int(o.get("length", anims[name][0])), o.get("mode", "loop"), o.get("events") or [])
    pv, par = model["pivots"], model["parents"]
    extent = max(e["to"][2] for e in model["elements"]) - min(e["from"][2] for e in model["elements"])
    lines = ["# fishrig.py가 만든 파일 (models-src/fish). 직접 고치지 말고 다시 생성한다.",
             "# 뼈대: body(몸통) → head / tail_1 → tail_2 → tail_fin, fin_left·fin_right. 회전은 기본 자세에 더하는 도(X → Y → Z), 위치는 pivot에 더하는 블록.",
             "- id: rig/fish/" + fid,
             "  forward: -z",
             "  length: " + yml_num(old.get("length") or extent / 16),
             "  default_animation: swim",
             "  bones:"]
    for b in model["bones"]:
        p = pv[b]
        parent = par[b]
        rel = p if parent is None else [p[k] - pv[parent][k] for k in range(3)]
        rel = [x / 16 for x in rel]
        s = "    - {name: %s" % b
        if parent:
            s += ", parent: %s" % parent
        s += ", pivot: %s, part: {item_model: \"harbor:fish/%s/%s\"}}" % (vec(rel), fid, b)
        lines.append(s)
    lines.append("  animations:")
    for name, (length, mode, events) in anims.items():
        length = max(STEP, length - length % STEP)
        kind = name if name in ("swim", "idle", "flop", "dart", "bite", "turn") else name
        tr = tracks(model, kind, length)
        lines.append("    %s:" % name)
        lines.append("      length: %d" % length)
        lines.append("      mode: %s" % mode)
        if events:
            lines.append("      events:")
            for ev in events:
                lines.append("        - {t: %d, name: %s}" % (min(length, int(ev["t"])), ev["name"]))
        lines.append("      bones:")
        for b in model["bones"]:
            chans = []
            for ch in ("rotation", "position"):
                vals = tr[b][ch]
                if all(abs(x) < 1e-3 for v in vals for x in v):
                    continue
                flat = [x for v in vals for x in v]
                chans.append("          %s: {step: %d, v: [%s]}" % (ch, STEP, ", ".join(yml_num(x) for x in flat)))
            if chans:
                lines.append("        %s:" % b)
                lines += chans
    os.makedirs(os.path.join(content, "rigs", "fish"), exist_ok=True)
    open(os.path.join(content, "rigs", "fish", fid + ".yml"), "w").write("\n".join(lines) + "\n")
    return anims


# ---------------------------------------------------------------- Blockbench preview

def write_preview(fid, model, rects, canvas, th, anims, out_dir):
    import uuid

    def uid(*a):
        return str(uuid.uuid5(uuid.NAMESPACE_URL, "/".join(map(str, a))))

    elements, groups = [], {}
    for i, p in enumerate(model["elements"]):
        faces = {}
        for face in FACES:
            r = rects.get((i, face))
            if r:
                rx, ry, w, h, _ = r
                faces[face] = {"uv": [rx, ry, rx + w, ry + h], "texture": 0}
            else:
                faces[face] = {"uv": [0, 0, 0, 0], "texture": None}
        el = {"name": p["name"], "type": "cube", "uuid": uid(fid, "el", i), "from": p["from"], "to": p["to"],
              "origin": p["rotation"]["origin"] if p.get("rotation") else p["from"],
              "rotation": [0, 0, 0], "faces": faces, "box_uv": False}
        if p.get("rotation"):
            r = p["rotation"]
            el["rotation"] = [r["angle"] if r["axis"] == ax else 0 for ax in "xyz"]
        elements.append(el)
        groups.setdefault(p["bone"], []).append(el["uuid"])

    def node(b):
        kids = list(groups.get(b, []))
        for c in model["bones"]:
            if model["parents"][c] == b:
                kids.append(node(c))
        return {"name": b, "uuid": uid(fid, "g", b), "origin": model["pivots"][b], "rotation": [0, 0, 0],
                "children": kids, "export": True, "isOpen": True, "visibility": True}

    outliner = [node(b) for b in model["bones"] if model["parents"][b] is None]
    raw = png_raw(canvas, TEX_WIDTH, th)
    textures = [{"name": fid + ".png", "id": "0", "width": TEX_WIDTH, "height": th, "uv_width": TEX_WIDTH,
                 "uv_height": th, "uuid": uid(fid, "tex"), "particle": False, "render_mode": "default",
                 "render_sides": "auto", "visible": True, "saved": True, "source": "data:image/png;base64," +
                 base64.b64encode(raw).decode()}]
    animations = []
    for name, (length, mode, _) in anims.items():
        length = max(STEP, length - length % STEP)
        tr = tracks(model, name, length)
        animators = {}
        for b in model["bones"]:
            kfs = []
            for ch in ("rotation", "position"):
                for i, v in enumerate(tr[b][ch]):
                    vv = v if ch == "rotation" else [x * 16 for x in v]
                    kfs.append({"channel": ch, "data_points": [{"x": vv[0], "y": vv[1], "z": vv[2]}],
                                "uuid": uid(fid, name, b, ch, i), "time": i * STEP / 20, "interpolation": "linear"})
            animators[uid(fid, "g", b)] = {"name": b, "type": "bone", "keyframes": kfs}
        animations.append({"uuid": uid(fid, "anim", name), "name": name, "loop": "loop" if mode == "loop" else "once",
                           "length": length / 20, "snapping": 20, "animators": animators})
    project = {"meta": {"format_version": "4.5", "model_format": "free", "box_uv": False}, "name": fid,
               "resolution": {"width": TEX_WIDTH, "height": th}, "elements": elements, "outliner": outliner,
               "textures": textures, "animations": animations}
    os.makedirs(out_dir, exist_ok=True)
    json.dump(project, open(os.path.join(out_dir, fid + ".bbmodel"), "w"), separators=(",", ":"))


def png_raw(px, w, h):
    import struct
    import zlib
    raw = b"".join(b"\0" + b"".join(bytes(p) for p in row) for row in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)
    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)) +
            chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def convert(fid, orig, dest, content, preview):
    import fishref
    model = build(fid, orig)
    if fid in fishref.SPECIES:
        model["koi"] = fishref.Painter(fishref.SPECIES[fid], 0, model["zf"], model["zb"])
    _, model["img"], _, _ = old_parts(orig, fid)
    rects, canvas, th = write_models(fid, model, dest)
    anims = write_rig(fid, model, content)
    write_preview(fid, model, rects, canvas, th, anims, preview)
    return len(model["elements"]), model["bones"], sorted(anims)


if __name__ == "__main__":
    orig, dest, content, preview = sys.argv[1:5]
    for fid in sys.argv[5:]:
        print(fid, convert(fid, orig, dest, content, preview), flush=True)
