"""Chunky creature-style fish (like the TugkanDeMan / Boxpix MythicMobs fish): a few big
boxes (snout, head, body, tail stalk), flat cut-out fins, eyes painted on the head. Shading
follows the user's example models (reference photos): saturated colors with hue-shifted
ramps, hand-laid 2-4 px light and dark blotches (a fixed layout in world space, not noise),
lighter tops, a cream belly with peach blotches, big black eyes, fins dark at the root and
light at the tip.

Rules kept from the earlier models: box sizes in 0.5 steps (fins are zero-thickness planes,
the "thin part" exception), 1 texture pixel per unit, head toward -z, one-axis rotations in
22.5 degree steps.

Usage: python3 fishstyle.py <out_dir>  ->  <id>.json (Blockbench import data) per fish
"""
import base64
import colorsys
import json
import math
import os
import struct
import sys
import zlib

FACES = ("north", "south", "east", "west", "up", "down")

def hexc(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5))


def tone(c, d):
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    v = max(0, min(1, v + 0.07 * d))
    s = max(0, min(1, s - 0.03 * d))
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h, s, v))


def art(rows, palette):
    """Pixel art from strings (top row first); '.' is transparent."""
    return [[None if ch == "." else palette[ch] for ch in row] for row in rows]


# ---------------------------------------------------------------- Parts

def box(name, frm, to, paint, rot=None):
    return {"name": name, "from": frm, "to": to, "paint": paint, "rot": rot, "plane": None}


def plane_x(name, x, y0, y1, z0, z1, picture, rot=None):
    """A zero-thickness fin in the y-z plane, the same picture on both sides."""
    return {"name": name, "from": [x, y0, z0], "to": [x, y1, z1], "paint": None, "rot": rot,
            "plane": picture}


# ---------------------------------------------------------------- Painting helpers

def world(e, face, u, v, w, h):
    """World-aligned integer pixel coordinates (a, b) for patterns on a face."""
    f, t = e["from"], e["to"]

    def at(lo, hi, i, n, rev=False):
        x = lo + (i + 0.5) * (hi - lo) / n
        return math.floor(hi - (x - lo) if rev else x)

    if face in ("up", "down"):
        return at(f[0], t[0], u, w), at(f[2], t[2], v, h, face == "down")
    if face in ("east", "west"):
        return at(f[2], t[2], u, w, face == "east"), at(f[1], t[1], v, h, True)
    return at(f[0], t[0], u, w, face == "north"), at(f[1], t[1], v, h, True)


# Belly colors of the Whimscape fish (cod, salmon): cream with a tan middle line
def ramp(base):
    """Hue-shifted ramp like the example models: shadows lean blue and gain saturation,
    lights lean yellow and lose some. Index 0 dark, 1 base, 2 light, 3 highlight."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in base))

    def shift(dh_toward, amount, ds, dv):
        d = (dh_toward - h + 0.5) % 1.0 - 0.5
        nh = (h + max(-amount, min(amount, d))) % 1.0
        return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(
            nh, max(0, min(1, s + ds)), max(0.2, min(1, v + dv))))

    return [shift(0.66, 0.035, 0.05, -0.13), base, shift(0.15, 0.03, -0.06, 0.12),
            shift(0.15, 0.05, -0.16, 0.22)]


# Hand-laid blotches in 3 x 2 pixel cells (tone offsets): a few light patches over a base with
# darker ones below, repeated in world space so neighbouring boxes continue the pattern
BLOTCH = [
    [0, 1, 1, 0, 0, 0],
    [0, 0, 1, 0, -1, 0],
    [1, 0, 0, 0, 0, 1],
    [1, 1, 0, -1, 0, 1],
    [0, 0, 0, 0, 0, 0],
]


def blotch(a, b):
    return BLOTCH[(b // 2) % len(BLOTCH)][(a // 3) % len(BLOTCH[0])]


BELLY = hexc("#f1e6cf")
BELLY_SHADE = hexc("#e3b9a3")


def patch_body(base, belly=BELLY, belly_shade=BELLY_SHADE, extra=None):
    """Body shading of the example models: the top lighter, the sides in base tones with
    hand-laid light and dark blotches, the top row of each side a step lighter, the lowest
    quarter a cream belly with peach blotches. extra(e, face, u, v, w, h, a, b) may return a
    marking color."""
    tones = ramp(base)

    def paint(e, face, u, v, w, h):
        a, b = world(e, face, u, v, w, h)
        if extra:
            c = extra(e, face, u, v, w, h, a, b)
            if c is not None:
                return c
        if face == "down" or (face in ("east", "west", "north", "south") and v >= h - max(1, h // 4)):
            return belly_shade if blotch(a, b) < 0 else belly
        bias = 1 if face == "up" else 0
        if face in ("east", "west", "north", "south") and v == 0:
            bias += 1
        return tones[max(0, min(3, 1 + bias + blotch(a, b)))]

    return paint


def with_eye(base, eye_z, eye_y, black, tall=2):
    """A big black eye (one pixel wide, two tall) on the head's sides."""

    def paint(e, face, u, v, w, h):
        if face in ("east", "west"):
            z, y = world(e, face, u, v, w, h)
            if z == eye_z and eye_y <= y < eye_y + tall:
                return black
        return base(e, face, u, v, w, h)

    return paint


def fin_palette(base):
    t = ramp(base)
    return {"d": t[0], "f": t[1], "l": t[2], "h": t[3]}


# ---------------------------------------------------------------- Fish

def harbor_mackerel():
    blue = hexc("#2f86b3")
    stripe = ramp(blue)[0]
    black = hexc("#0c0c10")

    def tiger(e, face, u, v, w, h, a, b):
        # Wavy dark bars over the back (mackerel), cross bars on the top
        if face == "up":
            return stripe if a % 4 == 0 else None
        if face in ("east", "west") and v in (1, 2) and (a + v) % 4 == 0:
            return stripe
        return None

    body_paint = patch_body(blue)
    tiger_paint = patch_body(blue, extra=tiger)
    P = fin_palette(hexc("#3f97c0"))
    caudal = art([
        "...hh",
        "..lff",
        ".lffd",
        "lffd.",
        "ffd..",
        "fd...",
        "fd...",
        "ffd..",
        "lffd.",
        ".lffd",
        "..lff",
        "...hh",
    ], P)
    dorsal = art([
        "...hl...",
        "..lffl..",
        ".lfffdd.",
        "lffffffd",
        "dddddddd",
    ], P)
    finlet = art([
        "..h.h.",
        ".lflfl",
        "dddddd",
    ], P)
    pectoral = art([
        "dfl...",
        "dffl..",
        ".dffh.",
        "..dff.",
    ], P)
    return [
        box("snout", [6.5, 5.5, 0], [9.5, 8.5, 1], body_paint),
        box("head", [6, 5, 1], [10, 10, 5], with_eye(body_paint, 2, 7, black)),
        box("body", [6, 4.5, 5], [10, 10.5, 11], tiger_paint),
        box("tail_stalk", [7, 6, 11], [9, 9, 14], tiger_paint),
        plane_x("fin_caudal", 8, 1.5, 13.5, 13, 18, scale_art(caudal, 5, 12)),
        plane_x("fin_dorsal", 8, 10.5, 13, 5.5, 9.5, scale_art(dorsal, 4, 2.5)),
        plane_x("fin_anal", 8, 3, 4.5, 8.5, 11.5, scale_art(finlet, 3, 1.5, flip=True)),
        plane_x("fin_finlet", 8, 9, 10.5, 11, 14, scale_art(finlet, 3, 1.5)),
        plane_x("fin_pectoral_right", 10, 5.5, 7.5, 5, 8, scale_art(pectoral, 3, 2),
                rot={"axis": "y", "angle": 22.5, "origin": [10, 6.5, 5]}),
        plane_x("fin_pectoral_left", 6, 5.5, 7.5, 5, 8, scale_art(pectoral, 3, 2),
                rot={"axis": "y", "angle": -22.5, "origin": [6, 6.5, 5]}),
    ]


def clown_coralfish():
    orange = hexc("#f27a1a")
    white = ramp(hexc("#f4f0e6"))
    # The band and fin edges: a deep red-brown with its own ramp, so it takes the same light and
    # dark blotches as the rest (pure black is kept for the eyes only)
    rim = ramp(hexc("#8a3418"))
    black = hexc("#0c0c10")
    bands = (4, 9, 13)  # world z of the white bands

    def shaded(tones, face, v, h, a, b):
        bias = 1 if face == "up" or (face in ("east", "west") and v == 0) else 0
        bias -= 1 if face == "down" else 0
        return tones[max(0, min(3, 1 + bias + blotch(a, b)))]

    def band(e, face, u, v, w, h, a, b):
        z = b if face in ("up", "down") else (a if face in ("east", "west") else None)
        if z is None:
            return None
        for bz in bands:
            if z == bz:
                return shaded(white, face, v, h, a, b)
            if z in (bz - 1, bz + 1):
                return shaded(rim, face, v, h, a, b)
        return None

    body = patch_body(orange, belly=hexc("#ffb36b"), belly_shade=hexc("#f2925a"), extra=band)
    P = fin_palette(orange)
    P.update({"k": rim[1], "K": rim[0], "w": white[1]})
    caudal = art([
        "...K",
        "..kh",
        ".klf",
        "kwff",
        "fwfd",
        "kwff",
        ".klf",
        "..kh",
        "...K",
    ], P)
    dorsal = art([
        "..kk..kkk.",
        ".klfkklffk",
        "dfffffffdd",
    ], P)
    anal = art([
        "dfffd",
        "kfflk",
        ".kkk.",
    ], P)
    pectoral = art([
        "dfl.",
        "dffh",
        ".dfl",
    ], P)
    return [
        box("snout", [6.5, 5, 0], [9.5, 9, 1], body),
        box("head", [6, 4, 1], [10, 11, 5], with_eye(body, 2, 7, black)),
        box("body", [6, 4, 5], [10, 11, 11], body),
        box("tail_stalk", [7, 5.5, 11], [9, 9.5, 13], body),
        plane_x("fin_caudal", 8, 3.5, 12, 12.5, 16.5, scale_art(caudal, 4, 8.5)),
        plane_x("fin_dorsal", 8, 11, 12.5, 2, 12, scale_art(dorsal, 10, 1.5)),
        plane_x("fin_anal", 8, 2.5, 4, 8, 12, scale_art(anal, 4, 1.5)),
        plane_x("fin_pectoral_right", 10, 5.5, 7.5, 5, 8, scale_art(pectoral, 3, 2),
                rot={"axis": "y", "angle": 22.5, "origin": [10, 6.5, 5]}),
        plane_x("fin_pectoral_left", 6, 5.5, 7.5, 5, 8, scale_art(pectoral, 3, 2),
                rot={"axis": "y", "angle": -22.5, "origin": [6, 6.5, 5]}),
    ]


FISH = {"harbor_mackerel": harbor_mackerel, "clown_coralfish": clown_coralfish}


def scale_art(pic, w_units, h_units, flip=False):
    """Fits pixel art to a plane of w x h units at 1 px per unit (nearest pixel)."""
    w, h = max(1, math.ceil(w_units)), max(1, math.ceil(h_units))
    sh, sw = len(pic), max(len(r) for r in pic)
    out = []
    for j in range(h):
        row = []
        for i in range(w):
            src = pic[min(sh - 1, int(j * sh / h))]
            x = min(sw - 1, int(i * sw / w))
            row.append(src[x] if x < len(src) else None)
        out.append(row)
    return out[::-1] if flip else out


# ---------------------------------------------------------------- Layout and output

def face_size(e, face):
    dx, dy, dz = (e["to"][i] - e["from"][i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]


def build(fid, out_dir, width=64):
    parts = FISH[fid]()
    for p in parts:
        size = [p["to"][i] - p["from"][i] for i in range(3)]
        if p["plane"] is None:
            assert all(abs(s * 2 - round(s * 2)) < 1e-9 and s >= 0.5 for s in size), (p["name"], size)
    pics = []
    for i, p in enumerate(parts):
        if p["plane"] is not None:
            # The pixel art runs nose (-z) to tail (+z) on the east side; west mirrors it
            pic = p["plane"]
            pics.append((i, "east", [row[::-1] for row in pic]))
            pics.append((i, "west", pic))
            continue
        for face in FACES:
            w, h = (max(1, math.ceil(x - 1e-9)) for x in face_size(p, face))
            pics.append((i, face, [[p["paint"](p, face, u, v, w, h) for u in range(w)] for v in range(h)]))
    pics.sort(key=lambda t: (-len(t[2]), -len(t[2][0])))
    x = y = shelf = 0
    rects = {}
    for i, face, pic in pics:
        h, w = len(pic), len(pic[0])
        if x + w > width:
            x, y, shelf = 0, y + shelf, 0
        rects[(i, face)] = (x, y, w, h, pic)
        x += w
        shelf = max(shelf, h)
    th = 16
    while th < y + shelf:
        th *= 2
    img = [[(0, 0, 0, 0)] * width for _ in range(th)]
    for (i, face), (rx, ry, w, h, pic) in rects.items():
        for j in range(h):
            for k in range(w):
                c = pic[j][k]
                if c is not None:
                    img[ry + j][rx + k] = tuple(int(v) for v in c) + (255,)
    cubes = []
    for i, p in enumerate(parts):
        faces = {}
        for face in FACES:
            r = rects.get((i, face))
            faces[face] = None if r is None else [r[0], r[1], r[0] + r[2], r[1] + r[3]]
        cubes.append({"name": p["name"], "from": p["from"], "to": p["to"], "rotation": p["rot"],
                      "faces": faces})
    data = {"texture_size": [width, th], "png": "data:image/png;base64,"
            + base64.b64encode(png(width, th, img)).decode(), "cubes": cubes}
    json.dump(data, open(os.path.join(out_dir, fid + ".json"), "w"))
    return len(cubes), width, th


def png(w, h, px):
    raw = b"".join(b"\0" + b"".join(bytes(p) for p in row) for row in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.abspath(__file__))
    for fid in FISH:
        print(fid, build(fid, out))
