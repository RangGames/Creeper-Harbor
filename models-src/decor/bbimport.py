"""Turns a Blockbench free model (.bbmodel) into a Harbor furniture model of a given world size.

The model is fitted to a width (x) in blocks; height and depth keep the model's proportions
(rotated parts would bend under an uneven scale), and the depth must fit the given depth. Item models only allow coordinates within
-16..32, so the elements are shrunk into that range and the furniture entry's scale brings the
piece back to full size. The floor is the lowest corner of any element (rotated ones included).

Textures embedded in the .bbmodel are written to textures/item/decor/ex/: large ones are halved
until they are at most `max_width` wide, and every size is padded to a multiple of 16 so the item
atlas keeps its mipmaps.

Inverted cubes (from > to on an axis, Blockbench's inside-out boxes used for black outlines behind
letters) do not exist in item models: each of their faces becomes a plane at the face's stored
coordinate, still facing its own direction, with its texture mirrored along the inverted axes. The
same picture as in Blockbench. Faces whose uv points outside their texture are dropped (the game
would sample the neighbouring atlas sprite).

The element layout is kept as drawn: hand-made models layer decals on
coplanar faces on purpose (the logo's letter plates sit on black blocks), so no faces are moved.

Usage: python3 bbimport.py <model.bbmodel> <out assets/harbor dir> <id> <width blocks> <depth blocks> [--flat]
--flat turns off the game's side shading (every face as bright as the top), for pieces that glow.
Prints the furniture.yml numbers (scale, offset_y, width, height).
"""
import base64
import json
import math
import os
import struct
import sys
import zlib

sys.path.insert(0, os.path.dirname(__file__))
sys.path.insert(0, os.path.join(os.path.dirname(__file__), "..", "ship"))
import boatgen  # noqa: E402  (read_png)
import decorgen  # noqa: E402  (shrink_overlaps, display)

MAX_WIDTH = 2048


def png_bytes(px):
    h, w = len(px), len(px[0])
    raw = b"".join(b"\x00" + b"".join(bytes(c) for c in row) for row in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


def halve(px):
    """2x2 box filter, alpha weighted."""
    h, w = len(px) // 2, len(px[0]) // 2
    out = []
    for y in range(h):
        row = []
        for x in range(w):
            cs = [px[2 * y + j][2 * x + i] for j in (0, 1) for i in (0, 1)]
            a = sum(c[3] for c in cs)
            if a == 0:
                row.append((0, 0, 0, 0))
            else:
                row.append(tuple(int(sum(c[k] * c[3] for c in cs) / a) for k in range(3)) + (a // 4,))
        out.append(row)
    return out


def pad16(px):
    h, w = len(px), len(px[0])
    W, H = -(-w // 16) * 16, -(-h // 16) * 16
    return [list(row) + [(0, 0, 0, 0)] * (W - w) for row in px] + [[(0, 0, 0, 0)] * W for _ in range(H - h)]


def turn(pts, rot, origin):
    """Blockbench rotation (degrees about x, y, z, applied in that order) about an origin."""
    for ax in range(3):
        a = (rot or [0, 0, 0])[ax]
        if not a:
            continue
        c, s = math.cos(math.radians(a)), math.sin(math.radians(a))
        res = []
        for p in pts:
            q = [p[i] - origin[i] for i in range(3)]
            i, j = [(1, 2), (2, 0), (0, 1)][ax]
            q[i], q[j] = q[i] * c - q[j] * s, q[i] * s + q[j] * c
            res.append(tuple(q[k] + origin[k] for k in range(3)))
        pts = res
    return pts


def parents(bb):
    """Element uuid -> its groups' (rotation, origin), innermost first."""
    groups = {g["uuid"]: g for g in bb.get("groups", [])}
    out = {}

    def walk(nodes, chain):
        for n in nodes:
            if isinstance(n, str):
                out[n] = list(reversed(chain))
            else:
                g = groups.get(n.get("uuid"), n)
                walk(n.get("children", []), chain + [(g.get("rotation"), g.get("origin") or [0, 0, 0])])

    walk(bb.get("outliner", []), [])
    return out


def resolve(e, chain):
    """Folds the groups' rotations into the element. Returns (from, to, rotation, origin) where the
    rotation is the element's own when the groups add none, or None when they cancel it (the
    element is then only moved)."""
    f, t = list(e["from"]), list(e["to"])
    rot, origin = e.get("rotation") or [0, 0, 0], e.get("origin") or [0, 0, 0]
    if not any(any(r or [0]) for r, _ in chain):
        return f, t, rot, origin
    total = [rot[i] + sum((r or [0, 0, 0])[i] for r, _ in chain) for i in range(3)]
    if any(abs(a) > 1e-6 for a in total):
        raise ValueError("group rotation that does not cancel the element's is not supported")
    # Rotations cancel: the element moves by where its centre ends up
    c = [(f[i] + t[i]) / 2 for i in range(3)]
    q = turn([tuple(c)], rot, origin)
    for r, o in chain:
        q = turn(q, r, o)
    d = [q[0][i] - c[i] for i in range(3)]
    return [f[i] + d[i] for i in range(3)], [t[i] + d[i] for i in range(3)], [0, 0, 0], origin


def corners(f, t, rot, origin):
    pts = [(x, y, z) for x in (f[0], t[0]) for y in (f[1], t[1]) for z in (f[2], t[2])]
    return turn(pts, rot, origin)


def main(path, out, ident, width_blocks, depth_blocks, flat=False):
    bb = json.load(open(path, encoding="utf-8"))
    tex_dir = os.path.join(out, "textures/item/decor/ex")
    os.makedirs(tex_dir, exist_ok=True)
    # Textures: decode, shrink, pad, write; uv scale per texture (bbmodel uv units -> 0..16)
    texs = []
    for i, t in enumerate(bb["textures"]):
        data = base64.b64decode(t["source"].split(",", 1)[1])
        tmp = os.path.join(tex_dir, f"_{ident}_{i}.png")
        open(tmp, "wb").write(data)
        px = boatgen.read_png(tmp)
        os.remove(tmp)
        uw, uh = t.get("uv_width", len(px[0])), t.get("uv_height", len(px))
        while len(px[0]) > MAX_WIDTH:
            px = halve(px)
        w, h = len(px[0]), len(px)
        px = pad16(px)
        name = f"{ident}_{i}"
        open(os.path.join(tex_dir, name + ".png"), "wb").write(png_bytes(px))
        # Pixel position of a uv value is uv * (w / uw); padded size gives the 0..16 range
        texs.append({"ref": "harbor:item/decor/ex/" + name, "sx": w / uw * 16 / len(px[0]),
                     "sy": h / uh * 16 / len(px)})
    chains = parents(bb)
    els = []
    for e in bb["elements"]:
        if e.get("type", "cube") != "cube" or not e.get("export", True):
            continue
        f, t, rot, origin = resolve(e, chains.get(e.get("uuid"), []))
        els.append(dict(e, **{"from": f, "to": t, "rotation": rot, "origin": origin}))
    # World bounds (rotations included)
    pts = [p for e in els for p in corners(e["from"], e["to"], e["rotation"], e["origin"])]
    lo = [min(p[i] for p in pts) for i in range(3)]
    hi = [max(p[i] for p in pts) for i in range(3)]
    size = [hi[i] - lo[i] for i in range(3)]
    k = 48.0 / max(size[0], size[1] * 48.0 / 32.0, 1e-6)  # fit into the item model range
    world = width_blocks * 16.0 / (size[0] * k)  # furniture scale (model units -> world units)
    kz = k
    if size[2] * k * world / 16 > depth_blocks + 1e-6:
        raise ValueError(f"depth {size[2] * k * world / 16:.2f} above {depth_blocks}")
    if world > 4.0:
        raise ValueError(f"scale {world:.2f} above 4")

    def tx(p):
        return [8 + (p[0] - (lo[0] + hi[0]) / 2) * k, (p[1] - lo[1]) * k, 8 + (p[2] - (lo[2] + hi[2]) / 2) * kz]

    elements = []
    boxes = []
    face_axis = {"north": 2, "south": 2, "west": 0, "east": 0, "down": 1, "up": 1}
    face_uv_axes = {"north": (0, 1), "south": (0, 1), "west": (2, 1), "east": (2, 1), "up": (0, 2), "down": (0, 2)}
    for e in els:
        f, t = tx(e["from"]), tx(e["to"])
        lo_e = [min(f[i], t[i]) for i in range(3)]
        hi_e = [max(f[i], t[i]) for i in range(3)]
        inv = [e["from"][i] > e["to"][i] for i in range(3)]
        r = e.get("rotation") or [0, 0, 0]
        axes = [i for i in range(3) if r[i]]
        rot = None
        if axes:
            ax = axes[0]
            rot = {"angle": r[ax], "axis": "xyz"[ax], "origin": tx(e.get("origin", [0, 0, 0]))}
        faces = {}
        for d, fd in e.get("faces", {}).items():
            ti = fd.get("texture")
            if ti is None or ti is False:
                continue
            tt = texs[ti]
            u = fd["uv"]
            uv = [round(u[0] * tt["sx"], 4), round(u[1] * tt["sy"], 4), round(u[2] * tt["sx"], 4),
                  round(u[3] * tt["sy"], 4)]
            if any(inv):
                ua, va = face_uv_axes[d]
                if inv[ua]:
                    uv = [uv[2], uv[1], uv[0], uv[3]]
                if inv[va]:
                    uv = [uv[0], uv[3], uv[2], uv[1]]
            if min(uv) < -1e-6 or max(uv) > 16 + 1e-6:
                continue  # points outside its texture (the game would show another sprite)
            face = {"uv": uv, "texture": f"#{ti}"}
            if fd.get("rotation"):
                face["rotation"] = fd["rotation"]
            faces[d] = face
        if not faces:
            continue
        if any(inv):
            # Inside-out box: one plane per face at its stored coordinate
            for d, face in faces.items():
                ax = face_axis[d]
                at = (t if d in ("east", "up", "south") else f)[ax]
                a, b = list(lo_e), list(hi_e)
                a[ax] = b[ax] = at
                fe = {"name": f"{e.get('name', 'cube')}_{d}", "from": a, "to": b, "faces": {d: face}}
                if flat:
                    fe["shade"] = False
                if rot:
                    fe["rotation"] = dict(rot)
                elements.append(fe)
                boxes.append({"from": a, "to": b, "rot": rot})
        else:
            fe = {"name": e.get("name", "cube"), "from": lo_e, "to": hi_e, "faces": faces}
            if flat:
                fe["shade"] = False
            if rot:
                fe["rotation"] = rot
            elements.append(fe)
            boxes.append({"from": lo_e, "to": hi_e, "rot": rot})
    for fe, b in zip(elements, boxes):
        fe["from"] = [round(v, 4) for v in b["from"]]
        fe["to"] = [round(v, 4) for v in b["to"]]
        for v in fe["from"] + fe["to"]:
            if v < -16 or v > 32:
                raise ValueError(f"{fe['name']} out of range: {fe['from']} {fe['to']}")
        if "rotation" in fe:
            fe["rotation"]["origin"] = [round(v, 4) for v in fe["rotation"]["origin"]]
    textures = {str(i): t["ref"] for i, t in enumerate(texs)}
    textures["particle"] = texs[0]["ref"]
    model = {"textures": textures, "elements": elements,
             "display": decorgen.display(type("M", (), {"boxes": [{"to": e["to"]} for e in elements]})())}
    os.makedirs(os.path.join(out, "models/item/decor"), exist_ok=True)
    os.makedirs(os.path.join(out, "items/decor"), exist_ok=True)
    with open(os.path.join(out, f"models/item/decor/{ident}.json"), "w", newline="\n") as fh:
        json.dump(model, fh, separators=(",", ":"))
    with open(os.path.join(out, f"items/decor/{ident}.json"), "w", newline="\n") as fh:
        json.dump({"model": {"type": "minecraft:model", "model": f"harbor:item/decor/{ident}"}}, fh, indent=2)
        fh.write("\n")
    height = size[1] * k * world / 16
    print(json.dumps({"scale": round(world, 4), "offset_y": round(8 * world / 16, 4),
                      "width_blocks": width_blocks, "depth_blocks": depth_blocks,
                      "height_blocks": round(height, 3), "elements": len(elements),
                      "textures": [(t["ref"]) for t in texs]}, indent=1))


if __name__ == "__main__":
    args = [a for a in sys.argv[1:] if a != "--flat"]
    main(args[0], args[1], args[2], float(args[3]), float(args[4]), flat="--flat" in sys.argv)
