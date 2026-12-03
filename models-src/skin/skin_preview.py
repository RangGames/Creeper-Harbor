"""Isometric 3D preview of a 64x64 classic player skin (base + outer layer, flat face shading).

Usage: python3 skin_preview.py <skin.png> <out.png> [scale]
Renders three views side by side: front-left, front-right, back-left.
"""

import struct
import sys
import zlib

# (texture u, v, w, h, d, box x0, y0, z0, inflate)  x = toward the character's left, y up, z front
PARTS = [
    ("head", 0, 0, 8, 8, 8, 0, 24, -2, 0.0),
    ("body", 16, 16, 8, 12, 4, 0, 12, 0, 0.0),
    ("rarm", 40, 16, 4, 12, 4, -4, 12, 0, 0.0),
    ("larm", 32, 48, 4, 12, 4, 8, 12, 0, 0.0),
    ("rleg", 0, 16, 4, 12, 4, 0, 0, 0, 0.0),
    ("lleg", 16, 48, 4, 12, 4, 4, 0, 0, 0.0),
    ("hat", 32, 0, 8, 8, 8, 0, 24, -2, 0.5),
    ("jacket", 16, 32, 8, 12, 4, 0, 12, 0, 0.25),
    ("rsleeve", 40, 32, 4, 12, 4, -4, 12, 0, 0.25),
    ("lsleeve", 48, 48, 4, 12, 4, 8, 12, 0, 0.25),
    ("rpants", 0, 32, 4, 12, 4, 0, 0, 0, 0.25),
    ("lpants", 0, 48, 4, 12, 4, 4, 0, 0, 0.25),
]
LIGHT = {"top": 1.0, "front": 0.86, "back": 0.86, "right": 0.72, "left": 0.72}


def read_png(path):
    data = open(path, "rb").read()
    pos, idat = 8, b""
    while pos < len(data):
        n = struct.unpack(">I", data[pos : pos + 4])[0]
        tag, body = data[pos + 4 : pos + 8], data[pos + 8 : pos + 8 + n]
        if tag == b"IHDR":
            w, h, depth, ctype = struct.unpack(">IIBB", body[:10])
            assert depth == 8 and ctype == 6
        elif tag == b"IDAT":
            idat += body
        pos += 12 + n
    raw, stride, rows, prev, i = zlib.decompress(idat), w * 4, [], bytearray(w * 4), 0
    for _ in range(h):
        f, line = raw[i], bytearray(raw[i + 1 : i + 1 + stride])
        i += 1 + stride
        for x in range(stride):
            a = line[x - 4] if x >= 4 else 0
            b, c = prev[x], (prev[x - 4] if x >= 4 else 0)
            if f == 1:
                line[x] = (line[x] + a) & 255
            elif f == 2:
                line[x] = (line[x] + b) & 255
            elif f == 3:
                line[x] = (line[x] + (a + b) // 2) & 255
            elif f == 4:
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append([tuple(line[k : k + 4]) for k in range(0, stride, 4)])
        prev = line
    return rows


def write_png(path, px):
    h, w = len(px), len(px[0])
    raw = b"".join(b"\x00" + bytes(v for p in r for v in p) for r in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)))
        f.write(chunk(b"IDAT", zlib.compress(raw, 6)) + chunk(b"IEND", b""))


def add(a, b):
    return (a[0] + b[0], a[1] + b[1], a[2] + b[2])


def mul(a, s):
    return (a[0] * s, a[1] * s, a[2] * s)


def faces(part):
    _, u, v, w, h, d, x0, y0, z0, e = part
    X0, Y0, Z0 = x0 - e, y0 - e, z0 - e
    X1, Y1, Z1 = x0 + w + e, y0 + h + e, z0 + d + e
    sx, sy, sz = (X1 - X0) / w, (Y1 - Y0) / h, (Z1 - Z0) / d
    return [
        ("front", (0, 0, 1), u + d, v + d, w, h, (X0, Y1, Z1), (sx, 0, 0), (0, -sy, 0)),
        ("back", (0, 0, -1), u + 2 * d + w, v + d, w, h, (X1, Y1, Z0), (-sx, 0, 0), (0, -sy, 0)),
        ("right", (-1, 0, 0), u, v + d, d, h, (X0, Y1, Z0), (0, 0, sz), (0, -sy, 0)),
        ("left", (1, 0, 0), u + d + w, v + d, d, h, (X1, Y1, Z1), (0, 0, -sz), (0, -sy, 0)),
        ("top", (0, 1, 0), u + d, v, w, d, (X0, Y1, Z0), (sx, 0, 0), (0, 0, sz)),
    ]


def render(skin, view, scale):
    vx, vz = view
    f = (-vx, -1.0, -vz)
    r = (f[1] * 0 - f[2] * 1, f[2] * 0 - f[0] * 0, f[0] * 1 - f[1] * 0)
    up = (r[1] * f[2] - r[2] * f[1], r[2] * f[0] - r[0] * f[2], r[0] * f[1] - r[1] * f[0])
    rn = sum(c * c for c in r) ** 0.5
    un = sum(c * c for c in up) ** 0.5
    r, up = mul(r, 1 / rn), mul(up, 1 / un)

    def proj(p):
        return (p[0] * r[0] + p[1] * r[1] + p[2] * r[2], -(p[0] * up[0] + p[1] * up[1] + p[2] * up[2]))

    quads = []
    for part in PARTS:
        for name, n, tu, tv, tw, th, p0, a, b in faces(part):
            if n[0] * -f[0] + n[1] * -f[1] + n[2] * -f[2] <= 0:
                continue
            for j in range(th):
                for i in range(tw):
                    c = skin[tv + j][tu + i]
                    if c[3] == 0:
                        continue
                    q0 = add(add(p0, mul(a, i)), mul(b, j))
                    pts = [q0, add(q0, a), add(add(q0, a), b), add(q0, b)]
                    mid = mul(add(pts[0], pts[2]), 0.5)
                    depth = mid[0] * f[0] + mid[1] * f[1] + mid[2] * f[2]
                    s = LIGHT[name]
                    col = (int(c[0] * s), int(c[1] * s), int(c[2] * s), 255)
                    quads.append((depth, [proj(p) for p in pts], col))
    quads.sort(key=lambda q: -q[0])
    allp = [p for q in quads for p in q[1]]
    minx, maxx = min(p[0] for p in allp), max(p[0] for p in allp)
    miny, maxy = min(p[1] for p in allp), max(p[1] for p in allp)
    W, H = int((maxx - minx) * scale) + 4, int((maxy - miny) * scale) + 4
    bg = (40, 40, 48, 255)
    canvas = [[bg] * W for _ in range(H)]
    for _, pts, col in quads:
        sp = [((p[0] - minx) * scale + 2, (p[1] - miny) * scale + 2) for p in pts]
        o, ax, by = sp[0], (sp[1][0] - sp[0][0], sp[1][1] - sp[0][1]), (sp[3][0] - sp[0][0], sp[3][1] - sp[0][1])
        det = ax[0] * by[1] - ax[1] * by[0]
        if abs(det) < 1e-9:
            continue
        xs, ys = [p[0] for p in sp], [p[1] for p in sp]
        for y in range(int(min(ys)), int(max(ys)) + 1):
            for x in range(int(min(xs)), int(max(xs)) + 1):
                dx, dy = x + 0.5 - o[0], y + 0.5 - o[1]
                s_ = (dx * by[1] - dy * by[0]) / det
                t_ = (ax[0] * dy - ax[1] * dx) / det
                if -0.01 <= s_ <= 1.01 and -0.01 <= t_ <= 1.01 and 0 <= y < H and 0 <= x < W:
                    canvas[y][x] = col
    return canvas


SLIM = {"rarm": (3, -3), "rsleeve": (3, -3), "larm": (3, 8), "lsleeve": (3, 8)}


def use_slim():
    """Switch PARTS to the 3 px arm model (women and other slim skins)."""
    global PARTS
    PARTS = [(p[0], p[1], p[2], SLIM[p[0]][0], p[4], p[5], SLIM[p[0]][1], *p[7:]) if p[0] in SLIM else p for p in PARTS]


def preview(skin_path, out, scale=14):
    skin = read_png(skin_path)
    views = [render(skin, v, scale) for v in ((-1.0, 1.0), (1.0, 1.0), (-1.0, -1.0))]
    H = max(len(v) for v in views)
    W = sum(len(v[0]) for v in views) + 20 * (len(views) - 1)
    bg = (40, 40, 48, 255)
    canvas = [[bg] * W for _ in range(H)]
    x = 0
    for v in views:
        for j, row in enumerate(v):
            canvas[j][x : x + len(row)] = row
        x += len(v[0]) + 20
    write_png(out, canvas)


if __name__ == "__main__":
    # python3 skin_preview.py <skin.png> <out.png> [scale] [slim]
    if "slim" in sys.argv[3:]:
        use_slim()
    nums = [a for a in sys.argv[3:] if a.isdigit()]
    preview(sys.argv[1], sys.argv[2], int(nums[0]) if nums else 14)
