"""NPC Reo (lobby harbor guide) skin, 64x64 classic (wide arms).

Style follows the user's example sheets in Desktop/스킨/스킨 예시 (read pixel by pixel):
- eyes 3 wide x 3 rows: a thick warm-brown lash row, then outer sclera (lavender over white),
  a white highlight in the middle column over the iris, the dark iris on the inner column,
  lighter iris below. No mouth.
- one shadow row on the skin right under the bangs.
- large flat blocks of 2-3 tones, shadows shifted toward orange/red; no 1px stripes.
- the outer layer carries the 3D parts: bang locks, vest panels, rolled cuffs, scarf, soles.
- bright, saturated pastel palette.

Usage: python3 reo_skin.py <out.png> [preview.png]
"""

import struct
import sys
import zlib

PAL = {
    ".": None,
    # skin
    "S": "ffc9a0", "s": "ffd9b6", "k": "f3a67a", "K": "de8a62",
    # hair (warm orange chestnut)
    "H": "e8863a", "h": "f6a453", "g": "ffc070", "D": "c8652a", "d": "9e4a20",
    # eyes
    "L": "6a3524", "W": "ffffff", "w": "d4d6f2", "J": "1d6f6a", "I": "3fb2a2",
    # shirt
    "T": "f6f1e6", "t": "ffffff", "u": "ddd5c4", "U": "c2b8a4",
    # vest (navy blue)
    "N": "3f63a8", "n": "5a82c8", "M": "2e4a86", "O": "223868",
    # scarf (teal)
    "C": "36b4a6", "c": "62d4c3", "E": "23857b",
    # leather
    "R": "a86438", "r": "c47e4a", "Q": "7c4422",
    # brass
    "Y": "ffc94a", "y": "d39a2c",
    # trousers
    "P": "50689c", "p": "6683b8", "Z": "3e5384", "z": "31426b", "F": "86a0d0", "f": "6f8bc0",
    # boots
    "A": "8a5230", "a": "a86a42", "G": "643820", "X": "f3ead6", "x": "d8ccb2",
}

img = [[None] * 64 for _ in range(64)]


def put(x0, y0, rows):
    for dy, row in enumerate(rows):
        for dx, ch in enumerate(row):
            img[y0 + dy][x0 + dx] = PAL[ch]


def rev(rows):
    return [r[::-1] for r in rows]


# ---------------------------------------------------------------- head

HEAD_TOP = [
    "HHHHHHHH",
    "HHHHHHHH",
    "HHHHHHHH",
    "HHHHHHHH",
    "HHHHHHHH",
    "HHHHHHHH",
    "HHHHHHHH",
    "HHHHHHHH",
]
HEAD_BOTTOM = [
    "kkkkkkkk",
    "kkkkkkkk",
    "kkkkkkkk",
    "KkkkkkkK",
    "KKkkkkKK",
    "KKKKKKKK",
    "DKKKKKKD",
    "DDKKKKDD",
]
# eyes: cols 0-2 and 5-7; outer sclera (lavender over white), 2x2 iris (dark over light).
# No shine on the base layer: the white glint floats on the hat layer (HAT_FRONT row 4).
HEAD_FRONT = [
    "HHhhHHHD",
    "HHHHHHHH",
    "kkkSSkkk",
    "LLLSSLLL",
    "wJJSSJJw",
    "WIISSIIW",
    "SSSSSSSS",
    "kSSSSSSk",
]
# right side: x0 = back of head, x7 = temple
HEAD_RIGHT = [
    "DHHhHHhH",
    "HHhHHhHH",
    "HHHhHHHH",
    "DHHHHHHk",
    "DHHkKkSS",
    "DHHkKkSS",
    "dDHSkSSS",
    "dDkkkkkk",
]
HEAD_BACK = [
    "HHhHHhHD",
    "HhgHHhHD",
    "HhHHHHHD",
    "DHHhHHHD",
    "DHHHHhHD",
    "DDHHHHDD",
    "dDHDDHDd",
    "dkkkkkkd",
]
put(8, 0, HEAD_TOP)
put(16, 0, HEAD_BOTTOM)
put(0, 8, HEAD_RIGHT)
put(8, 8, HEAD_FRONT)
put(16, 8, rev(HEAD_RIGHT))
put(24, 8, HEAD_BACK)

# hat layer: chunky locks
HAT_TOP = [
    "DDHHHHDD",
    "DHHhhHHD",
    "HHhggHHH",
    "HHhggHHH",
    "HHHhhHHH",
    "DHHHHHHD",
    "HhHDDHhH",
    "hhHDDHhh",
]
HAT_FRONT = [
    "HhhHHhhH",
    "HHHDDHHH",
    "DH.HD.HD",
    "D..D...D",
    "..W...W.",
    "........",
    "........",
    "........",
]
HAT_RIGHT = [
    "HhhHHhhH",
    "HHHHHHHH",
    "DHHDHHHH",
    "DHHD..HD",
    "DHD....D",
    "D.D.....",
    "D.......",
    "........",
]
HAT_BACK = [
    "HhhHHhhH",
    "HHhDHhHH",
    "HHHDHHHD",
    "DHHDHHHD",
    "DHHDHHDD",
    "HDHDHHDH",
    "D.HD.HD.",
    ".D....D.",
]
put(40, 0, HAT_TOP)
put(32, 8, HAT_RIGHT)
put(40, 8, HAT_FRONT)
put(48, 8, rev(HAT_RIGHT))
put(56, 8, HAT_BACK)

# ---------------------------------------------------------------- body
# base: shirt, belt, trousers. outer layer: vest panels, strap, scarf, satchel.

BODY_TOP = [
    "TTCCCCTT",
    "TTCccCTT",
    "TTCCCCTT",
    "UTTTTTTU",
]
BODY_BOTTOM = ["ZZZZZZZZ", "ZZZZZZZZ", "zZZZZZZz", "zzzzzzzz"]
BODY_FRONT = [
    "TTCCCCTT",
    "TTuCCuTT",
    "TTTECTTT",
    "TtTTTTTu",
    "TtTTTTTu",
    "TTTTTTTu",
    "TTTTTTuu",
    "uTTTTuuU",
    "QQQYYQQQ",
    "ZPPPPPPZ",
    "ZPPPPPPZ",
    "zZPPPPZz",
]
BODY_BACK = [
    "TTCCCCTT",
    "TTTCCTTT",
    "TTTTTTTT",
    "TTTTTTTu",
    "TTTTTTTu",
    "TTTTTTuu",
    "uTTTTTuu",
    "uuTTTuuU",
    "QQQQQQQQ",
    "ZPPPPPPZ",
    "ZPPPPPPZ",
    "zZZZZZZz",
]
BODY_RIGHT = ["TTTT"] * 7 + ["uuuu", "QQQQ", "ZPPZ", "ZPPZ", "zZZz"]
put(20, 16, BODY_TOP)
put(28, 16, BODY_BOTTOM)
put(16, 20, BODY_RIGHT)
put(20, 20, BODY_FRONT)
put(28, 20, rev(BODY_RIGHT))
put(32, 20, BODY_BACK)

# vest panels + 2px strap from the left shoulder (viewer's right) to the satchel on the right hip
JACKET_FRONT = [
    "nN....Nn",
    "nN.cc.NN",
    "NN.EC.rR",
    "NN...rRM",
    "NN..rR.M",
    "NN.rR.NM",
    "NNrR..NM",
    "MrR...MM",
    "rRr.....",
    "RYR.....",
    "RRQ.....",
    "QQQ.....",
]
JACKET_BACK = [
    "NnCCCCnN",
    "NNNCCNNN",
    "NRNNNNNN",
    "NRRNNNNM",
    "NNRRNNNM",
    "NNNRRNNM",
    "NNNNRRNM",
    "MNNNNRRM",
    "........",
    "........",
    "........",
    "........",
]
# x0 = back edge, x3 = front edge
JACKET_RIGHT = ["NNNn"] * 2 + ["NNNN"] * 5 + ["MMMM"] + ["rRrR", "RRRR", "RQRR", "QQQQ"]
JACKET_LEFT = ["nNNN", "NNNN", "RNNN", "NNNN", "NNNN", "NNNN", "NNNN", "MMMM"] + ["...."] * 4
put(16, 36, JACKET_RIGHT)
put(20, 36, JACKET_FRONT)
put(28, 36, rev(JACKET_LEFT))
put(32, 36, JACKET_BACK)

# ---------------------------------------------------------------- arms
# outer side at x0, inner side at x3 (front face of the right arm)

ARM = [
    "tTTT",
    "TTTu",
    "TTTu",
    "TTuu",
    "uuuU",
    "SSSk",
    "SSSk",
    "sSSk",
    "SSSk",
    "SSkk",
    "SSkk",
    "kkkK",
]
ARM_TOP = ["tTTT", "TTTT", "TTTu", "TTuu"]
ARM_BOTTOM = ["kkkk", "kkkK", "kkKK", "KKKK"]
SLEEVE = ["...."] * 3 + ["tttt", "uuuu"] + ["...."] * 7
BRACER = ["...."] * 3 + ["tttt", "uuuu", "....", "....", "rRRr", "RYRR", "QQQQ", "....", "...."]

# right arm: right(40) front(44) left(48) back(52), top(44,16) bottom(48,16)
put(44, 16, ARM_TOP)
put(48, 16, ARM_BOTTOM)
put(40, 20, ARM)
put(44, 20, ARM)
put(48, 20, rev(ARM))
put(52, 20, rev(ARM))
for x in (40, 44, 48, 52):
    put(x, 36, SLEEVE)

# left arm: right(32) front(36) left(40) back(44), top(36,48) bottom(40,48); leather bracer
put(36, 48, rev(ARM_TOP))
put(40, 48, ARM_BOTTOM)
put(32, 52, ARM)
put(36, 52, rev(ARM))
put(40, 52, rev(ARM))
put(44, 52, ARM)
for x in (48, 52, 56, 60):
    put(x, 52, BRACER)

# ---------------------------------------------------------------- legs
# outer side at x0, inner side at x3 (front face of the right leg)

LEG = [
    "PPPZ",
    "pPPZ",
    "pPPZ",
    "PPPZ",
    "PPZZ",
    "PPPZ",
    "PPPZ",
    "ZZZz",
    "aAAG",
    "AAAG",
    "AAGG",
    "GGGG",
]
LEG_TOP = ["PPPP", "PPPP", "PPPZ", "ZZZZ"]
LEG_BOTTOM = ["xxxx", "xXXx", "xXXx", "xxxx"]
CUFF = ["...."] * 6 + ["FFFF", "ffff"] + ["...."] * 3 + ["XXXX"]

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
