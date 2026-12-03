"""NPC Reo (lobby harbor guide) skin, 64x64 classic (wide arms).

Hand-placed pixel grids per face, styled after the user's example sheets in
Desktop/스킨/스킨 예시: 2-3 step cel shading, big anime eyes (white highlight, two-tone
iris, dark lash line), thick brows, outer layer used for 3D bangs, collar, rolled cuffs.

Usage: python3 reo_skin.py <out.png> [preview.png]
"""

import struct
import sys
import zlib

PAL = {
    ".": None,
    # skin
    "S": "f7c9a3", "s": "fcdcbd", "k": "e8a982", "K": "cc8766", "b": "f1a28d", "m": "d98a74",
    # hair (chestnut orange)
    "H": "c8692e", "h": "e0873d", "g": "f2ab5c", "D": "984822", "d": "6c3018",
    # eyes
    "W": "ffffff", "w": "dbe4ef", "I": "34a197", "J": "17605b", "L": "3a2016",
    # shirt
    "T": "f2eee2", "t": "fbf9f1", "u": "d7cfbd", "U": "b4ab96",
    # vest (navy)
    "N": "34497c", "n": "4762a2", "M": "25355e", "O": "1b2542",
    # scarf (teal)
    "C": "2fa89c", "c": "52c8b7", "E": "1e7a72",
    # leather
    "R": "8a5232", "r": "a96b41", "Q": "62361d",
    # brass
    "Y": "f0c05a", "y": "b8852e",
    # trousers
    "P": "56668b", "p": "6e80a8", "Z": "404c6b", "z": "2f3851", "F": "8494ba",
    # boots
    "A": "7a4526", "a": "985b3a", "G": "55301a", "V": "3a2216",
}

img = [[None] * 64 for _ in range(64)]


def put(x0, y0, rows):
    for dy, row in enumerate(rows):
        for dx, ch in enumerate(row):
            img[y0 + dy][x0 + dx] = PAL[ch]


def rev(rows):
    return [r[::-1] for r in rows]


def fill(x0, y0, w, h, ch):
    put(x0, y0, [ch * w] * h)


# ---------------------------------------------------------------- head

HEAD_TOP = [
    "DHHhHHHD",
    "HHhgHHHD",
    "HhggHhHH",
    "HHhHHhgH",
    "HHHHhggH",
    "DHhHHhHH",
    "HhgHHHhD",
    "HHHhHHHH",
]
HEAD_BOTTOM = [
    "kkkkkkkk",
    "kkkkkkkk",
    "kKkkkkKk",
    "KKkkkkKK",
    "KKKkkKKK",
    "KKKKKKKK",
    "DKKKKKKD",
    "DDKKKKDD",
]
HEAD_FRONT = [
    "DHhgghHD",
    "HHHhHHHD",
    "HDDSSDDH",
    "HLLSSLLH",
    "kWJssJWk",
    "SwISSIwS",
    "SbSkkSbS",
    "kSSSSSSk",
]
# right side: x0 = back of head, x7 = face edge
HEAD_RIGHT = [
    "dDHHHhHH",
    "DHHhHHHH",
    "DHHHHHhH",
    "DHHHHHHD",
    "DHHkKSDS",
    "DDHkkSSS",
    "dDHSSSSS",
    "dDDKkkkk",
]
HEAD_BACK = [
    "DHHhHHHD",
    "HHhgHHHD",
    "HHhHHhHD",
    "DHHHHhHD",
    "DHHHHHHD",
    "DDHHHHDD",
    "dDHDHDDd",
    "DkkkkkkD",
]
put(8, 0, HEAD_TOP)
put(16, 0, HEAD_BOTTOM)
put(0, 8, HEAD_RIGHT)
put(8, 8, HEAD_FRONT)
put(16, 8, rev(HEAD_RIGHT))
put(24, 8, HEAD_BACK)

# hat layer: bangs, side volume, nape tufts
HAT_TOP = [
    "hHHgHHhH",
    "HhgHHhHH",
    "HHHhgHHh",
    "hHHHHhHH",
    "HHhHHHgH",
    "HgHHhHHH",
    "HHHhHHgH",
    "hHgHHhHh",
]
HAT_FRONT = [
    "hHgHHgHh",
    "HHHhHHHH",
    "H..hD..H",
    "D......D",
    "........",
    "........",
    "........",
    "........",
]
HAT_RIGHT = [
    "HHhHHHhH",
    "HHHHhHHH",
    "DHHHH..H",
    "DHH....D",
    "DH......",
    "D.......",
    "........",
    "........",
]
HAT_BACK = [
    "HhHHgHHH",
    "HHhHHHhH",
    "........",
    "........",
    "........",
    "........",
    "HD.HH.DH",
    ".D....D.",
]
put(40, 0, HAT_TOP)
put(32, 8, HAT_RIGHT)
put(40, 8, HAT_FRONT)
put(48, 8, rev(HAT_RIGHT))
put(56, 8, HAT_BACK)

# ---------------------------------------------------------------- body

BODY_TOP = [
    "NNTCCTNN",
    "NNCccCNN",
    "NNCCCCRN",
    "MNNNNNRM",
]
BODY_BOTTOM = ["ZZZZZZZZ", "ZZZZZZZZ", "zZZZZZZz", "zzzzzzzz"]
BODY_FRONT = [
    "MNCCCCNM",
    "NnTCcTNM",
    "NnTECTRM",
    "NnuTERNM",
    "NnTuRTNM",
    "NnTRuTNM",
    "NnRTTuNM",
    "NRuTTuNM",
    "QQRYYRQQ",
    "ZPPPPPPZ",
    "ZPPpPPPZ",
    "zZPPPPZz",
]
BODY_BACK = [
    "MNCCCCNM",
    "MNNEENNM",
    "MRNNNNNM",
    "MNRNNnNM",
    "MNNRNNNM",
    "MNNNRNNM",
    "MNNNNRNM",
    "MNNNNNRM",
    "QQQQQQQQ",
    "ZPPPPPPZ",
    "ZPPPPPPZ",
    "zZZZZZZz",
]
# x0 = back edge, x3 = front edge
BODY_RIGHT = ["MNNN"] * 8 + ["QQQQ", "ZPPZ", "ZPPZ", "zZZz"]
put(20, 16, BODY_TOP)
put(28, 16, BODY_BOTTOM)
put(16, 20, BODY_RIGHT)
put(20, 20, BODY_FRONT)
put(28, 20, rev(BODY_RIGHT))
put(32, 20, BODY_BACK)

# jacket layer: raised collar points, scarf knot, satchel on the hip
JACKET_FRONT = [
    "NM....MN",
    "...Cc...",
    "...EC...",
    "...E....",
    "........",
    "........",
    "........",
    "rRr.....",
    "RYR.....",
    "RRQ.....",
    "QQQ.....",
    "........",
]
JACKET_BACK = [
    "NM.CC.MN",
    "..CCCC..",
    "...EE...",
    "........",
    "........",
    "........",
    "........",
    "........",
    "........",
    "........",
    "........",
    "........",
]
JACKET_RIGHT = ["." * 4] * 12
JACKET_LEFT = [
    "....",
    "....",
    "....",
    "....",
    "....",
    "....",
    "....",
    "rRrR",
    "RRRR",
    "RQRR",
    "QQQQ",
    "....",
]
put(16, 36, JACKET_RIGHT)
put(20, 36, JACKET_FRONT)
put(28, 36, rev(JACKET_LEFT))
put(32, 36, JACKET_BACK)

# ---------------------------------------------------------------- arms

# outer side at x0, inner side at x3 (front view of the right arm)
ARM = [
    "tTTu",
    "TTTu",
    "TTuu",
    "tTTu",
    "uuuU",
    "sSSk",
    "SSSk",
    "SSSk",
    "SSSk",
    "SSSk",
    "SSkK",
    "kkkK",
]
ARM_BAND = ARM[:8] + ["QRRQ", "RrRR"] + ARM[10:]
ARM_TOP = ["tTTT", "TTTT", "TTTu", "TTuu"]
ARM_BOTTOM = ["kkkk", "kkkk", "kKKk", "KKKK"]
SLEEVE = ["...."] * 3 + ["tTTu", "uuuU"] + ["...."] * 7

# right arm: right(40) front(44) left(48) back(52), top(44,16) bottom(48,16)
put(44, 16, ARM_TOP)
put(48, 16, ARM_BOTTOM)
put(40, 20, ARM)
put(44, 20, ARM)
put(48, 20, rev(ARM))
put(52, 20, rev(ARM))
for x in (40, 44, 48, 52):
    put(x, 36, SLEEVE)

# left arm (leather bracer): right(32) front(36) left(40) back(44), top(36,48) bottom(40,48)
put(36, 48, rev(ARM_TOP))
put(40, 48, ARM_BOTTOM)
put(32, 52, ARM_BAND)
put(36, 52, rev(ARM_BAND))
put(40, 52, rev(ARM_BAND))
put(44, 52, ARM_BAND)
for x in (48, 52, 56, 60):
    put(x, 52, SLEEVE)

# ---------------------------------------------------------------- legs

LEG = [
    "PPPZ",
    "PPPZ",
    "pPPZ",
    "PPZZ",
    "PPPZ",
    "PPPZ",
    "FFFZ",
    "ZZZz",
    "aAAG",
    "AAAG",
    "AAGG",
    "VVVV",
]
LEG_TOP = ["PPPP", "PPPP", "PPPZ", "ZZZZ"]
LEG_BOTTOM = ["VVVV"] * 4
CUFF = ["...."] * 6 + ["FFFF", "ZZZZ", "aaaa"] + ["...."] * 3

# right leg: right(0) front(4) left(8) back(12), top(4,16) bottom(8,16)
put(4, 16, LEG_TOP)
put(8, 16, LEG_BOTTOM)
put(0, 20, LEG)
put(4, 20, LEG)
put(8, 20, rev(LEG))
put(12, 20, rev(LEG))
for x in (0, 4, 8, 12):
    put(x, 36, CUFF)

# left leg: right(16) front(20) left(24) back(28), top(20,48) bottom(24,48)
put(20, 48, rev(LEG_TOP))
put(24, 48, LEG_BOTTOM)
put(16, 52, LEG)
put(20, 52, rev(LEG))
put(24, 52, rev(LEG))
put(28, 52, LEG)
for x in (0, 4, 8, 12):
    put(x, 52, CUFF)


# ---------------------------------------------------------------- output


def rgba(c):
    if c is None:
        return (0, 0, 0, 0)
    return (int(c[0:2], 16), int(c[2:4], 16), int(c[4:6], 16), 255)


def write_png(path, pixels):
    h, w = len(pixels), len(pixels[0])
    raw = b"".join(b"\x00" + bytes(v for p in row for v in p) for row in pixels)

    def chunk(tag, data):
        c = struct.pack(">I", len(data)) + tag + data
        return c + struct.pack(">I", zlib.crc32(tag + data) & 0xFFFFFFFF)

    with open(path, "wb") as f:
        f.write(b"\x89PNG\r\n\x1a\n")
        f.write(chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0)))
        f.write(chunk(b"IDAT", zlib.compress(raw, 9)))
        f.write(chunk(b"IEND", b""))


def region(x0, y0, w, h):
    return [[rgba(img[y0 + j][x0 + i]) for i in range(w)] for j in range(h)]


def blit(canvas, src, cx, cy):
    for j, row in enumerate(src):
        for i, p in enumerate(row):
            if p[3]:
                canvas[cy + j][cx + i] = p


def preview(path, scale=12):
    """Front, right side and back views (base + outer layer flattened), side by side."""
    bg = (40, 40, 48, 255)
    views = []
    # front: viewer's left = character's right
    v = [[bg] * 16 for _ in range(32)]
    for base, over in (((8, 8, 8, 8), (40, 8, 8, 8)),):
        blit(v, region(*base), 4, 0)
        blit(v, region(*over), 4, 0)
    blit(v, region(20, 20, 8, 12), 4, 8)
    blit(v, region(20, 36, 8, 12), 4, 8)
    blit(v, region(44, 20, 4, 12), 0, 8)
    blit(v, region(44, 36, 4, 12), 0, 8)
    blit(v, region(36, 52, 4, 12), 12, 8)
    blit(v, region(52, 52, 4, 12), 12, 8)
    blit(v, region(4, 20, 4, 12), 4, 20)
    blit(v, region(4, 36, 4, 12), 4, 20)
    blit(v, region(20, 52, 4, 12), 8, 20)
    blit(v, region(4, 52, 4, 12), 8, 20)
    views.append(v)
    # right side
    v = [[bg] * 16 for _ in range(32)]
    blit(v, region(0, 8, 8, 8), 4, 0)
    blit(v, region(32, 8, 8, 8), 4, 0)
    blit(v, region(16, 20, 4, 12), 6, 8)
    blit(v, region(16, 36, 4, 12), 6, 8)
    blit(v, region(0, 20, 4, 12), 6, 20)
    blit(v, region(0, 36, 4, 12), 6, 20)
    blit(v, region(40, 20, 4, 12), 6, 8)
    blit(v, region(40, 36, 4, 12), 6, 8)
    views.append(v)
    # back: viewer's left = character's left
    v = [[bg] * 16 for _ in range(32)]
    blit(v, region(24, 8, 8, 8), 4, 0)
    blit(v, region(56, 8, 8, 8), 4, 0)
    blit(v, region(32, 20, 8, 12), 4, 8)
    blit(v, region(32, 36, 8, 12), 4, 8)
    blit(v, region(44, 52, 4, 12), 0, 8)
    blit(v, region(60, 52, 4, 12), 0, 8)
    blit(v, region(52, 20, 4, 12), 12, 8)
    blit(v, region(52, 36, 4, 12), 12, 8)
    blit(v, region(28, 52, 4, 12), 4, 20)
    blit(v, region(12, 52, 4, 12), 4, 20)
    blit(v, region(12, 20, 4, 12), 8, 20)
    blit(v, region(12, 36, 4, 12), 8, 20)
    views.append(v)
    # face close-up
    v = [[bg] * 16 for _ in range(32)]
    face = region(8, 8, 8, 8)
    hat = region(40, 8, 8, 8)
    for j in range(8):
        for i in range(8):
            p = hat[j][i] if hat[j][i][3] else face[j][i]
            for a in range(2):
                for b in range(2):
                    v[8 + j * 2 + a][i * 2 + b] = p
    views.append(v)

    gap = 2
    width = 16 * len(views) + gap * (len(views) - 1)
    canvas = [[bg] * width for _ in range(32)]
    for n, vv in enumerate(views):
        blit(canvas, vv, n * (16 + gap), 0)
    big = [[p for p in row for _ in range(scale)] for row in canvas for _ in range(scale)]
    write_png(path, big)


if __name__ == "__main__":
    write_png(sys.argv[1], [[rgba(c) for c in row] for row in img])
    if len(sys.argv) > 2:
        preview(sys.argv[2])
