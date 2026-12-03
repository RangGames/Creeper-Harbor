"""Harbor NPC skins (64x64 classic), one generator for every story NPC.

Style of the user's example sheets in Desktop/스킨/스킨 예시 (read pixel by pixel):
- eyes 3 wide: warm-brown lash row, outer sclera (lavender over white), 2x2 iris (dark over light).
  No shine on the base layer; one white glint pixel on the hat layer. No mouth.
- bearded faces (examples: guitar player, king, dwarf, old scholar, lumberjack): a thick brow row,
  2-row eyes, a mustache that sticks out on the hat layer, and below it the beard on both sides of a
  strip of skin. Long beards carry on down the chest as vertical locks on the jacket layer.
- hair in vertical locks of 2-3 tones; clothes in large 2-3 tone blocks with a few 2x1 fold marks,
  pocket edges, buttons and buckles. Warm shadows, no 1px noise.
- the outer layer carries the 3D parts: bangs, hats, mustaches, collars, belts, cuffs, boot rims, soles.

Each character is a palette, a few style choices and a list of small details.
Usage: python3 npc_skins.py <out dir> [only_id ...]  -> <out dir>/<id>.png
"""

import os
import struct
import sys
import zlib

BASE_PAL = {
    # skin (mid, light, shade, deep)
    "S": "ffc9a0", "s": "ffd9b6", "k": "f3a67a", "K": "de8a62",
    # hair (mid, light, highlight, shade, deep)
    "H": "e8863a", "h": "f6a453", "g": "ffc070", "D": "c8652a", "d": "9e4a20",
    # beard and brows (mid, light, shade)
    "B": "b8bec6", "b": "d4d8de", "q": "8e949c",
    # eyes
    "L": "6a3524", "W": "ffffff", "w": "d4d6f2", "J": "1d6f6a", "I": "3fb2a2",
    # shirt (mid, light, shade, deep)
    "T": "f6f1e6", "t": "ffffff", "u": "ddd5c4", "U": "c2b8a4",
    # outer garment (mid, light, shade, deep)
    "N": "3f63a8", "n": "5a82c8", "M": "2e4a86", "O": "223868",
    # accent: scarf, trim, band (mid, light, shade)
    "C": "36b4a6", "c": "62d4c3", "E": "23857b",
    # leather (mid, light, shade)
    "R": "a86438", "r": "c47e4a", "Q": "7c4422",
    # brass (mid, shade)
    "Y": "ffc94a", "y": "d39a2c",
    # trousers (mid, light, shade, deep) and turned-up cuff (light, shade)
    "P": "50689c", "p": "6683b8", "Z": "3e5384", "z": "31426b", "F": "86a0d0", "f": "6f8bc0",
    # boots (mid, light, shade) and soles (light, shade)
    "A": "8a5230", "a": "a86a42", "G": "643820", "X": "f3ead6", "x": "d8ccb2",
    # headwear (mid, light, shade)
    "V": "2e4a86", "v": "ffaa98", "m": "223868",
    # skirt (mid, light, shade)
    "1": "2aa8a0", "2": "4cc8bc", "3": "1e8a84",
    # small accessory (mid, light) and metal (mid, shade)
    "o": "ff7a8a", "e": "ffd0d8", "i": "c8ccd4", "j": "9aa0aa",
}


def parts(arm_w):
    """part -> (u, v, w, h, d) in the 64x64 classic layout."""
    return {
        "head": (0, 0, 8, 8, 8), "hat": (32, 0, 8, 8, 8),
        "body": (16, 16, 8, 12, 4), "jacket": (16, 32, 8, 12, 4),
        "rarm": (40, 16, arm_w, 12, 4), "rsleeve": (40, 32, arm_w, 12, 4),
        "larm": (32, 48, arm_w, 12, 4), "lsleeve": (48, 48, arm_w, 12, 4),
        "rleg": (0, 16, 4, 12, 4), "rpants": (0, 32, 4, 12, 4),
        "lleg": (16, 48, 4, 12, 4), "lpants": (0, 48, 4, 12, 4),
    }


def face_rect(p, face):
    u, v, w, h, d = p
    return {
        "top": (u + d, v, w, d), "bottom": (u + d + w, v, w, d),
        "right": (u, v + d, d, h), "front": (u + d, v + d, w, h),
        "left": (u + d + w, v + d, d, h), "back": (u + 2 * d + w, v + d, w, h),
    }[face]


def rev(rows):
    return [r[::-1] for r in rows]


def blank(w, h):
    return ["." * w for _ in range(h)]


def paint(rows, x, y, text):
    """Write text into rows at (x, y); '.' in text keeps what is there."""
    row = list(rows[y])
    for i, ch in enumerate(text):
        if ch != "." and 0 <= x + i < len(row):
            row[x + i] = ch
    rows[y] = "".join(row)
    return rows


def recolor(rows, mapping):
    return ["".join(mapping.get(ch, ch) for ch in r) for r in rows]


class Skin:
    def __init__(self, pal, slim):
        self.pal = pal
        self.parts = parts(3 if slim else 4)
        self.img = [[None] * 64 for _ in range(64)]

    def size(self, part, face):
        _, _, w, h = face_rect(self.parts[part], face)
        return w, h

    def put(self, part, face, rows):
        x0, y0, w, h = face_rect(self.parts[part], face)
        assert len(rows) == h and all(len(r) == w for r in rows), (part, face, w, h, rows)
        for dy, row in enumerate(rows):
            for dx, ch in enumerate(row):
                if ch != ".":
                    self.img[y0 + dy][x0 + dx] = self.pal[ch]

    def dot(self, part, face, x, y, text):
        """Small detail: text at face-local (x, y), '.' skips."""
        x0, y0, w, h = face_rect(self.parts[part], face)
        for i, ch in enumerate(text):
            if ch != "." and x + i < w:
                self.img[y0 + y][x0 + x + i] = self.pal[ch]

    def png(self, path):
        raw = b""
        for row in self.img:
            raw += b"\x00"
            for c in row:
                raw += bytes.fromhex(c) + b"\xff" if c else b"\x00\x00\x00\x00"

        def chunk(t, d):
            return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

        with open(path, "wb") as f:
            f.write(b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", 64, 64, 8, 6, 0, 0, 0)))
            f.write(chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


# ---------------------------------------------------------------- head

# Read off every frame of the example GIFs (Desktop/스킨/스킨 예시):
# - Hair volume lives on the hat layer: separate 1-2 px locks of uneven length with stepped tips.
#   Tones run light at the top-front (g, h) to mid (H) to shade (D) at lock gaps and lower edges
#   to deep (d) at tips and undersides. Never black outlines: the base layer under the locks is the
#   dark hair tone, so the 1 px gaps between overlay locks read as depth when the head turns.
# - The top of the head carries at most a few 1 px strokes in the combing direction. No patterns,
#   no noise. Corners at the back of the hat layer are left open so the silhouette is uneven.
# - One darker skin row under the bangs (hair shadow), lighter skin on the lower face, no mouth.
# - Eyes: brow or lash row directly on the eye, 2 eye rows, a 2 px iris (dark over light) with a
#   white glint at the upper inner corner, and one sclera column on the outer side (lavender over
#   white). Women: lash row with a flick, blush below. Old men: a single squinting row.
# - Ears: shaded skin left open in a gap of the side hair, between the sideburn and the back hair.
# - Old men: white brows and the mustache on the hat layer (they stand out), the mustache drooping
#   at both ends and wrapping onto the sides to meet the sideburns. Full beards: mustache bar,
#   blocks at the jaw corners and a chin band with skin left in the middle, darker lower edge,
#   wrapping onto the sides and showing on the underside of the hat layer.

# hat layer, top face: row 7 is the front edge, x0 the character's right
TOPS = {
    "short": [".DHHHHD.", "DHHHDHHD", "HHHHDHHH", "HHHDHHHH", "HhHDHHhH", "HhhHhhhH", "hhghhghh", "hgghgggh"],
    "messy": ["D.HD.HD.", "HDHHHHHD", "HHHDHHHH", "HHHHDHHH", "HhHHDHhH", "hhHhhhhh", "hghhghhg", "hgghgghg"],
    "parted": [".HHHHHH.", "HHHHHHHH", "HDHHHHDH", "HHHHDHHH", "HhHHDhHH", "hhHHDhhH", "hghHDhgh", "ghhHDhhg"],
    "back": ["DHDHHDHD", "HDHHHHDH", "HHDHHDHH", "HhDHHDhH", "hHHhhHHh", "hhHhhHhh", "hghhhhgh", "ghgghggh"],
}
# hat layer, front: bangs (rows 0-3). Old men add brows and mustache below.
BANGS = {
    "short": ["hgghhggh", "HhhHhhHH", "DHH.DH.D", "d.d....d", "........", "........", "........", "........"],
    "messy": ["hghhghgh", "HhHHhHhH", "DH.DH.HD", "d.D...Dd", "........", "........", "........", "........"],
    "fringe": ["hgghhggh", "HhhHhhHH", "HHDHHDHH", "D.H.D.HD", "........", "........", "........", "........"],
    "parted": ["hghDDhgh", "HhD..DhH", "HD....DH", "D......D", "........", "........", "........", "........"],
    "old": ["hgghhggh", "Hh.hh.hH", "D......D", "........", "........", "........", "........", "........"],
    "slick": ["hgghhggh", "HHhHHhHH", "D......D", "........", "........", "........", "........", "........"],
}
# hat layer, right side: x0 back, x7 front. Rows 4-5 at x4-5 stay open where the ear is.
SIDES = {
    "short": ["HHHHHHhh", "HDHHHDHh", "HDHHDHHH", "DHDHHDH.", "DHD...D.", "d.D...d.", "..d.....", "........"],
    "messy": ["HHHHHhhg", "HDHHDHHh", "DHDHHDHH", "DHDDHDH.", "DdD...D.", "d.d...d.", "d.......", "........"],
    "bob": ["HHHHHHhh", "HDHHHDHh", "HDHHDHHH", "DHDHDHDH", "DHDHDHD.", "DHDdHDd.", "dDd.Dd..", "........"],
    "long": ["HHHHHHhh", "HDHHHDHh", "HDHHDHHH", "DHDHDHDH", "DHDHDHD.", "DHDdHDd.", "dDdHDdD.", "d.dDd.d."],
    "bun": ["HHHHHHhh", "HDHHHDHh", "HDHHDHHH", "DHDHDHDH", "DHD.DHD.", "dHD.dHd.", ".d...d..", "........"],
    "back": ["HHHHHHhh", "HDHHDHHh", "DHDHHDHH", "DHDH..D.", "dDd...D.", ".d....d.", "........", "........"],
}
BACKS = {
    "short": ["HHHHHHHH", "HDHHHDHH", "HDHHDHHD", "DHHDHHDH", "DHDDHDDH", "dD.dD.dD", ".d..d..d", "........"],
    "messy": ["HHHHHHHH", "HDHHDHHD", "DHHDHHDH", "DHDHDDHD", "dDHdDHdD", "d.Dd.dD.", ".d..d..d", "........"],
    "bob": ["HHHHHHHH", "HDHHHDHH", "HDHHDHHD", "DHHDHHDH", "HDHDHDHD", "DHDDHDDH", "dDdDdDdD", ".d.dd.d."],
    "long": ["HHHHHHHH", "HDHHHDHH", "HDHHDHHD", "DHHDHHDH", "HDHDHDHD", "DHDDHDDH", "dDHdDHdD", "d.Dd.Dd."],
    "bun": ["HHhhhhHH", "HhgghhDH", "HhghhhDH", "HDhhhDDH", "DHDDDDHD", "DHDHHDHD", "dD.dD.dD", ".d..d..."],
    "ponytail": ["HHHHHHHH", "DHDHHDHD", "HDHDDHDH", "DHDQQDHD", "dD.hD.Dd", "...hD...", "...hD...", "...dd..."],
}
HAIR_STYLE = {
    # hair -> (top, side, back)
    "short": ("short", "short", "short"),
    "messy": ("messy", "messy", "messy"),
    "bob": ("parted", "bob", "bob"),
    "long": ("parted", "long", "long"),
    "bun": ("parted", "bun", "bun"),
    "ponytail": ("back", "back", "ponytail"),
}


def head(skin, c):
    style = c["hair"]
    top_k, side_k, back_k = HAIR_STYLE[style]
    female = c.get("female")
    old = c.get("old")
    beard = c.get("beard")
    covered_ears = side_k in ("bob", "long")

    # ---- base layer: the dark hair tone under the locks, the face, ears
    face = [
        "DDDDDDDD",
        "DDDDDDDD",
        "kkkkkkkk",  # hair shadow under the bangs
        "LLLSSLLL",  # brow (men) or lash row (women), directly on the eye
        "wJWSSWJw",  # sclera (outer), iris dark with the glint at the inner corner
        "WIISSIIW",
        "SsSSSSsS",  # lighter under the eyes
        "kSSSSSSk",
    ]
    side = [
        "DDDDDDDD",
        "DDDDDDDD",
        "DDDDDDDD",
        "DDDDkkDk",
        "DDDDsKDk",  # ear: light rim, shaded inside, sideburn in front of it
        "dDDDkKDk",
        "kdDDkkkk",
        "kkkkkkkk",
    ]
    back = ["DDDDDDDD"] * 6 + ["dDDdDDdD", "KkkkkkkK"]
    bottom = ["kkkkkkkk", "kkkkkkkk", "kkkkkkkk", "KkkkkkkK", "KKkkkkKK", "KKKKKKKK", "dKKKKKKd", "ddKKKKdd"]
    if covered_ears:
        side = ["DDDDDDDD"] * 3 + ["DDDDDDDk", "DDDDDDDk", "DDDDDDkk", "DDDDDkkk", "dDdDdkkk"]
        back = ["DDDDDDDD"] * 7 + ["dDdddDdd"]
        bottom = ["kkkkkkkk", "kkkkkkkk", "KkkkkkkK", "dKkkkkKd", "dKKKKKKd", "dKKKKKKd", "ddKKKKdd", "dddddddd"]

    hat = {
        "top": list(TOPS[top_k]),
        "front": list(BANGS[c.get("bangs", "old" if old else ("slick" if style == "ponytail" else "short"))]),
        "right": list(SIDES[side_k]),
        "back": list(BACKS[back_k]),
        "bottom": blank(8, 8),
    }
    if covered_ears:
        # the underside of the hanging hair shows at the sides and back of the hat layer
        hat["bottom"] = ["d......d"] * 6 + ["dddddddd", "dddddddd"]

    if female:
        face[2] = "DkkkkkkD"
        face[6] = "kvSSSSvk"  # blush under the eyes
        face[7] = "SSSSSSSS"
        # lash flick at the outer corner, onto the side of the head
        paint(side, 7, 3, "L")
        hat["right"][3] = hat["right"][3][:7] + "."

    if old:
        # white brows and a squint on a brow ridge; brows sit on the hat layer and droop outward
        face[2] = "kkkkkkkk"
        face[3] = "kkkSSkkk"
        face[4] = "wIJSSJIw"
        face[5] = "SSSkkSSS"  # nose
        face[6] = "SSSSSSSS"
        face[7] = "sSSSSSSs"
        paint(hat["front"], 0, 3, "bbB..Bbb")
        paint(hat["front"], 0, 4, "q......q")
    elif beard in ("full", "long"):
        face[3] = "kkkSSkkk"
        paint(hat["front"], 0, 3, "BBB..BBB")  # thick brows stand out

    if beard in ("moustache", "full", "long"):
        # mustache bar under the nose, drooping ends that wrap onto the sides
        paint(hat["front"], 0, 6, ".bbbbbb.")
        paint(hat["front"], 0, 7, "qB....Bq")
        for rows in (hat["right"],):
            paint(rows, 7, 5, "b")
            paint(rows, 6, 6, "qB")
            paint(rows, 7, 7, "q")
    if beard == "moustache":
        # sideburns run down the side and meet the mustache
        paint(hat["right"], 6, 3, "Bb")
        paint(hat["right"], 6, 4, "qB")
        paint(side, 6, 3, "B.")
        paint(side, 6, 4, "q")
        paint(side, 6, 5, "q")
    if beard == "full":
        face[6] = "SSqqqqSS"
        face[7] = "BBkSSkBB"
        paint(hat["front"], 0, 7, "BBq..qBB")
        paint(hat["right"], 5, 5, ".BB")
        paint(hat["right"], 4, 6, "qBBB")
        paint(hat["right"], 4, 7, "qqBB")
        paint(side, 5, 5, ".qB")
        paint(side, 4, 6, "qBBB")
        paint(side, 3, 7, "qBBBB")
        hat["bottom"][0] = "qBBqqBBq"
        hat["bottom"][1] = "qq....qq"
        bottom[0] = "BBBBBBBB"
        bottom[1] = "qBBBBBBq"
    if beard == "long":
        face[6] = "SqqqqqqS"
        face[7] = "BBBqqBBB"
        paint(hat["front"], 0, 7, "BbBBBBbB")
        paint(hat["right"], 4, 5, "..qBb")
        paint(hat["right"], 4, 6, "qBBBB")
        paint(hat["right"], 3, 7, "qBBBBB")
        paint(side, 4, 6, "qBBB")
        paint(side, 3, 7, "qBBBB")
        hat["bottom"][0] = "BBBBBBBB"
        hat["bottom"][1] = "qBBBBBBq"
        hat["bottom"][2] = "qqBBBBqq"
        bottom[0] = bottom[1] = "BBBBBBBB"
        bottom[2] = "qBBBBBBq"
    if beard == "stubble":
        face[6] = "SsSSSSsS"
        face[7] = "kbbbbbbk"
        paint(side, 5, 6, "bbb")
        paint(side, 6, 7, "bb")
        bottom[0] = "bbbbbbbb"

    if c.get("brows") and not (old or beard in ("full", "long")):
        face[3] = "bBBSSBBb"

    hw = c.get("headwear")
    if hw == "bandana":
        hat["top"] = ["CCCCCCEE", "CCCCCCCE", "CCCCCCCE", "CCCCCCCC", "CccCCCCC", "cccCCCCC", "ccCCCCCC", "cCCCCCCC"]
        for f in ("front", "right", "back"):
            hat[f][0] = "ccCCCCCC" if f == "front" else "CCCCCCCC"
            hat[f][1] = "EEEEEEEE"
    if c.get("flower"):
        paint(hat["front"], 5, 0, ".eo")
        paint(hat["front"], 5, 1, "eoo")
        paint(hat["right"], 6, 0, "eo")
        paint(hat["right"], 6, 1, "oo")
    if c.get("hairpin"):
        paint(hat["front"], 5, 1, "YY")
        paint(hat["front"], 5, 2, "yy")

    skin.put("head", "top", ["DDDDDDDD"] * 6 + ["HHHHHHHH", "HHHHHHHH"])
    skin.put("head", "front", face)
    skin.put("head", "right", side)
    skin.put("head", "left", rev(side))
    skin.put("head", "back", back)
    skin.put("head", "bottom", bottom)
    for f, rows in hat.items():
        if f == "right":
            skin.put("hat", "right", rows)
            skin.put("hat", "left", rev(rows))
        else:
            skin.put("hat", f, rows)


# ---------------------------------------------------------------- body

SHIRT_FRONT = ["tTTTTTTu", "tTTTTTuu", "TTTTTTTu", "TTTTTTuu", "TtTTTTTu", "TTTTTuTu", "uTTTTTuU", "uuTTTTuU"]
SHIRT_BACK = ["uTTTTTTu", "TTTTTTTu", "TTTuuTTu", "TTTTTTTu", "TTTTTTuu", "uTTTTTTu", "uTTTTTuU", "UuuTTuuU"]
SHIRT_SIDE = ["TTTt", "TTTt", "uTTT", "uTTT", "TTTT", "uTTT", "uuTT", "UuuU"]


def body(skin, c):
    top = c.get("top", "shirt")
    belt = c.get("belt", True)
    collar = c.get("collar")

    front, back, side = list(SHIRT_FRONT), list(SHIRT_BACK), list(SHIRT_SIDE)
    if c.get("placket"):
        for r in range(1, 8):
            paint(front, 3, r, "u")
        paint(front, 3, 2, "t")
        paint(front, 3, 5, "t")
    if collar == "scarf":
        front[0], front[1], front[2] = "tTCCCCTu", "tTcCCETu", "TTTCETTu"
        back[0], back[1] = "uTCCCCTu", "TTTEETTu"
    elif collar == "vneck":
        front[0], front[1] = "tTkSSkTu", "tTTkkTTu"
    elif collar == "cravat":
        front[0], front[1], front[2], front[3] = "tTcCCcTu", "tTTCETTu", "TTTcCTTu", "TTTCETuu"
    elif collar == "open":
        front[0], front[1] = "tTSSSSTu", "tTTkkTTu"
    if top == "tank":
        front[0] = "STTkkTTS"
        back[0] = "STTTTTTS"

    waist = "QQQyyQQQ" if belt else "ZPPZPPPZ"
    front += [waist, "ZPPZPPPZ", "ZPPZPPZz", "zZPPPPZz"]
    back += ["QQQQQQQQ" if belt else "ZPPPPPPZ", "ZPPPPPPZ", "ZPZPPZPZ", "zZZZZZZz"]
    side += ["QQQQ" if belt else "ZPPZ", "ZPPZ", "ZPPZ", "zZZz"]
    if top == "overall":
        for r in range(0, 3):
            paint(front, 0, r, ".P....P.")
        for r in range(3, 9):
            front[r] = paint([front[r]], 0, 0, ".pPPPPZ.")[0]
        paint(front, 0, 3, ".YPPPPY.")
        front[8] = "ZPPPPPPZ"
        paint(front, 2, 4, "ZZZZ")
        paint(front, 2, 5, "PpPZ")
        paint(front, 2, 6, "PPPZ")
        for r in range(0, 6):
            paint(back, 0, r, ".P....P.")
        paint(back, 0, 2, "..P..P..")
        paint(back, 0, 3, "...PP...")
        for r in range(4, 9):
            back[r] = "ZPPPPPPZ"
        side = ["TTTt", "TTTt", "uTTT", "uTTT", "PPPZ", "PPPZ", "PPPZ", "PPZZ", "ZPPZ", "ZPPZ", "ZPPZ", "zZZz"]
    if top == "wrap":
        for r in range(4, 8):
            front[r] = "SSSSSSSk" if r < 7 else "kSSSSSkK"
            back[r] = "SSSSSSSk" if r < 7 else "kSSSSSkK"
        side[4:8] = ["SSSS", "SSSS", "SSSS", "kkkk"]
        front[3] = "uTTTTTuU"
        back[3] = "uTTTTTuU"
    if c.get("beard") == "long":
        # long beard down the chest on the base layer, flat locks like the scholar example
        paint(front, 1, 0, "BBBbbB")
        paint(front, 1, 1, "qBBbBq")
        paint(front, 2, 2, "BBbB")
        paint(front, 2, 3, "qBBq")
        paint(front, 3, 4, "Bq")
    if c.get("stripes"):
        stripe = {"T": "V", "t": "V", "u": "m", "U": "m"}
        for rows in (front, back, side):
            for r in range(8):
                if (r // 2) % 2 == 1:
                    rows[r] = "".join(stripe.get(ch, ch) for ch in rows[r])
    skin.put("body", "front", front)
    skin.put("body", "back", back)
    skin.put("body", "right", side)
    skin.put("body", "left", rev(side))
    skin.put("body", "top", ["tTTTTTTu", "TTTTTTTu", "TTTTTTTU", "uTTTTTTU"])
    skin.put("body", "bottom", ["ZZZZZZZZ", "ZZZZZZZZ", "zZZZZZZz", "zzzzzzzz"])
    jacket(skin, c)


def jacket(skin, c):
    kind = c.get("outer")
    J = {k: blank(*skin.size("jacket", k)) for k in ("front", "back", "right", "left", "top")}
    legs = None  # pants-layer extension: (front, outer side, back, inner side, apron?)

    if kind in ("vest", "coat", "cloak"):
        length = {"vest": 8, "coat": 12, "cloak": 12}[kind]
        for r in range(length):
            J["front"][r] = "nN....NM" if r < 4 else "NN....NM"
            J["back"][r] = ("NnNNNNNM" if r < 3 else "NNNNNNNM")
            J["right"][r] = "NNNn" if r < 3 else "NNNN"
            J["left"][r] = "NNNN" if r < 3 else "MNNN"
        # folds and seams
        paint(J["back"], 3, 4, "MM")
        J["front"][length - 1] = "MM....MO"
        J["back"][length - 1] = "MMMMMMMO"
        J["right"][length - 1] = J["left"][length - 1] = "MMMM"
        J["top"] = ["nNNNNNNM", "NNNNNNNM", "NNN..NNM", "MNNNNNNM"]
        if c.get("lapels", kind == "coat"):
            paint(J["front"], 1, 0, "nn..nn")
            paint(J["front"], 2, 1, "n..n")
            paint(J["front"], 2, 2, "M..M")
        if kind in ("vest", "coat") and c.get("pockets", True):
            pr = 5 if kind == "vest" else 8
            paint(J["front"], 0, pr, "MM....MM")
        if c.get("buttons"):
            for r in (3, 5, 7):
                paint(J["front"], 1, r, "Y....Y")
        if c.get("trim"):
            for r in range(length):
                paint(J["front"], 1, r, "C....C" if r >= 2 else "")
            J["front"][length - 1] = "CC....CC"
            J["back"][length - 1] = "CCCCCCCC"
            J["right"][length - 1] = J["left"][length - 1] = "CCCC"
            J["top"] = ["CcCCCCcC", "CNNNNNNC", "CNN..NNC", "CCCCCCCC"]
            J["front"][0] = "CcC..cCC"
            J["front"][1] = "CCc..CCE"
        if c.get("gold_edge"):
            for r in range(length):
                paint(J["front"], 1, r, "Y....Y")
            J["front"][length - 1] = "YY....YY"
            J["back"][length - 1] = "YYyYYyYY"
            J["right"][length - 1] = J["left"][length - 1] = "YyYY"
        if kind == "cloak":
            J["front"][11] = "N.N...N."
            J["back"][11] = "N.NN.NN."
            paint(J["back"], 1, 6, "OO")
            paint(J["back"], 1, 7, "OO")
            paint(J["front"], 6, 8, "O")
            paint(J["front"], 6, 9, "O")
        if c.get("coat_len") == "knee" or kind == "cloak":
            n = 6 if kind == "coat" else 7
            last = "MMMM"
            if c.get("trim"):
                last = "CCCC"
            if c.get("gold_edge"):
                last = "YyYY"
            if kind == "cloak":
                last = "N.N."
            col = ["NNNN"] * (n - 1) + [last] + ["...."] * (12 - n)
            back = ["NNNN"] * (n - 1) + [last] + ["...."] * (12 - n)
            front = [(("C" if c.get("trim") else "Y" if c.get("gold_edge") else "N") + "...") if i < n - 1 else (last[0] + "...") if i == n - 1 else "...." for i in range(12)]
            legs = (front, col, back, None, False)
    elif kind == "parka":
        for r in range(11):
            J["front"][r] = "nNNMYNNM" if r < 4 else "NNNMMNNM"
            J["back"][r] = "NnNNNNNM" if r < 3 else "NNNNNNNM"
            J["right"][r] = "NNNn" if r < 3 else "NNNN"
            J["left"][r] = "MNNN"
        J["front"][0] = J["back"][0] = "CcCCcCCE"
        J["right"][0] = J["left"][0] = "CcCC"
        J["front"][1] = "CCcEECcC"
        paint(J["front"], 0, 7, "MM....MM")
        paint(J["front"], 0, 8, "nN....Nn")
        paint(J["back"], 2, 5, "MM")
        J["front"][11] = "CcCCCcCE"
        J["back"][11] = "CCcCCCcE"
        J["right"][11] = J["left"][11] = "CcCC"
        J["top"] = ["CcCCCCcC", "CCCCCCCE", "CCC..CCE", "NNNNNNNM"]
        col = ["NNNN", "NNNN", "CcCC"] + ["...."] * 9
        legs = (col, col, col, col, False)
    elif kind == "apron":
        st = c.get("strap", "n")
        J["front"][0] = "." + st + "...." + st + "."
        J["front"][1] = "." + st + "...." + st + "."
        for r in range(2, 12):
            J["front"][r] = ".nNNNNM." if r < 5 else ".NNNNNM."
        J["front"][6] = ".NnnnnM."
        J["front"][7] = ".NMNNMM."
        J["front"][8] = ".NMMMMM."
        J["front"][11] = ".MMMMMO."
        J["back"][0] = "..." + c.get("strap", "n") * 2 + "..."
        J["back"][7] = "nnnnnnnn"
        J["back"][8] = "...nn..."
        J["back"][9] = "...n.n.."
        J["right"][7] = J["left"][7] = "nnnn"
        fr = ["NNNM", "NNNM", "NMNM", "NNNM", "NNNM", "MMMO"] + ["...."] * 6
        legs = (fr, blank(4, 12), blank(4, 12), None, True)
    elif kind == "poncho":
        for r in range(8):
            J["front"][r] = "NNNNNNNM"
            J["back"][r] = "NNNNNNNM"
            J["right"][r] = J["left"][r] = "NNNN"
        J["front"][0] = "nNN..NNM"
        J["front"][1] = "nNNNNNNM"
        for r in (4, 5):
            J["front"][r] = J["back"][r] = "CCEECCEE" if r == 4 else "EECCEECC"
            J["right"][r] = J["left"][r] = "CCEE" if r == 4 else "EECC"
        J["front"][7] = J["back"][7] = "MOMOMOMO"
        J["right"][7] = J["left"][7] = "MOMO"
        J["top"] = ["nNNNNNNM", "NNN..NNM", "NNNNNNNM", "MNNNNNNM"]
        # backpack over the poncho: flap, buckle, rolled blanket on top
        for r in range(1, 11):
            J["back"][r] = paint([J["back"][r]], 1, 0, "RRRRRQ" if r > 3 else "rrrrrQ")[0]
        J["back"][0] = ".CCCCCE."
        J["back"][1] = ".cCCCCE."
        paint(J["back"], 1, 4, "QQQQQQ")
        paint(J["back"], 3, 5, "Yy")
        paint(J["back"], 2, 7, "rRRr")
        paint(J["back"], 2, 8, "RRRQ")
        J["back"][10] = ".QQQQQQ."
        for r in range(0, 8):
            paint(J["front"], 0, r, "R" if r else ".")
            paint(J["front"], 7, r, "Q" if r else ".")
        paint(J["front"], 0, 3, "Y")
        paint(J["front"], 7, 3, "y")
    elif kind == "corset":
        J["front"][0] = ".N....N."
        for r in range(1, 9):
            J["front"][r] = "nNNXXNNM" if r % 2 == 0 else "NNNMMNNM"
            J["back"][r] = "NNNNNNNM"
            J["right"][r] = J["left"][r] = "NNNN"
        J["front"][1] = "nNNMMNNM"
        J["front"][8] = J["back"][8] = "MMMMMMMO"
        J["right"][8] = J["left"][8] = "MMMM"
    elif kind == "sash":
        diag = ["....CE..", "...CE...", "..CE....", ".CE.....", "CE......", "E......."]
        for r, s in enumerate(diag):
            paint(J["front"], 0, r + 1, s)
            paint(J["back"], 0, r + 1, s[::-1])
        J["front"][0] = paint([J["front"][0]], 0, 0, ".....CE.")[0]

    if c.get("belt", True) and kind not in ("coat", "cloak", "parka", "apron"):
        J["front"][8] = "QRRYyRRQ"
        J["back"][8] = "QRRRRRRQ"
        J["right"][8] = J["left"][8] = "RRRQ"
    if c.get("hair") == "long" and c.get("headwear") != "hood":
        for r in range(5):
            paint(J["back"], 1, r, "HhHDhH" if r < 4 else "DHDDHD")
    if c.get("hair") == "ponytail":
        for r in range(4):
            paint(J["back"], 3, r, "hD" if r < 3 else "D.")
    if c.get("locks"):
        for r, ch in enumerate("HHDd"):
            paint(J["front"], 1, r, ch)
            paint(J["front"], 6, r, ch)
    if c.get("necklace"):
        paint(J["front"], 1, 0, "e....e")
        paint(J["front"], 2, 1, "W..W")
        paint(J["front"], 3, 2, "oe")

    skin.put("jacket", "front", J["front"])
    skin.put("jacket", "back", J["back"])
    skin.put("jacket", "right", J["right"])
    skin.put("jacket", "left", J["left"])
    skin.put("jacket", "top", J["top"])
    c["_legs"] = legs


# ---------------------------------------------------------------- arms and legs


def limb_faces(w, segs):
    """Four faces of a limb from vertical segments (rows, light, mid, shade, deep, kind).
    kind 'cloth' gets one 2x1 fold mark, 'hand' gets darker fingers at the bottom."""
    front, outer, back, inner = [], [], [], []
    for n, L, M, S, D, kind in segs:
        for r in range(n):
            last = r == n - 1 and n > 2
            f = [M] * (w - 1) + [S]
            o = [M, M, M, M]
            b = [S] + [M] * (w - 1)
            i = [S, M, M, S]
            if r < 2 and n > 3:
                f[0] = L
                o[1] = o[2] = L
            if kind == "cloth" and n >= 6 and r == n // 2:
                f[1] = S
                if w > 3:
                    f[2] = S
            if kind == "hand" and r >= n - 2:
                f = [M] * (w - 1) + [S] if r == n - 2 else [S] * (w - 1) + [D]
                o = [M, M, M, S] if r == n - 2 else [S, S, S, D]
            if last and kind != "hand":
                f = [S] * (w - 1) + [D]
                o = [S, S, S, S]
                b = [D] + [S] * (w - 1)
                i = [D, S, S, D]
            front.append("".join(f))
            outer.append("".join(o))
            back.append("".join(b))
            inner.append("".join(i))
    assert len(front) == 12, segs
    return front, outer, back, inner


def put_limb(skin, part, faces, mirror):
    """faces = front, outer, back, inner. Right limbs: outer = right face; left limbs mirrored."""
    front, outer, back, inner = faces
    if mirror:
        skin.put(part, "front", rev(front))
        skin.put(part, "back", rev(back))
        skin.put(part, "left", rev(outer))
        skin.put(part, "right", inner)
    else:
        skin.put(part, "front", front)
        skin.put(part, "back", back)
        skin.put(part, "right", outer)
        skin.put(part, "left", rev(inner))


def arms(skin, c):
    w, _ = skin.size("rarm", "front")
    kind = c.get("outer")
    sleeve = c.get("sleeve", "rolled")
    coated = kind in ("coat", "cloak", "parka")
    cloth = ("n", "N", "M", "O", "cloth") if coated else ("t", "T", "u", "U", "cloth")
    hand = ("s", "S", "k", "K", "hand")
    arm = ("s", "S", "k", "K", "skin")
    glove = ("r", "R", "Q", "Q", "hand")
    hands = glove if c.get("gloves") else hand
    if coated or sleeve == "long":
        segs = [(10, *cloth), (2, *hands)]
    elif sleeve == "rolled":
        segs = [(5, *cloth), (5, *arm), (2, *hands)]
    elif sleeve == "short":
        segs = [(3, *cloth), (7, *arm), (2, *hands)]
    else:  # bare
        segs = [(10, *arm), (2, *hands)]
    faces = limb_faces(w, segs)
    if c.get("stripes") and not coated:
        stripe = {"T": "V", "t": "V", "u": "m", "U": "m"}
        n = segs[0][0]
        faces = tuple([("".join(stripe.get(ch, ch) for ch in row) if r < n and (r // 2) % 2 == 1 else row)
                       for r, row in enumerate(f)] for f in faces)
    top_ch = cloth[1] if segs[0][5] == "cloth" else "S"
    for part, mirror in (("rarm", False), ("larm", True)):
        put_limb(skin, part, faces, mirror)
        skin.put(part, "top", [top_ch * w] * 4)
        skin.put(part, "bottom", [hands[1] * w] * 3 + [hands[2] * w])

    # outer layer: cuffs, rolls, epaulettes, drapes
    lay = {k: blank(w if k in ("front", "back") else 4, 12) for k in ("front", "outer", "back", "inner")}

    def band(r, chars):
        for k in lay:
            n = len(lay[k][0])
            lay[k][r] = (chars * 4)[:n]

    if coated:
        cuff = ("C", "E") if c.get("trim") or kind == "parka" else ("n", "M")
        if c.get("gold_edge"):
            cuff = ("Y", "M")
        band(8, cuff[0])
        band(9, cuff[1])
    elif sleeve == "rolled":
        band(3, "t")
        band(4, "u")
    elif sleeve == "short":
        band(2, "u")
    if kind == "poncho":
        for r in range(5):
            band(r, "N" if r not in (2, 3) else ("CCEE" if r == 2 else "EECC"))
        band(4, "M")
    if kind == "vest":
        band(0, "N")
        lay["back"][1] = "N" * w
        lay["outer"][1] = "NNNN"
    if c.get("epaulettes"):
        lay["outer"][0] = "YyYY"
        lay["outer"][1] = "y..y"
        lay["front"][0] = ("Y" * w)
        lay["back"][0] = ("y" * w)
    if c.get("bracelet"):
        band(9, "Y")
    if c.get("gloves") and coated:
        band(10, "r")
    for part, mirror in (("rsleeve", False), ("lsleeve", True)):
        put_limb(skin, part, (lay["front"], lay["outer"], lay["back"], lay["inner"]), mirror)
        if c.get("epaulettes"):
            skin.put(part, "top", ["Y" * w, "y" * w, "Y" * w, "y" * w])


def legs(skin, c):
    boots = c.get("boots", "boots")
    pants = ("p", "P", "Z", "z", "cloth")
    if boots == "tall":
        segs = [(5, *pants), (7, "a", "A", "G", "G", "boot")]
    elif boots == "sandals":
        segs = [(9, *pants), (3, "s", "S", "k", "K", "boot")]
    else:
        segs = [(8, *pants), (4, "a", "A", "G", "G", "boot")]
    if c.get("shorts"):
        segs = [(4, *pants), (3, "s", "S", "k", "K", "skin"), (5, "a", "A", "G", "G", "boot")]
    front, outer, back, inner = limb_faces(4, segs)
    if boots not in ("sandals",):
        # toe cap and heel
        front[10] = "aaAG"
        front[11] = "GGGG"
        back[11] = "GGGG"
    if c.get("knee_patch"):
        front[4] = "PFfZ"
        front[5] = "PffZ"
    for part, mirror in (("rleg", False), ("lleg", True)):
        put_limb(skin, part, (front, outer, back, inner), mirror)
        skin.put(part, "top", ["PPPP", "PPPP", "PPPZ", "ZZZZ"])
        skin.put(part, "bottom", ["xxxx", "xXXx", "xXXx", "xxxx"] if boots != "sandals" else ["xxxx"] * 4)

    lay = blank(4, 12)
    if c.get("cuffs"):
        lay[6], lay[7] = "FFFF", "ffff"
    if c.get("shorts"):
        lay[6], lay[7] = "....", "...."
        lay[2], lay[3] = "FFFF", "ffff"
        lay[7] = "aaaA"
    if boots == "tall":
        lay[5], lay[6] = "aaaa", "AAAG"
    elif boots == "boots":
        lay[8] = "aaaA"
    if c.get("boot_ring"):
        lay[8] = "YYYy"
    if boots == "sandals":
        lay[10] = "RrRQ"
    lay[11] = "XXXx"
    lf, lo, lb, li = list(lay), list(lay), list(lay), list(lay)

    skirt = c.get("skirt")
    if skirt:
        for r in range(skirt):
            last = r == skirt - 1
            lf[r] = "3333" if last else ("2111" if r < 2 else "1113")
            lo[r] = "3333" if last else ("1211" if r < 2 else "1111")
            lb[r] = "3333" if last else "3111"
            li[r] = "3333" if last else "3113"
        if c.get("skirt_pattern"):
            for r in (2, 3):
                lf[r] = "1" + c["skirt_pattern"][r - 2] + "1" + "3"
                lo[r] = c["skirt_pattern"][r - 2] * 2 + "11"
    ext = c.get("_legs")
    if ext:
        ef, eo, eb, ei, apron = ext
        for r in range(12):
            if ef[r] != "....":
                lf[r] = ef[r] if apron else paint([lf[r]], 0, 0, ef[r])[0]
            if eo[r] != "....":
                lo[r] = eo[r]
            if eb[r] != "....":
                lb[r] = eb[r]
            if ei and ei[r] != "....":
                li[r] = ei[r]
    for part, mirror in (("rpants", False), ("lpants", True)):
        put_limb(skin, part, (lf, lo, lb, li), mirror)


def build(c, out):
    c = dict(c)
    pal = dict(BASE_PAL)
    pal.update(c.get("pal", {}))
    skin = Skin(pal, c.get("slim", False))
    head(skin, c)
    body(skin, c)
    arms(skin, c)
    legs(skin, c)
    for part, face, x, y, text in c.get("details", []):
        skin.dot(part, face, x, y, text)
    skin.png(out)


# ---------------------------------------------------------------- characters

SKIN = {"S": "ffc79f", "s": "ffd6ae", "k": "efab82", "K": "de906c", "w": "c4cce4"}
OLD_SKIN = {"S": "ffbc84", "s": "ffcc9c", "k": "eea16e", "K": "de8b5e", "w": "c4cce4"}
TAN_SKIN = {"S": "e8a878", "s": "f4bd8e", "k": "d08a5c", "K": "b86e44", "w": "c4cce4"}
# white hair: warm greys, never pure white (old scholar example: #ecebe2 down to #aaa294)
WHITE_HAIR = {"H": "dcd6cc", "h": "e4e0d7", "g": "ecebe2", "D": "c4bcb0", "d": "aaa294", "L": "9a958a",
              "b": "ecebe2", "B": "dcd8d0", "q": "c0b8ac"}
CREAM = {"T": "ffe9b6", "t": "fff4d4", "u": "edd09b", "U": "d9b584"}
DARK_BOOTS = {"A": "474651", "a": "514f59", "G": "3d3f45", "X": "34353c", "x": "2d2d35"}
BROWN_BOOTS = {"A": "88553c", "a": "9a6647", "G": "693829", "X": "4e3027", "x": "3e241c"}
GOLD = {"Y": "ffc143", "y": "ed9e2e"}

CHARACTERS = {
    # 항구 안내원 레오 (20대 남성): chestnut hair, cream shirt, navy vest, teal scarf, satchel strap
    "reo": {
        "hair": "short", "outer": "vest", "collar": "scarf", "sleeve": "rolled", "belt": True,
        "cuffs": True,
        "pal": {**SKIN, **CREAM, **BROWN_BOOTS, **GOLD,
                "H": "e8863a", "h": "f6a453", "g": "ffc070", "D": "c8652a", "d": "9e4a20", "L": "8a4224",
                "J": "1d6f6a", "I": "3fb2a2",
                "N": "3f63a8", "n": "5a82c8", "M": "2e4a86", "O": "223868",
                "C": "36b4a6", "c": "62d4c3", "E": "23857b",
                "R": "a86438", "r": "c47e4a", "Q": "7c4422",
                "P": "50689c", "p": "6683b8", "Z": "3e5384", "z": "31426b", "F": "86a0d0", "f": "6f8bc0"},
        "details": [("jacket", "front", 5, 2, "rR"), ("jacket", "front", 4, 3, "rR"), ("jacket", "front", 3, 4, "rR"),
                    ("jacket", "front", 2, 5, "rR"), ("jacket", "front", 1, 6, "rR"), ("jacket", "front", 0, 7, "rRQ"),
                    ("jacket", "front", 0, 9, "rRR"), ("jacket", "front", 0, 10, "RYR"), ("jacket", "front", 0, 11, "QQQ"),
                    ("jacket", "back", 1, 2, "Rr"), ("jacket", "back", 2, 3, "Rr"), ("jacket", "back", 3, 4, "Rr"),
                    ("jacket", "back", 4, 5, "Rr"), ("jacket", "back", 5, 6, "Rr"), ("jacket", "back", 6, 7, "Rr")],
    },
    # 항구장 한솔 (60대 남성): white hair, grey brows, short white beard, navy officer coat with
    # gold buttons and epaulettes, white collar
    "hansol": {
        "hair": "short", "beard": "moustache", "old": True,
        "outer": "coat", "buttons": True, "collar": "scarf", "sleeve": "long", "epaulettes": True,
        "pal": {**OLD_SKIN, **WHITE_HAIR, **GOLD, **DARK_BOOTS,
                "J": "2b4a7a", "I": "5a86c8",
                "N": "2e4a86", "n": "3f63a8", "M": "223868", "O": "1a2a50",
                "C": "fff4e4", "c": "ffffff", "E": "dcd4c4",
                "P": "2e3a5e", "p": "3e4c74", "Z": "242e4a", "z": "1c2238"},
        "details": [("jacket", "front", 2, 9, "Y"), ("jacket", "front", 5, 9, "Y"),
                    ("rsleeve", "front", 0, 7, "YYYY"), ("lsleeve", "front", 0, 7, "YYYY"),
                    ("rsleeve", "right", 0, 7, "YYYY"), ("lsleeve", "left", 0, 7, "YYYY")],
    },
    # 길드 마스터 석주 (50대 남성): dark hair and full beard, tan, teal-striped shirt, leather
    # dungaree apron, black belt with a gold buckle (after the striped bearded sailor example)
    "bawi": {
        "hair": "short", "beard": "full", "stripes": True,
        "outer": "apron", "strap": "R", "sleeve": "rolled", "belt": False,
        "pal": {**TAN_SKIN, **CREAM, **GOLD, **DARK_BOOTS,
                "H": "5a3a28", "h": "74503a", "g": "8e6a4e", "D": "40281a", "d": "2c1a10", "L": "2c1a10",
                "B": "5a3826", "b": "74503a", "q": "3c2416", "J": "2e5a2a", "I": "5a8a3a",
                "V": "4c938c", "m": "387277",
                "N": "b96137", "n": "ca7744", "M": "9c643e", "O": "8d5132",
                "R": "71432f", "r": "8d5132", "Q": "2d2d35",
                "P": "6a5a4a", "p": "806e5c", "Z": "54483c", "z": "40362c"},
        "details": [("jacket", "front", 0, 8, "QQQYyQQQ"), ("jacket", "back", 0, 8, "QQQQQQQQ"),
                    ("jacket", "right", 0, 8, "QQQQ"), ("jacket", "left", 0, 8, "QQQQ")],
    },
    # 수족관 관장 이슬 (20대 후반 여성): long navy hair over the shoulders, cream blouse with a teal
    # ribbon, lavender long cardigan, plum long skirt (slim arms)
    "iseul": {
        "slim": True, "female": True, "hair": "long", "bangs": "fringe", "locks": True,
        "outer": "coat", "coat_len": "hip", "lapels": False, "buttons": True,
        "collar": "scarf", "sleeve": "long", "belt": False, "skirt": 10,
        "pal": {**SKIN, **CREAM, **BROWN_BOOTS,
                "H": "3a3f6e", "h": "535a92", "g": "6e78b4", "D": "2a2c52", "d": "1c1d3a", "L": "2a2c52",
                "J": "5a3080", "I": "a070d0",
                "N": "b89ae0", "n": "d0b8f4", "M": "9478c4", "O": "7a5ea8",
                "Y": "fff4d4", "y": "edd09b",
                "C": "4c938c", "c": "5cb0a8", "E": "387277",
                "1": "5a4a8e", "2": "7262aa", "3": "40346c",
                "P": "5a4a8e", "p": "7262aa", "Z": "40346c", "z": "302858"},
    },
    # 사육사 나린 (10대 후반 여성): orange bob with a teal clip, teal shirt, laced leather corset,
    # teal shorts, tall brown boots (after the orange-haired girl example)
    "aquarium_keeper": {
        "female": True, "hair": "bob", "bangs": "fringe", "locks": True,
        "outer": "corset", "sleeve": "rolled", "belt": True, "shorts": True,
        "pal": {**SKIN, **BROWN_BOOTS, **GOLD,
                "H": "f48034", "h": "ff9a42", "g": "ffb866", "D": "e16827", "d": "cf521d", "L": "9c643e",
                "J": "296320", "I": "8ba241",
                "T": "438484", "t": "4c938c", "u": "387277", "U": "2b5b64",
                "N": "b96137", "n": "ca7744", "M": "9c643e", "O": "8d5132", "X": "ffe9b6",
                "R": "71432f", "r": "8d5132", "Q": "5a3424",
                "C": "4c938c", "E": "387277",
                "P": "438484", "p": "4c938c", "Z": "387277", "z": "2b5b64", "F": "4c938c", "f": "387277",
                "A": "ca7744", "a": "dc8d52", "G": "b96137"},
        "details": [("hat", "front", 5, 1, "CC"), ("hat", "front", 5, 2, "EE"), ("hat", "right", 6, 1, "CC")],
    },
    # 어시장 상인 덕수 (40대 남성): black hair, stubble, tan, orange tee, navy rubber apron, tall white boots
    "fish_market": {
        "hair": "short", "beard": "stubble",
        "outer": "apron", "sleeve": "short", "belt": False, "boots": "tall",
        "pal": {**TAN_SKIN,
                "H": "2e2a2a", "h": "46403e", "g": "605854", "D": "1e1a1a", "d": "120f0f", "L": "1e1a1a",
                "b": "c08a6a", "J": "3a2414", "I": "7a5030",
                "N": "2e4a6e", "n": "446a96", "M": "223852", "O": "182838",
                "T": "e86a3a", "t": "f68a56", "u": "c8522a", "U": "a84020",
                "P": "4a4a52", "p": "5e5e68", "Z": "3a3a40", "z": "2c2c32",
                "A": "e8e8ec", "a": "ffffff", "G": "c4c4cc", "X": "8a8a94", "x": "6e6e78",
                "i": "c8ccd4", "j": "9aa0aa"},
        "details": [("jacket", "front", 5, 3, "ii"), ("jacket", "front", 5, 4, "j")],
    },
    # 낚시용품점 주인 소이 (20대 여성): brown hair in a bun with locks over the shoulders, navy-striped
    # shirt, cream apron with orange straps, brown trousers, dark boots (after the apron girl example)
    "tackle_keeper": {
        "female": True, "hair": "bun", "bangs": "fringe", "locks": True, "stripes": True,
        "outer": "apron", "strap": "Y", "sleeve": "rolled", "belt": False,
        "pal": {**SKIN, **CREAM, **DARK_BOOTS, **GOLD,
                "H": "a9664b", "h": "b37453", "g": "c88a64", "D": "9b5741", "d": "8f5338", "L": "72433b",
                "J": "324c92", "I": "466dab",
                "V": "466dab", "m": "3c5d9e",
                "N": "ffecbc", "n": "fff6dc", "M": "edd2a0", "O": "dcb88a",
                "C": "466dab", "E": "324c92",
                "P": "8f5338", "p": "a26d49", "Z": "72433b", "z": "5e352e"},
    },
    # 조선공 태석 (30대 남성): messy black hair, white tee, denim overalls, tool belt, leather gloves
    "shipwright": {
        "hair": "messy", "bangs": "messy",
        "top": "overall", "collar": None, "sleeve": "short", "belt": False, "gloves": True,
        "knee_patch": True,
        "pal": {**TAN_SKIN, **BROWN_BOOTS,
                "H": "2c3040", "h": "444a5e", "g": "5e6680", "D": "1c1f2c", "d": "12141e", "L": "12141e",
                "J": "5a3a1e", "I": "a8743e",
                "T": "f4f4f0", "t": "ffffff", "u": "dcdcd4", "U": "c4c4bc",
                "P": "4a6a9e", "p": "5e82b8", "Z": "3a5482", "z": "2c4066", "F": "7a98c8", "f": "5e82b8",
                "R": "8a5a32", "r": "a8723e", "Q": "6a4224", "i": "c8ccd4", "j": "9aa0aa"},
        "details": [
            ("jacket", "front", 0, 8, "QRRRRRRQ"), ("jacket", "front", 0, 9, "rR...Rr."),
            ("jacket", "front", 0, 10, "RQ....QR"), ("jacket", "front", 6, 9, "jR"), ("jacket", "front", 6, 10, "Ri"),
            ("jacket", "back", 0, 8, "QRRRRRRQ"), ("jacket", "right", 0, 8, "RRRQ"), ("jacket", "left", 0, 8, "QRRR"),
            ("jacket", "right", 1, 9, "Rr"), ("jacket", "right", 1, 10, "QR"),
        ],
    },
    # 늪지 은둔자 (70대 남성): long messy grey hair, long grey beard down the chest, ragged moss cloak, rope belt
    "hermit": {
        "hair": "long", "bangs": "messy", "beard": "long", "old": True,
        "outer": "cloak", "sleeve": "long", "belt": True,
        "pal": {**OLD_SKIN, **BROWN_BOOTS,
                "H": "a6aca2", "h": "bcc2b8", "g": "d0d6cc", "D": "8a9488", "d": "6e786c", "L": "7a8478",
                "B": "c2c8be", "b": "d8ddd4", "q": "9aa296", "J": "3a4a3a", "I": "6a8a62",
                "N": "53603d", "n": "64714a", "M": "455434", "O": "6e5c40",
                "T": "8a7656", "t": "a08c6a", "u": "6e5c40", "U": "54442e",
                "R": "c8b07a", "r": "dcc896", "Q": "a8905e", "Y": "a8905e", "y": "8a7448",
                "P": "6e5c40", "p": "866e50", "Z": "54442e", "z": "403422"},
        "details": [("jacket", "front", 0, 8, "rR"), ("jacket", "front", 6, 8, "Rr"),
                    ("jacket", "front", 7, 9, "Q"), ("jacket", "front", 7, 10, "R")],
    },
    # 등대지기 한결 (70대 남성): white hair tied back, long cream-white beard down the chest, brown
    # long coat with cream trim (after the old scholar example)
    "hangyeol": {
        "hair": "ponytail", "beard": "long", "old": True,
        "outer": "coat", "coat_len": "knee", "trim": True, "sleeve": "long", "belt": True,
        "pal": {**OLD_SKIN, **WHITE_HAIR, **BROWN_BOOTS, **GOLD,
                "L": "8a8478", "B": "fff1d3", "b": "fff8e8", "q": "e6d1b3", "J": "395d87", "I": "67bcd8",
                "N": "77543e", "n": "7e5d43", "M": "6d4a37", "O": "644031",
                "C": "f2e1c2", "c": "fff1d3", "E": "e6d1b3",
                "T": "64714a", "t": "737d52", "u": "53603d", "U": "455434",
                "R": "aa885d", "r": "c0a070", "Q": "7e6f5b",
                "P": "594c47", "p": "635650", "Z": "4f423e", "z": "453835"},
    },
    # 산호섬 족장 해란 (30대 여성): long black hair over the shoulders with a flower, tan, leather
    # wrap top, gold sash and bracelets, patterned teal sarong, sandals
    "coral": {
        "female": True, "hair": "long", "bangs": "parted", "flower": True, "necklace": True, "locks": True,
        "outer": "sash", "top": "wrap", "sleeve": "bare", "belt": False, "bracelet": True,
        "skirt": 9, "skirt_pattern": "22", "boots": "sandals",
        "pal": {"S": "d89068", "s": "e8a67c", "k": "c07650", "K": "a4603e", "w": "c4cce4", "v": "e07a62",
                "H": "3a3440", "h": "4e4656", "g": "665c70", "D": "2a2430", "d": "1c1622", "L": "2a2430",
                "J": "1e5a4a", "I": "3aa88e",
                "T": "a86438", "t": "c47e4a", "u": "8a4e2a", "U": "6e3c20",
                "C": "ffc143", "c": "ffd870", "E": "ed9e2e", **GOLD,
                "1": "2aa8a0", "2": "6ad8c8", "3": "1e8a84",
                "P": "2aa8a0", "p": "4cc8bc", "Z": "1e8a84", "z": "166a66",
                "R": "a86438", "r": "c47e4a", "Q": "7c4422", "X": "c47e4a", "x": "a86438",
                "o": "ff6a8a", "e": "ffd0dc"},
    },
    # 협만 사냥꾼 설아 (20대 여성): long silver hair over the shoulders, ice-blue eyes, cream shirt,
    # brown leather vest with gold buttons, olive trousers, boots with gold rings, gloves, quiver
    # (after the backpack adventurer example)
    "seori": {
        "female": True, "hair": "long", "locks": True,
        "outer": "vest", "buttons": True, "sleeve": "long", "belt": True, "gloves": True, "boot_ring": True,
        "pal": {"S": "ffd8c0", "s": "ffe6d4", "k": "f2b494", "K": "de9a7c", "w": "c4cce4", "v": "ffb4a8",
                "H": "dfe6f0", "h": "f2f6fa", "g": "ffffff", "D": "b8c4d4", "d": "96a4b8", "L": "7a8aa4",
                "J": "1e5a8a", "I": "5ab8e8", **CREAM, **GOLD, **BROWN_BOOTS,
                "N": "965b37", "n": "a76e43", "M": "7a4632", "O": "693829",
                "R": "88553c", "r": "9a6647", "Q": "693829",
                "P": "7a7732", "p": "8c843c", "Z": "676828", "z": "50551e"},
        "details": [
            ("jacket", "front", 5, 2, "RQ"), ("jacket", "front", 4, 3, "RQ"), ("jacket", "front", 3, 4, "RQ"),
            ("jacket", "front", 2, 5, "RQ"), ("jacket", "front", 1, 6, "RQ"),
            ("jacket", "back", 1, 1, "TT"), ("jacket", "back", 1, 2, "RR"), ("jacket", "back", 1, 3, "rR"),
            ("jacket", "back", 1, 4, "RR"), ("jacket", "back", 2, 5, "RR"), ("jacket", "back", 2, 6, "rR"),
            ("jacket", "back", 3, 7, "RQ")],
    },
    # 심해 연구원 지호 (20대 남성): messy auburn hair, cream shirt, white lab coat with teal trim,
    # colored tool pouches on the belt, beige trousers, boots with gold rings (after the goggles example)
    "morae": {
        "hair": "messy", "bangs": "messy",
        "outer": "coat", "coat_len": "hip", "trim": True, "sleeve": "long", "belt": True, "boot_ring": True,
        "pal": {**SKIN, **CREAM, **BROWN_BOOTS, **GOLD,
                "H": "8a4a2e", "h": "a8623e", "g": "c88050", "D": "6a3420", "d": "4a2214", "L": "4a2214",
                "J": "2e6a24", "I": "6aaa48",
                "N": "f2f4f6", "n": "ffffff", "M": "d0d6de", "O": "b0b8c4",
                "C": "4c938c", "c": "5cb0a8", "E": "387277",
                "R": "6a4a3a", "r": "7e5a48", "Q": "4e3428",
                "P": "a89a88", "p": "bcae9a", "Z": "8e8272", "z": "766a5c",
                "o": "e05a5a", "e": "b070d8"},
        "details": [("jacket", "front", 2, 9, "oo..ee"), ("jacket", "front", 2, 10, "oo..ee")],
    },
    # 떠돌이 행상 만복 (40대 남성): brown hair, stubble, red scarf, green-striped sleeves under a
    # green vest, brown trousers, big backpack (after the green merchant example)
    "peddler": {
        "hair": "short", "beard": "stubble", "stripes": True, "collar": "scarf",
        "outer": "vest", "sleeve": "long", "belt": True, "knee_patch": True, "boot_ring": True,
        "pal": {**SKIN, **CREAM, **BROWN_BOOTS, **GOLD,
                "H": "6a4430", "h": "84583e", "g": "9e6e50", "D": "4e3020", "d": "36200f", "L": "4e3020",
                "b": "d49a76", "J": "4a2a14", "I": "9a6a3a",
                "V": "8ba241", "m": "6a8030",
                "N": "64714a", "n": "737d52", "M": "53603d", "O": "455434",
                "C": "c9443a", "c": "e5675a", "E": "9a2e28",
                "R": "8a5a32", "r": "a8723e", "Q": "6a4224",
                "P": "88553c", "p": "9a6647", "Z": "7a4632", "z": "693829", "F": "b17c4b", "f": "9a6647"},
        "details": [("jacket", "back", 1, 1, "rrrrrQ"), ("jacket", "back", 1, 2, "rrrrrQ"), ("jacket", "back", 1, 3, "QQQQQQ"),
                    ("jacket", "back", 1, 4, "RRRRRQ"), ("jacket", "back", 1, 5, "RRYyRQ"), ("jacket", "back", 1, 6, "RRRRRQ"),
                    ("jacket", "back", 1, 7, "RRRRRQ"), ("jacket", "back", 1, 8, "RRRRRQ"), ("jacket", "back", 1, 9, "QQQQQQ"),
                    ("jacket", "back", 1, 0, "CCCCCE"),
                    ("jacket", "front", 0, 1, "R"), ("jacket", "front", 0, 2, "R"), ("jacket", "front", 0, 3, "Y"),
                    ("jacket", "front", 7, 1, "Q"), ("jacket", "front", 7, 2, "Q"), ("jacket", "front", 7, 3, "y")],
    },
    # 수상한 선장 (노년 유령 남성): long white hair and beard, pale green skin, glowing eyes, long teal
    # coat with gold edges and epaulettes, cravat, tall boots (after the pirate captain example)
    "captain": {
        "hair": "long", "beard": "long", "old": True, "locks": True,
        "outer": "coat", "coat_len": "knee", "gold_edge": True, "collar": "cravat",
        "sleeve": "long", "belt": True, "boots": "tall", "epaulettes": True,
        "pal": {"S": "c8d8c0", "s": "dce8d4", "k": "a8bca0", "K": "8aa084", "w": "b8d8cc",
                "H": "dfe2e6", "h": "eef0f2", "g": "ffffff", "D": "b8bec6", "d": "9aa0aa", "L": "8a949e",
                "B": "dfe2e6", "b": "f4f6f8", "q": "b8bec6", "J": "14604e", "I": "3ad8a8", **GOLD,
                "N": "1e4a52", "n": "2e6a72", "M": "143840", "O": "0c262c",
                "C": "f0ecdc", "c": "ffffff", "E": "d0ccbc",
                "T": "e8e4d4", "t": "f8f6ec", "u": "ccc6b2", "U": "b0aa96",
                "R": "4e3428", "r": "6a4a3a", "Q": "2e1e18",
                "P": "2a2a30", "p": "3a3a42", "Z": "1e1e24", "z": "16161a",
                "A": "2a2228", "a": "3e343a", "G": "1a1418", "X": "1a1418", "x": "100c10"},
        "details": [("jacket", "front", 2, 8, "QYyQ")],
    },
}


if __name__ == "__main__":
    out_dir = sys.argv[1]
    only = set(sys.argv[2:])
    os.makedirs(out_dir, exist_ok=True)
    for cid, spec in CHARACTERS.items():
        if only and cid not in only:
            continue
        build(spec, os.path.join(out_dir, cid + ".png"))
        print(cid)
