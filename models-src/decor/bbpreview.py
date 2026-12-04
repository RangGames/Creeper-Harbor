"""Picture of furniture models for side-by-side review, with a player figure for scale.

    python3 bbpreview.py <out.png> <model> [<model> ...] [--no-player] [--scale N] [--texture]

A model is a Blockbench .bbmodel (textures embedded) or a Java model .json (textures looked up
next to it by name). Each model becomes one row of views: front-left, front-right, back and
top-down. Faces get the game's flat face shading (top 1.0, north/south 0.8, east/west 0.6,
bottom 0.5). The player (1.8 blocks tall, 28.8 units) stands to the right of the model.
"""
import base64
import json
import math
import os
import struct
import sys
import zlib

BG = (40, 40, 48)


# ------------------------------------------------------------------------------- png io


def read_png(data):
    w = h = 0
    ct = 6
    depth = 8
    idat = b""
    pal = []
    trns = b""
    i = 8
    while i < len(data):
        n = struct.unpack(">I", data[i:i + 4])[0]
        t = data[i + 4:i + 8]
        c = data[i + 8:i + 8 + n]
        if t == b"IHDR":
            w, h, depth, ct = struct.unpack(">IIBB", c[:10])
        elif t == b"PLTE":
            pal = [tuple(c[j:j + 3]) for j in range(0, len(c), 3)]
        elif t == b"tRNS":
            trns = c
        elif t == b"IDAT":
            idat += c
        i += 12 + n
    raw = zlib.decompress(idat)
    ch = {0: 1, 2: 3, 3: 1, 4: 2, 6: 4}[ct]
    bpp = max(1, ch * depth // 8)
    stride = (w * ch * depth + 7) // 8
    rows, prev, p = [], bytearray(stride), 0
    for _ in range(h):
        f = raw[p]
        line = bytearray(raw[p + 1:p + 1 + stride])
        p += 1 + stride
        for x in range(stride):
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
        row = []
        for x in range(w):
            if ct == 3:
                if depth == 8:
                    k = line[x]
                else:
                    per = 8 // depth
                    k = (line[x // per] >> (8 - depth * (x % per + 1))) & ((1 << depth) - 1)
                r, g, b_ = pal[k]
                a = trns[k] if k < len(trns) else 255
                row.append((r, g, b_, a))
            elif ct == 6:
                row.append(tuple(line[x * 4:x * 4 + 4]))
            elif ct == 2:
                row.append(tuple(line[x * 3:x * 3 + 3]) + (255,))
            elif ct == 4:
                row.append((line[x * 2],) * 3 + (line[x * 2 + 1],))
            else:
                row.append((line[x],) * 3 + (255,))
        rows.append(row)
    return rows


def write_png(path, rows):
    h, w = len(rows), len(rows[0])
    raw = b"".join(b"\0" + bytes(v for px in r for v in px[:3]) for r in rows)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xffffffff)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 2, 0, 0, 0))
                + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


# ------------------------------------------------------------------------------- loading


def rot_point(p, origin, rx, ry, rz):
    x, y, z = (p[i] - origin[i] for i in range(3))
    # Blockbench applies Z, then Y, then X (extrinsic X·Y·Z on the vector)
    for axis, ang in (("z", rz), ("y", ry), ("x", rx)):
        if not ang:
            continue
        a = math.radians(ang)
        c, s = math.cos(a), math.sin(a)
        if axis == "x":
            y, z = y * c - z * s, y * s + z * c
        elif axis == "y":
            x, z = x * c + z * s, -x * s + z * c
        else:
            x, y = x * c - y * s, x * s + y * c
    return (x + origin[0], y + origin[1], z + origin[2])


def load_bbmodel(path):
    m = json.load(open(path, encoding="utf-8"))
    res = m.get("resolution", {"width": 16, "height": 16})
    texs = []
    for t in m.get("textures", []):
        src = t.get("source", "")
        px = read_png(base64.b64decode(src.split(",", 1)[1])) if src.startswith("data:") else None
        uw = t.get("uv_width") or res["width"]
        uh = t.get("uv_height") or res["height"]
        texs.append((px, uw, uh))
    by_uuid = {e["uuid"]: e for e in m.get("elements", []) if "uuid" in e}
    # group rotations from the outliner
    group_of = {}

    def walk(nodes, chain):
        for n in nodes:
            if isinstance(n, str):
                group_of[n] = chain
            elif isinstance(n, dict):
                r = n.get("rotation", [0, 0, 0])
                walk(n.get("children", []), chain + ([(n.get("origin", [0, 0, 0]), r)] if any(r) else []))

    walk(m.get("outliner", []), [])
    cubes = []
    for uid, e in by_uuid.items():
        if e.get("visibility") is False or "from" not in e:
            continue
        infl = e.get("inflate", 0) or 0
        lo = [e["from"][i] - infl for i in range(3)]
        hi = [e["to"][i] + infl for i in range(3)]
        rots = [(e.get("origin", [0, 0, 0]), e.get("rotation", [0, 0, 0]))] + list(reversed(group_of.get(uid, [])))
        faces = {}
        for f, d in e.get("faces", {}).items():
            ti = d.get("texture")
            if ti is None or ti is False or ti >= len(texs) or texs[ti][0] is None:
                continue
            px, uw, uh = texs[ti]
            sx, sy = len(px[0]) / uw, len(px) / uh
            u = d["uv"]
            faces[f] = (px, [u[0] * sx, u[1] * sy, u[2] * sx, u[3] * sy], d.get("rotation", 0))
        cubes.append((lo, hi, rots, faces))
    return cubes


def load_json(path):
    m = json.load(open(path, encoding="utf-8"))
    folder = os.path.dirname(path)
    tw, th = m.get("texture_size", [16, 16])
    tex = {}
    for k, v in m.get("textures", {}).items():
        p = os.path.join(folder, v.split("/")[-1] + ".png")
        if os.path.exists(p):
            tex["#" + k] = read_png(open(p, "rb").read())
    cubes = []
    for e in m.get("elements", []):
        rots = []
        r = e.get("rotation")
        if r and r.get("angle"):
            ang = [0, 0, 0]
            ang["xyz".index(r["axis"])] = r["angle"]
            rots.append((r["origin"], ang))
        faces = {}
        for f, d in e.get("faces", {}).items():
            px = tex.get(d.get("texture"))
            if not px:
                continue
            sx, sy = len(px[0]) / 16 * 16 / tw, len(px) / 16 * 16 / th
            u = d.get("uv", [0, 0, 16, 16])
            faces[f] = (px, [u[0] * tw / 16 * sx, u[1] * th / 16 * sy, u[2] * tw / 16 * sx, u[3] * th / 16 * sy],
                        d.get("rotation", 0))
        cubes.append((e["from"], e["to"], rots, faces))
    return cubes


def player_cubes(x0):
    """Plain player figure (Steve colours) standing at x0, centred on z = 8."""
    skin, shirt, pants, hair, shoe = (198, 150, 120), (60, 160, 170), (60, 60, 140), (70, 45, 30), (80, 80, 80)
    z = 8
    parts = [((x0 + 4, 24, z - 4), (x0 + 12, 32, z + 4), skin), ((x0 + 3.9, 30, z - 4.1), (x0 + 12.1, 32.1, z + 4.1), hair),
             ((x0 + 4, 12, z - 2), (x0 + 12, 24, z + 2), shirt), ((x0, 12, z - 2), (x0 + 4, 24, z + 2), skin),
             ((x0 + 12, 12, z - 2), (x0 + 16, 24, z + 2), skin), ((x0 + 4, 0, z - 2), (x0 + 12, 12, z + 2), pants),
             ((x0 + 4, 0, z - 2.05), (x0 + 12, 1.5, z + 2.05), shoe)]
    return [(lo, hi, [], {f: ("solid", col) for f in ("north", "south", "east", "west", "up", "down")}) for lo, hi, col in parts]


# ------------------------------------------------------------------------------- render

FACE = {
    # face: (corner fn, u axis, v axis, normal) with the corner at the face's top-left seen from outside
    "north": (lambda lo, hi: (hi[0], hi[1], lo[2]), (-1, 0, 0), (0, -1, 0), (0, 0, -1)),
    "south": (lambda lo, hi: (lo[0], hi[1], hi[2]), (1, 0, 0), (0, -1, 0), (0, 0, 1)),
    "east": (lambda lo, hi: (hi[0], hi[1], hi[2]), (0, 0, -1), (0, -1, 0), (1, 0, 0)),
    "west": (lambda lo, hi: (lo[0], hi[1], lo[2]), (0, 0, 1), (0, -1, 0), (-1, 0, 0)),
    "up": (lambda lo, hi: (lo[0], hi[1], lo[2]), (1, 0, 0), (0, 0, 1), (0, 1, 0)),
    "down": (lambda lo, hi: (lo[0], lo[1], hi[2]), (1, 0, 0), (0, 0, -1), (0, -1, 0)),
}


def extent(lo, hi, axis):
    return sum(abs(axis[i]) * (hi[i] - lo[i]) for i in range(3))


def render(cubes, yaw, pitch, scale):
    """Draws every face as an exact quad: each screen pixel inside a face looks up its own texel,
    so texels come out as clean squares (no speckle)."""
    cy, sy = math.cos(math.radians(yaw)), math.sin(math.radians(yaw))
    cp, sp_ = math.cos(math.radians(pitch)), math.sin(math.radians(pitch))

    def view(p):
        x, y, z = p[0] - 8, p[1], p[2] - 8
        x, z = x * cy - z * sy, x * sy + z * cy
        # screen x, screen y (up), depth (smaller = nearer)
        return x, y * cp - z * sp_, -(y * sp_ + z * cp)

    quads = []
    for lo, hi, rots, faces in cubes:
        def tf(p, rots=rots):
            for origin, r in rots:
                p = rot_point(p, origin, *r)
            return p

        for f, spec in faces.items():
            corner_fn, ua, va, n = FACE[f]
            w, h = extent(lo, hi, ua), extent(lo, hi, va)
            if w <= 0 or h <= 0:
                continue
            c0 = corner_fn(lo, hi)
            p0 = tf(c0)
            pu = tf(tuple(c0[k] + ua[k] * w for k in range(3)))
            pv = tf(tuple(c0[k] + va[k] * h for k in range(3)))
            pn = tf(tuple(c0[k] + n[k] for k in range(3)))
            nrm = tuple(pn[k] - p0[k] for k in range(3))
            shade = 0.6 * nrm[0] ** 2 + 0.8 * nrm[2] ** 2 + (1.0 if nrm[1] > 0 else 0.5) * nrm[1] ** 2
            q0, qu, qv = view(p0), view(pu), view(pv)
            du = tuple(qu[k] - q0[k] for k in range(3))
            dv = tuple(qv[k] - q0[k] for k in range(3))
            det = du[0] * dv[1] - du[1] * dv[0]
            if abs(det) < 1e-9:
                continue  # edge-on
            quads.append((q0, du, dv, det, spec, shade))
    if not quads:
        return [[BG]]
    xs, ys = [], []
    for q0, du, dv, *_ in quads:
        for a, b in ((0, 0), (1, 0), (0, 1), (1, 1)):
            xs.append(q0[0] + a * du[0] + b * dv[0])
            ys.append(q0[1] + a * du[1] + b * dv[1])
    pad = 4
    x0, y1 = min(xs), max(ys)
    W = int((max(xs) - x0) * scale) + 2 * pad + 1
    H = int((y1 - min(ys)) * scale) + 2 * pad + 1
    img = [[BG] * W for _ in range(H)]
    zb = [[1e9] * W for _ in range(H)]
    for q0, du, dv, det, spec, shade in quads:
        cx = [q0[0] + a * du[0] + b * dv[0] for a, b in ((0, 0), (1, 0), (0, 1), (1, 1))]
        cyy = [q0[1] + a * du[1] + b * dv[1] for a, b in ((0, 0), (1, 0), (0, 1), (1, 1))]
        px_lo = max(0, int((min(cx) - x0) * scale) + pad - 1)
        px_hi = min(W - 1, int((max(cx) - x0) * scale) + pad + 1)
        py_lo = max(0, int((y1 - max(cyy)) * scale) + pad - 1)
        py_hi = min(H - 1, int((y1 - min(cyy)) * scale) + pad + 1)
        solid = spec[0] == "solid"
        if not solid:
            tpx, uv, frot = spec
            th, tw = len(tpx), len(tpx[0])
        for yy in range(py_lo, py_hi + 1):
            wy = y1 - (yy + 0.5 - pad) / scale
            ry = wy - q0[1]
            row, zrow = img[yy], zb[yy]
            for xx in range(px_lo, px_hi + 1):
                wx = (xx + 0.5 - pad) / scale + x0
                rx = wx - q0[0]
                s = (rx * dv[1] - ry * dv[0]) / det
                t = (du[0] * ry - du[1] * rx) / det
                if not (0 <= s <= 1 and 0 <= t <= 1):
                    continue
                d = q0[2] + s * du[2] + t * dv[2]
                if d >= zrow[xx] - 1e-4:
                    continue
                if solid:
                    col = spec[1]
                else:
                    ss, tt = s, t
                    for _ in range((frot // 90) % 4):
                        ss, tt = tt, 1 - ss
                    tu = uv[0] + ss * (uv[2] - uv[0])
                    tv = uv[1] + tt * (uv[3] - uv[1])
                    c = tpx[min(th - 1, max(0, int(tv)))][min(tw - 1, max(0, int(tu)))]
                    if c[3] < 128:
                        continue
                    col = c[:3]
                zrow[xx] = d
                row[xx] = tuple(int(v * shade) for v in col)
    return img


def compose(rows_of_views, gap=16):
    H = sum(max(len(v) for v in r) + gap for r in rows_of_views)
    W = max(sum(len(v[0]) + gap for v in r) for r in rows_of_views)
    out = [[BG] * W for _ in range(H)]
    y = 0
    for r in rows_of_views:
        x = 0
        for v in r:
            for j, line in enumerate(v):
                out[y + j][x:x + len(line)] = line
            x += len(v[0]) + gap
        y += max(len(v) for v in r) + gap
    return out


def texture_sheet(path, k=8):
    """The model's texture blown up k times on a checkerboard, so shading can be read pixel by pixel."""
    m = json.load(open(path, encoding="utf-8"))
    px = read_png(base64.b64decode(m["textures"][0]["source"].split(",", 1)[1]))
    out = []
    for y in range(len(px) * k):
        row = []
        for x in range(len(px[0]) * k):
            c = px[y // k][x // k]
            row.append(c[:3] if c[3] >= 128 else ((70, 70, 78) if (x // 8 + y // 8) % 2 else (56, 56, 64)))
        out.append(row)
    return out


VIEWS = [(-35, 25), (35, 25), (180 - 35, 25), (-35, 70)]


def main(argv):
    out = argv[0]
    scale = 14
    player = "--no-player" not in argv
    paths = []
    it = iter(argv[1:])
    for a in it:
        if a == "--scale":
            scale = float(next(it))
        elif not a.startswith("--"):
            paths.append(a)
    rows = []
    for p in paths:
        cubes = load_bbmodel(p) if p.endswith(".bbmodel") else load_json(p)
        if player:
            xmax = max(max(c[0][0], c[1][0]) for c in cubes)
            cubes = cubes + player_cubes(xmax + 6)
        rows.append([render(cubes, yaw, pitch, scale) for yaw, pitch in VIEWS])
        if "--texture" in argv and p.endswith(".bbmodel"):
            rows[-1].append(texture_sheet(p))
    write_png(out, compose(rows))


if __name__ == "__main__":
    main(sys.argv[1:])
