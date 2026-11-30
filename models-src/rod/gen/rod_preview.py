"""Preview of a model under a display transform: orthographic view from +z (how the GUI and
the vanilla sprite face the viewer), flat-shaded faces, optional vanilla sprite overlay.

Usage: python3 rod_preview.py <model.json> <texture.png> <out.png> [slot|pre] [sprite.png]
"""
import json
import math
import os
import sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import rod_display as rd  # noqa: E402

SCALE = 24  # screen pixels per model unit


def read_png(path):
    import struct
    import zlib
    data = open(path, "rb").read()
    pos, idat = 8, b""
    while pos < len(data):
        ln = struct.unpack(">I", data[pos:pos + 4])[0]
        t = data[pos + 4:pos + 8]
        c = data[pos + 8:pos + 8 + ln]
        pos += 12 + ln
        if t == b"IHDR":
            w, h, bd, ct = struct.unpack(">IIBB", c[:10])
        elif t == b"PLTE":
            plte = [tuple(c[i:i + 3]) for i in range(0, len(c), 3)]
        elif t == b"tRNS":
            trns = list(c)
        elif t == b"IDAT":
            idat += c
    raw = zlib.decompress(idat)
    ch = {2: 3, 6: 4, 3: 1}[ct]
    bpp_bits = ch * bd
    stride = (w * bpp_bits + 7) // 8
    bpp = max(1, bpp_bits // 8)
    prev = bytearray(stride)
    rows, i = [], 0
    for _ in range(h):
        f = raw[i]
        i += 1
        line = bytearray(raw[i:i + stride])
        i += stride
        for x in range(stride):
            a = line[x - bpp] if x >= bpp else 0
            b = prev[x]
            cc = prev[x - bpp] if x >= bpp else 0
            if f == 1:
                line[x] = (line[x] + a) & 255
            elif f == 2:
                line[x] = (line[x] + b) & 255
            elif f == 3:
                line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - cc
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - cc)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else cc)) & 255
        rows.append(bytes(line))
        prev = line
    px = []
    for r in rows:
        row = []
        for x in range(w):
            if ct == 6:
                row.append(tuple(r[x * 4:x * 4 + 4]))
            elif ct == 2:
                row.append(tuple(r[x * 3:x * 3 + 3]) + (255,))
            else:
                per = 8 // bd
                idx = r[x] if bd == 8 else (r[x // per] >> (8 - bd * (x % per + 1))) & ((1 << bd) - 1)
                a = trns[idx] if 'trns' in dir() and idx < len(trns) else 255
                row.append(plte[idx] + (a,))
        px.append(row)
    return w, h, px


def write_png(path, w, h, px):
    import struct
    import zlib
    raw = b"".join(b"\0" + b"".join(bytes(p) for p in row) for row in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    open(path, "wb").write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
                           + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


FACE_CORNERS = {  # indices into the 8 corners [x0/x1][y0/y1][z0/z1] -> 4 corners
    "north": [(1, 1, 0), (0, 1, 0), (0, 0, 0), (1, 0, 0)],
    "south": [(0, 1, 1), (1, 1, 1), (1, 0, 1), (0, 0, 1)],
    "east": [(1, 1, 1), (1, 1, 0), (1, 0, 0), (1, 0, 1)],
    "west": [(0, 1, 0), (0, 1, 1), (0, 0, 1), (0, 0, 0)],
    "up": [(0, 1, 0), (1, 1, 0), (1, 1, 1), (0, 1, 1)],
    "down": [(0, 0, 1), (1, 0, 1), (1, 0, 0), (0, 0, 0)],
}
LIGHT = {"up": 1.0, "down": 0.5, "north": 0.8, "south": 0.8, "east": 0.6, "west": 0.6}


def transform_fn(model, slot_name):
    if slot_name == "pre":
        rot, s, trans = rd.pre_transform(model)
        return lambda v: [rd.C[i] + trans[i] + s * rd.mat_vec(rot, [v[k] - rd.C[k] for k in range(3)])[i]
                          for i in range(3)], rot
    d = model["display"][slot_name]
    m = rd.xyz(d["rotation"])
    s = d["scale"][0]
    t = d["translation"]
    return lambda v: [rd.C[i] + t[i] + s * rd.mat_vec(m, [v[k] - rd.C[k] for k in range(3)])[i]
                      for i in range(3)], m


def render(model, tex, out, slot_name, sprite=None):
    tw, th, tpx = tex
    tsw, tsh = model.get("texture_size", [16, 16])
    fn, m = transform_fn(model, slot_name)
    polys = []
    for e in model["elements"]:
        f, t = e["from"], e["to"]
        r = e.get("rotation")
        em = None
        if r and r.get("angle"):
            em = {"x": rd.rx, "y": rd.ry, "z": rd.rz}[r["axis"]](r["angle"])

        def place(p):
            if em is not None:
                o = r["origin"]
                p = [a + b for a, b in zip(rd.mat_vec(em, [p[i] - o[i] for i in range(3)]), o)]
            return fn(p)

        for face, fd in e["faces"].items():
            pts = [place([(f, t)[c[0]][0], (f, t)[c[1]][1], (f, t)[c[2]][2]]) for c in FACE_CORNERS[face]]
            u1, v1, u2, v2 = fd["uv"]
            x1, x2 = sorted([int(u1 * tw / 16), max(int(u1 * tw / 16) + 1, int(u2 * tw / 16))])
            y1, y2 = sorted([int(v1 * th / 16), max(int(v1 * th / 16) + 1, int(v2 * th / 16))])
            cols = [tpx[y][x] for y in range(y1, min(y2, th)) for x in range(x1, min(x2, tw)) if tpx[y][x][3]]
            if not cols:
                continue
            avg = [sum(c[k] for c in cols) / len(cols) for k in range(3)]
            # Normal after the transform for a simple light
            a, b, c = pts[0], pts[1], pts[2]
            n = [(b[1] - a[1]) * (c[2] - a[2]) - (b[2] - a[2]) * (c[1] - a[1]),
                 (b[2] - a[2]) * (c[0] - a[0]) - (b[0] - a[0]) * (c[2] - a[2]),
                 (b[0] - a[0]) * (c[1] - a[1]) - (b[1] - a[1]) * (c[0] - a[0])]
            ln = math.sqrt(sum(x * x for x in n)) or 1
            n = [x / ln for x in n]
            shade = 0.55 + 0.45 * max(0.0, 0.3 * n[1] + 0.9 * n[2] - 0.2 * n[0])
            depth = sum(p[2] for p in pts) / 4
            polys.append((depth, pts, tuple(int(min(255, x * shade)) for x in avg)))
    size = 16 * SCALE + 2 * SCALE * 4
    off = SCALE * 4
    img = [[(28, 30, 36, 255)] * size for _ in range(size)]
    # 16x16 slot frame
    for i in range(16 * SCALE + 1):
        for (x, y) in ((off + i, off), (off + i, off + 16 * SCALE), (off, off + i), (off + 16 * SCALE, off + i)):
            img[y][x] = (90, 90, 100, 255)
    if sprite:
        sw, sh, spx = sprite
        for y in range(sh):
            for x in range(sw):
                if spx[y][x][3]:
                    for dy in range(SCALE):
                        for dx in range(SCALE):
                            img[off + y * SCALE + dy][off + x * SCALE + dx] = (70, 70, 140, 255)
    polys.sort(key=lambda p: p[0])
    for _, pts, color in polys:
        sp = [(off + p[0] * SCALE, off + (16 - p[1]) * SCALE) for p in pts]
        fill(img, sp, color + (255,))
    write_png(out, size, size, img)


def fill(img, pts, color):
    h, w = len(img), len(img[0])
    ys = [p[1] for p in pts]
    for y in range(max(0, int(min(ys))), min(h, int(max(ys)) + 1)):
        xs = []
        for i in range(len(pts)):
            (x1, y1), (x2, y2) = pts[i], pts[(i + 1) % len(pts)]
            if (y1 <= y < y2) or (y2 <= y < y1):
                xs.append(x1 + (y - y1) * (x2 - x1) / (y2 - y1))
        xs.sort()
        for j in range(0, len(xs) - 1, 2):
            for x in range(max(0, int(xs[j])), min(w, int(xs[j + 1]) + 1)):
                img[y][x] = color


if __name__ == "__main__":
    model = json.load(open(sys.argv[1]))
    tex = read_png(sys.argv[2])
    slot_name = sys.argv[4] if len(sys.argv) > 4 else "pre"
    sprite = read_png(sys.argv[5]) if len(sys.argv) > 5 else None
    render(model, tex, sys.argv[3], slot_name, sprite)
