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
    "V": "2e4a86", "v": "3f63a8", "m": "223868",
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

# hair in vertical locks: g highlight, h light, H mid, D shade, d deep
HAIR_TOP = ["DHhHDHhH", "DHhHDHhH", "DHhgDHhH", "HHhgDHHH", "HDhHHDhH", "HDhHHDhH", "HDHHHDhH", "DDHHDDHD"]
HAIR_BACK = ["HhhHDHhH", "HhhHDHhD", "DHhHDHHD", "DHHDDHHD", "DHHDHHHD", "dDHDDHDd", "dDHDDHDd", "dkkkkkkd"]
HAIR_RIGHT = ["HhhHDHhH", "HhhHDHhH", "DHhHDHHH", "DHHDDHHk", "DHHkKkSS", "DHHkKkSS", "dDHSkSSS", "dDkkkkkk"]

FACE = [
    "HHhgHHhD",
    "HHHHHHHH",
    "HHHHHHHH",
    "kkkSSkkk",
    "LLLSSLLL",
    "wJJSSJJw",
    "WIISSIIW",
    "kSSSSSSk",
]
# bearded: brow row, 2-row eyes, cheeks over the mustache line, beard around a strip of skin
FACE_BEARD = [
    "HHhgHHhD",
    "HHHHHHHH",
    "kkkkkkkk",
    "qBBSSBBq",
    "wJJSSJJw",
    "WIISSIIW",
    "BSSkkSSB",
    "BBkSSkBB",
]

HAT_TOP = ["HhhHDHhH", "HhgHDHgH", "DhgHDHhH", "DHhHHDhH", "HDhHHDhH", "HDHHHDHD", "HDHHDDHD", "DDHHDHHD"]
BANGS = {
    "swept": ["HhgHDhgH", "HhhHDhhH", "DHHDDHHD", "DH.HD.HD", "D..D...D", "........", "........", "........"],
    "messy": ["hH.HhH.H", "HhHgHhHD", "DHhDHHhD", "DHDHD.HD", "D.D....D", "........", "........", "........"],
    "fringe": ["HhgHDhgH", "HhhHDhhH", "DHHDDHHD", "DH.HD.HD", "D......D", "........", "........", "........"],
    "parted": ["HhgD.hgH", "HhHD.hHH", "HHD...DH", "DD.....D", "D.......", "........", "........", "........"],
}
# side of the head (hat layer): x0 = back, x7 = temple
SIDES = {
    "short": ["HhhHDhhH", "HhhHDHhH", "DHHDDHHH", "DHH...HD", "DH.....D", "D.......", "........", "........"],
    "messy": ["HhH.gHHh", "HhHDHhHH", "DHhDHHHH", "DHH..HHD", "DHD....D", "DD......", "........", "........"],
    "bob": ["HhhHDhhH", "HhhHDHhH", "DHhDDHHH", "DHhD..HD", "DHhD...D", "DHHD...D", "DDHD....", "........"],
    "long": ["HhhHDhhH", "HhhHDHhH", "DHhDDHHH", "DHhD..HD", "DHhD...D", "DHhD...D", "DHHD...D", "DDHD...."],
    "ponytail": ["HhhHDhhH", "HhhHDHhH", "DHHDDHHH", "DHH...HD", "DH.....D", "D.......", "........", "........"],
}
BACKS = {
    "short": ["HhhHDhhH", "HhhHDhhD", "DHHDDHHD", "DHhDDHhD", "DHhDDHhD", "HDHHDHHD", "D.HD.HD.", ".D....D."],
    "messy": ["HhhHDhhH", "HhhHDhhD", "DHHDDHHD", "DHhDDHhD", "DHhDDHhD", "HDHHDHHD", "DDHD.HDD", ".D..D.D."],
    "bob": ["HhhHDhhH", "HhhHDhhD", "DHHDDHHD", "DHhDDHhD", "DHhDDHhD", "DHhDDHhD", "DHHDDHHD", "DDHDDHDD"],
    "long": ["HhhHDhhH", "HhhHDhhD", "DHHDDHHD", "DHhDDHhD", "DHhDDHhD", "DHhDDHhD", "DHhDDHhD", "DHHDDHHD"],
    "ponytail": ["HhhHDhhH", "HhhHDhhD", "DHHDDHHD", "DHhDDHhD", "DHHCCHHD", "HD.hD.HD", "...hD...", "...hD..."],
}


def head(skin, c):
    style = c["hair"]
    bearded = c.get("beard") in ("short", "long")
    face = list(FACE_BEARD if bearded else FACE)
    side = list(HAIR_RIGHT)
    bottom = ["kkkkkkkk"] * 3 + ["KkkkkkkK", "KKkkkkKK", "KKKKKKKK", "DKKKKKKD", "DDKKKKDD"]
    hat = {
        "top": list(HAT_TOP),
        "front": list(BANGS[c.get("bangs", "swept")]),
        "right": list(SIDES[style]),
        "back": list(BACKS[style]),
    }
    if bearded:
        # the eyes sit one row higher: the bangs stop above the brow row
        hat["front"][3] = "D......D"
        hat["front"][4] = "........"
        # sideburns join the hair to the beard, the jaw is beard under the head
        paint(side, 4, 4, "kBqq")
        paint(side, 3, 5, "qBBqq")
        paint(side, 2, 6, "qBBBBq")
        paint(side, 2, 7, "qqBBBB")
        bottom = ["BBBBBBBB", "BBbBBbBB", "BBBBBBBB", "qBBBBBBq", "kqBBBBqk", "kkqqqqkk", "kkkkkkkk", "KKKKKKKK"]
        # mustache sticks out; beard at the jaw corners
        paint(hat["front"], 0, 6, ".qBbbBq.")
        paint(hat["front"], 0, 7, "Bq....qB")
        paint(hat["right"], 5, 5, "BBB")
        paint(hat["right"], 4, 6, "qBbB")
        paint(hat["right"], 4, 7, "qBBq")
        if c["beard"] == "long":
            face[7] = "BBbqqbBB"
            paint(hat["front"], 0, 7, "BbBqqBbB")
            bottom = ["BBBBBBBB"] * 6 + ["qBBBBBBq", "qqBBBBqq"]
    elif c.get("beard") == "stubble":
        face[7] = "bkSSSSkb"
        paint(side, 4, 7, "bbbb")
        paint(side, 5, 6, "bb")
    if c.get("female"):
        paint(hat["front"], 0, 4, "L")
        paint(hat["front"], 7, 4, "L")
    if c.get("blush"):
        face[7] = "kooSSook" if not bearded else face[7]
    if c.get("brows") and not bearded:
        paint(hat["front"], 0, 3, "bBB..BBb")

    hw = c.get("headwear")
    if hw in ("cap", "tricorn", "bucket", "straw"):
        hat["top"] = ["VVVVVVmm", "VVVVVVVm", "VVVVVVVm", "VVVVVVVV", "VvvVVVVV", "vvvvVVVV", "vvvVVVVV", "vvVVVVVV"]
        if hw == "straw":
            hat["top"] = ["VVvvVVmm", "VVvvVVVm", "VVVVvvVm", "vvVVvvVV", "vvVVVVvv", "VVvvVVvv", "VVvvVVVV", "vvVVvvVV"]
        band = {"cap": "mmmmmmmm", "tricorn": "YYyYYyYY", "bucket": "mmmmmmmm", "straw": "CCECCECC"}[hw]
        for f in ("front", "right", "back"):
            rows = hat[f]
            rows[0] = "vVvVVVVV" if f == "front" else "VVvVVVVV"
            rows[1] = "VVVVVVVV" if f != "back" else "VVVVVVVm"
            rows[2] = band
            if hw == "straw":
                rows[0], rows[1] = "VVvvVVvv", "vvVVvvVV"
        if hw == "cap":
            hat["front"][3] = "mmmmmmmm"
            hat["right"][3] = "mm......"
            paint(hat["front"], 3, 0, "Yy")
            paint(hat["front"], 2, 1, "yYYy")
        elif hw == "tricorn":
            hat["front"][0] = "m.vVVv.m"
            hat["front"][1] = "mVVYyVVm"
            hat["front"][3] = "Y......Y"
        else:
            for f in ("front", "right", "back"):
                hat[f][3] = "mmmmmmmm"
    elif hw == "bandana":
        hat["top"] = ["CCCCCCEE", "CCCCCCCE", "CCCCCCCE", "CCCCCCCC", "CccCCCCC", "cccCCCCC", "ccCCCCCC", "cCCCCCCC"]
        for f in ("front", "right", "back"):
            hat[f][0] = "ccCCCCCC" if f == "front" else "CCCCCCCC"
            hat[f][1] = "EEEEEEEE" if f != "back" else "CCCCCCCC"
        hat["front"][1] = "cCCCCCCE"
        hat["front"][2] = paint([hat["front"][2]], 0, 0, "EEEEEEEE")[0]
        hat["right"][2] = paint([hat["right"][2]], 0, 0, "EEEEEEEE")[0]
        hat["back"][2] = "EEECEEEE"
        hat["back"][3] = hat["back"][3][:3] + "Cc" + hat["back"][3][5:]
        hat["back"][4] = hat["back"][4][:2] + "CE.c" + hat["back"][4][6:]
        hat["back"][5] = hat["back"][5][:2] + "E...E" + hat["back"][5][7:]
    elif hw == "towel":
        for f in ("front", "right", "back"):
            hat[f][1] = "vvvvvvvv"
            hat[f][2] = "VVmVVVmV"
        hat["front"][1] = "vvvmmvvv"
        hat["front"][2] = "VVmVVmVV"
        hat["front"][0] = paint([hat["front"][0]], 3, 0, "vv")[0]
    elif hw == "hood":
        hat["top"] = ["mVVVVVmm", "VVVVVVVm", "VVVVVVVm", "VVVVVVVV", "VvvVVVVV", "vvvVVVVV", "vvVVVVVV", "vVVVVVVV"]
        hat["front"] = ["vvvvvvvv", "vVVVVVVv", "vV....Vv", "v......v", "........", "........", "........", "v......v"]
        hat["right"] = ["VVVVVvvv", "VVVVVvvv", "VVVVVVvv", "VVVVVVVv", "mVVVVVVv", "mVVVVVVv", "mmVVVVVv", "mmmVVVVv"]
        hat["back"] = ["VVVVVVVV", "VVVVVVVV", "VVVVVVVm", "VVVVVVVm", "mVVVVVVm", "mVVVVVVm", "mmVVVVmm", "mmmmmmmm"]
        if c.get("hood_fur"):
            hat["front"] = recolor(hat["front"], {"v": "C"})
            hat["right"] = [r[:7] + "C" for r in hat["right"]]
            hat["front"][0] = "CcCCcCCc"
        if bearded:
            paint(hat["front"], 0, 6, ".qBbbBq.")
            paint(hat["front"], 0, 7, "BbBqqBbB" if c["beard"] == "long" else "Bq....qB")
    elif hw == "goggles":
        for f in ("right", "back"):
            hat[f][2] = "QQQQQQQQ"
        hat["front"][1] = "QyYyyYyQ"
        hat["front"][2] = "QcCyyCcQ"
        hat["right"][1] = paint([hat["right"][1]], 6, 0, "yY")[0]
        hat["right"][2] = paint([hat["right"][2]], 6, 0, "cC")[0]
    if c.get("flower"):
        paint(hat["front"], 5, 0, ".eo")
        paint(hat["front"], 5, 1, "eoo")
        paint(hat["right"], 6, 0, "eo")
        paint(hat["right"], 6, 1, "oo")
    if c.get("hairpin"):
        paint(hat["front"], 5, 1, "YY")
        paint(hat["front"], 5, 2, "yy")

    # glint: one white pixel per eye on the hat layer (never on the base face)
    glint_row = 4 if bearded else 5
    paint(hat["front"], 0, glint_row, "..W...W.")

    skin.put("head", "top", HAIR_TOP)
    skin.put("head", "front", face)
    skin.put("head", "right", side)
    skin.put("head", "left", rev(side))
    skin.put("head", "back", HAIR_BACK)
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
        J["front"][0] = ".n....n."
        J["front"][1] = ".n....n."
        for r in range(2, 12):
            J["front"][r] = ".nNNNNM." if r < 5 else ".NNNNNM."
        J["front"][6] = ".NnnnnM."
        J["front"][7] = ".NMNNMM."
        J["front"][8] = ".NMMMMM."
        J["front"][11] = ".MMMMMO."
        J["back"][0] = "...nn..."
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
    if c.get("beard") == "long":
        paint(J["front"], 1, 0, "BbBBbB")
        paint(J["front"], 1, 1, "BbBqbB")
        paint(J["front"], 2, 2, "bBqB")
        paint(J["front"], 2, 3, "Bqbq")
        paint(J["front"], 3, 4, "qB")
    if c.get("hair") == "long" and c.get("headwear") != "hood":
        for r in range(5):
            paint(J["back"], 1, r, "HhHDhH" if r < 4 else "DHDDHD")
    if c.get("hair") == "ponytail":
        for r in range(4):
            paint(J["back"], 3, r, "hD" if r < 3 else "D.")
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
    if boots == "tall":
        lay[5], lay[6] = "aaaa", "AAAG"
    elif boots == "boots":
        lay[8] = "aaaA"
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

GREY_HAIR = {"H": "9aa0a8", "h": "b4bac2", "g": "d0d4da", "D": "7a808a", "d": "5e636c"}
GREY_BEARD = {"B": "c4c9d0", "b": "e2e5ea", "q": "8e949e"}
OLD_SKIN = {"S": "f4bf98", "s": "ffd2b0", "k": "e09a70", "K": "c8805a"}
TAN_SKIN = {"S": "e8a878", "s": "f4bd8e", "k": "d08a5c", "K": "b86e44"}

CHARACTERS = {
    # 항구장 한솔: grey-haired harbor master, white cap with an anchor badge, navy double-breasted
    # coat with gold buttons and epaulettes, neat grey beard
    "hansol": {
        "hair": "short", "beard": "short", "headwear": "cap",
        "outer": "coat", "buttons": True, "collar": "scarf", "sleeve": "long", "epaulettes": True,
        "pal": {**GREY_HAIR, **OLD_SKIN, **GREY_BEARD, "J": "2b4a7a", "I": "5a86c8",
                "V": "f4f4f0", "v": "ffffff", "m": "24365e",
                "N": "2e4a86", "n": "3f63a8", "M": "223868", "O": "1a2a50",
                "C": "f4f4f0", "c": "ffffff", "E": "c8ccd4",
                "P": "2e3a5e", "p": "3e4c74", "Z": "242e4a", "z": "1c2238",
                "A": "34303a", "a": "4a4450", "G": "221e28", "X": "4a4450", "x": "34303a"},
        "details": [
            ("jacket", "front", 2, 9, "Y"), ("jacket", "front", 5, 9, "Y"),
            ("rsleeve", "front", 0, 7, "YYYY"), ("lsleeve", "front", 0, 7, "YYYY"),
            ("rsleeve", "right", 0, 7, "YYYY"), ("lsleeve", "left", 0, 7, "YYYY"),
        ],
    },
    # 길드 마스터 석주: burly fisherman, red bandana, short dark beard, yellow oilskin vest with
    # pockets, rolled blue shirt, knife on the belt, green rubber boots
    "bawi": {
        "hair": "short", "beard": "short", "headwear": "bandana",
        "outer": "vest", "sleeve": "rolled", "belt": True, "placket": True, "knee_patch": True,
        "pal": {**TAN_SKIN,
                "H": "5a3a28", "h": "74503a", "g": "8e6a4e", "D": "40281a", "d": "2c1a10",
                "B": "5a3826", "b": "7a5238", "q": "3c2416", "J": "4a2a14", "I": "8a5a30",
                "C": "d4463a", "c": "ee6a5a", "E": "a02e28",
                "N": "f2b632", "n": "ffd060", "M": "d08e1c", "O": "a86a10",
                "T": "8fb6e0", "t": "b4d0f0", "u": "7096c4", "U": "587aa6",
                "P": "5a5048", "p": "706458", "Z": "463e38", "z": "36302a", "F": "8a7c6e", "f": "706458",
                "A": "3e6a48", "a": "528a5e", "G": "2a4a32", "X": "2a4a32", "x": "1e3624"},
        "details": [
            ("jacket", "front", 6, 9, "Q"), ("jacket", "front", 6, 10, "i"), ("jacket", "front", 6, 11, "j"),
            ("jacket", "front", 1, 2, "MM"), ("jacket", "front", 6, 2, "M"),
        ],
    },
    # 수족관 관장 이슬: archivist, long navy hair with a shell pin, lavender cardigan with buttons,
    # teal ribbon, long navy skirt (slim arms)
    "iseul": {
        "slim": True, "female": True, "hair": "long", "bangs": "fringe",
        "outer": "coat", "coat_len": "hip", "lapels": False, "pockets": True, "buttons": True,
        "collar": "scarf", "sleeve": "long", "belt": False, "skirt": 10,
        "pal": {"S": "ffd2b0", "s": "ffe0c6", "k": "f5ae86", "K": "e0927a",
                "H": "3a3f6e", "h": "535a92", "g": "6e78b4", "D": "2a2c52", "d": "1c1d3a",
                "J": "5a3080", "I": "a070d0",
                "N": "b89ae0", "n": "d0b8f4", "M": "9478c4", "O": "7a5ea8",
                "Y": "ffffff", "y": "e8e0f4",
                "C": "4ab4c8", "c": "6ad0e0", "E": "2a8a9e",
                "1": "5a4a8e", "2": "7262aa", "3": "40346c",
                "P": "5a4a8e", "p": "7262aa", "Z": "40346c", "z": "302858",
                "A": "6a3e28", "a": "8a5636", "G": "4a2a1a", "X": "4a2a1a", "x": "3a2014",
                "o": "f4c0c8", "e": "fff0f2"},
        "details": [("hat", "right", 5, 2, "eo"), ("hat", "left", 1, 2, "oe")],
    },
    # 사육사 나린: cheerful young keeper, caramel bob with a hairpin, teal rubber apron with a fish
    # badge, rolled sleeves, jeans with turned-up cuffs, yellow rubber boots
    "aquarium_keeper": {
        "female": True, "hair": "bob", "bangs": "fringe", "hairpin": True,
        "outer": "apron", "sleeve": "rolled", "belt": False, "cuffs": True, "collar": "open",
        "pal": {"S": "ffcfa8", "s": "ffdfc0", "k": "f4aa80", "K": "e08e66",
                "H": "b87444", "h": "d08f5a", "g": "e6ab76", "D": "965a30", "d": "74421e",
                "J": "1e6a8a", "I": "4ab4d4",
                "N": "3ab0b0", "n": "5cd0cc", "M": "278a8c", "O": "1c6a6c",
                "T": "fff4e0", "t": "ffffff", "u": "e8dcc0", "U": "cfc0a0",
                "P": "6a8cc8", "p": "86a6dc", "Z": "52709e", "z": "40587e",
                "F": "a6c0ea", "f": "86a6dc",
                "A": "f2c033", "a": "ffd85a", "G": "c8961c", "X": "c8961c", "x": "a87a10",
                "o": "ff9a5a", "e": "ffc48a"},
        "details": [("jacket", "front", 2, 3, "eoo"), ("jacket", "front", 2, 4, ".oe")],
    },
    # 어시장 상인 덕수: loud fishmonger, towel headband, stubble, orange tee, navy rubber apron with
    # a pocket, tall white rubber boots
    "fish_market": {
        "hair": "short", "beard": "stubble", "headwear": "towel",
        "outer": "apron", "sleeve": "short", "belt": False, "boots": "tall",
        "pal": {"S": "f0b082", "s": "fac498", "k": "dc9466", "K": "c27a4c",
                "H": "2e2a2a", "h": "46403e", "g": "605854", "D": "1e1a1a", "d": "120f0f",
                "b": "c8987a", "J": "3a2414", "I": "7a5030",
                "V": "f4f4f4", "v": "ffffff", "m": "c8ccd4",
                "N": "2e4a6e", "n": "446a96", "M": "223852", "O": "182838",
                "T": "e86a3a", "t": "f68a56", "u": "c8522a", "U": "a84020",
                "P": "4a4a52", "p": "5e5e68", "Z": "3a3a40", "z": "2c2c32",
                "A": "e8e8ec", "a": "ffffff", "G": "c4c4cc", "X": "8a8a94", "x": "6e6e78"},
        "details": [("jacket", "front", 5, 3, "ii"), ("jacket", "front", 5, 4, "j")],
    },
    # 낚시용품점 주인 소이: friendly shopkeeper, chestnut ponytail, olive bucket hat with lures,
    # khaki fishing vest full of pockets, mint shirt, jeans with cuffs
    "tackle_keeper": {
        "female": True, "hair": "ponytail", "headwear": "bucket",
        "outer": "vest", "pockets": False, "sleeve": "rolled", "belt": True, "cuffs": True,
        "pal": {"S": "ffcca4", "s": "ffdcbc", "k": "f4a87c", "K": "de8c62",
                "H": "7a3e2a", "h": "98563c", "g": "b8744e", "D": "5a2a1c", "d": "3e1c12",
                "J": "2e6a24", "I": "6aaa48",
                "V": "8a9a4a", "v": "a8b866", "m": "6a7836",
                "C": "e86a5a", "c": "f88a7a", "E": "c04e42",
                "N": "c8a86a", "n": "dcc088", "M": "a8885a", "O": "886a44",
                "T": "bfe6d0", "t": "d8f4e4", "u": "98c8ae", "U": "78a890",
                "P": "4a5a8a", "p": "60729e", "Z": "3a4870", "z": "2c3858",
                "F": "7a8cba", "f": "60729e", "o": "ff5a4a", "e": "ffffff"},
        "details": [
            # pocket flaps on the vest panels
            ("jacket", "front", 0, 2, "MM"), ("jacket", "front", 6, 2, "MM"),
            ("jacket", "front", 0, 3, "nn"), ("jacket", "front", 6, 3, "nn"),
            ("jacket", "front", 0, 5, "MO"), ("jacket", "front", 6, 5, "MO"),
            ("jacket", "front", 1, 6, "y"), ("jacket", "front", 6, 6, "y"),
            # lures on the hat band
            ("hat", "right", 3, 2, "oe"), ("hat", "front", 6, 2, "Y"),
        ],
    },
    # 조선공 태석: shipwright, messy black hair, orange bandana, white tank top, denim overalls,
    # tool belt with a hammer, leather gloves, work boots
    "shipwright": {
        "hair": "messy", "bangs": "messy", "headwear": "bandana",
        "top": "overall", "collar": None, "sleeve": "bare", "belt": False, "gloves": True,
        "knee_patch": True,
        "pal": {"S": "eab08a", "s": "f6c4a0", "k": "d69468", "K": "bc7a50",
                "H": "2c3040", "h": "444a5e", "g": "5e6680", "D": "1c1f2c", "d": "12141e",
                "J": "5a3a1e", "I": "a8743e",
                "C": "ff8c2e", "c": "ffaa5a", "E": "d06a1a",
                "T": "f4f4f0", "t": "ffffff", "u": "dcdcd4", "U": "c4c4bc",
                "P": "4a6a9e", "p": "5e82b8", "Z": "3a5482", "z": "2c4066", "F": "7a98c8", "f": "5e82b8",
                "A": "6a4a30", "a": "84603e", "G": "4e3420", "X": "3a2a1c", "x": "2a1e14"},
        "details": [
            # tool belt on the jacket layer with a hammer and a pouch
            ("jacket", "front", 0, 8, "QRRRRRRQ"), ("jacket", "front", 0, 9, "rR...Rr."),
            ("jacket", "front", 0, 10, "RQ....QR"), ("jacket", "front", 6, 9, "jR"), ("jacket", "front", 6, 10, "Ri"),
            ("jacket", "back", 0, 8, "QRRRRRRQ"), ("jacket", "right", 0, 8, "RRRQ"), ("jacket", "left", 0, 8, "QRRR"),
            ("jacket", "right", 1, 9, "Rr"), ("jacket", "right", 1, 10, "QR"),
        ],
    },
    # 늪지 은둔자: ragged old man in a mossy hooded cloak with patches, long grey beard, rope belt
    "hermit": {
        "hair": "long", "beard": "long", "headwear": "hood",
        "outer": "cloak", "sleeve": "long", "belt": True, "boots": "boots",
        "pal": {"S": "e8b894", "s": "f4caa8", "k": "d0986e", "K": "b07a54",
                **GREY_HAIR, "B": "b4bcb0", "b": "d0d6cc", "q": "8a9488", "J": "3a4a3a", "I": "6a8a62",
                "V": "4e6a3a", "v": "6a8a4e", "m": "344a26",
                "N": "4e6a3a", "n": "6a8a4e", "M": "344a26", "O": "6e5c40",
                "T": "8a7656", "t": "a08c6a", "u": "6e5c40", "U": "54442e",
                "R": "c8b07a", "r": "dcc896", "Q": "a8905e", "Y": "a8905e", "y": "8a7448",
                "P": "6e5c40", "p": "866e50", "Z": "54442e", "z": "403422",
                "A": "7a5a3a", "a": "94704a", "G": "5a4028", "X": "54442e", "x": "403422"},
        "details": [
            ("jacket", "front", 0, 8, "rR"), ("jacket", "front", 6, 8, "Rr"),
            ("jacket", "front", 7, 9, "Q"), ("jacket", "front", 7, 10, "R"),
        ],
    },
    # 등대지기 한결: the hermit cleaned up, grey ponytail and beard, long brown coat with a white fur
    # collar and trim, dark green shirt, lantern-brass buckle
    "hangyeol": {
        "hair": "ponytail", "beard": "short",
        "outer": "coat", "coat_len": "knee", "trim": True, "sleeve": "long", "belt": True,
        "placket": True,
        "pal": {"S": "e8b894", "s": "f4caa8", "k": "d0986e", "K": "b07a54",
                **GREY_HAIR, **GREY_BEARD, "J": "2a4a3a", "I": "5a8a6a",
                "N": "7a5236", "n": "966a48", "M": "5e3e28", "O": "442c1c",
                "C": "ece2ce", "c": "fbf6ea", "E": "cabca2",
                "T": "4e6a3a", "t": "6a8a4e", "u": "3e5630", "U": "2e4224",
                "P": "4a4a52", "p": "5e5e68", "Z": "3a3a40", "z": "2c2c32",
                "A": "5a3a24", "a": "74503a", "G": "40281a", "X": "40281a", "x": "2c1a10"},
        "details": [("jacket", "front", 2, 8, "QRRQ"), ("jacket", "front", 3, 8, "Yy")],
    },
    # 산호섬 족장 해란: relaxed island chief, long black hair with a hibiscus, coral wrap top, shell
    # necklace, gold sash, patterned teal sarong, bracelets, sandals
    "coral": {
        "female": True, "hair": "long", "bangs": "parted", "flower": True, "necklace": True,
        "outer": "sash", "top": "wrap", "sleeve": "bare", "belt": False, "bracelet": True,
        "skirt": 9, "skirt_pattern": "22", "boots": "sandals",
        "pal": {"S": "d89068", "s": "e8a67c", "k": "c07650", "K": "a4603e",
                "H": "2a2230", "h": "3e3448", "g": "584a64", "D": "1c1622", "d": "100c14",
                "J": "1e5a4a", "I": "3aa88e",
                "T": "ff7f6a", "t": "ff9e88", "u": "e05e4e", "U": "c0483c",
                "C": "ffd166", "c": "ffe08a", "E": "e0a83a",
                "1": "2aa8a0", "2": "6ad8c8", "3": "1e8a84",
                "P": "2aa8a0", "p": "4cc8bc", "Z": "1e8a84", "z": "166a66",
                "R": "a86438", "r": "c47e4a", "Q": "7c4422", "X": "c47e4a", "x": "a86438",
                "o": "ff6a8a", "e": "ffd0dc"},
    },
    # 협만 사냥꾼 설아: quiet hunter, silver hair, fur-lined hood, slate parka with toggles, a strap
    # across the chest to the quiver on her back, leather gloves, white fur boots
    "seori": {
        "female": True, "hair": "long", "headwear": "hood", "hood_fur": True,
        "outer": "parka", "sleeve": "long", "belt": True, "gloves": True,
        "pal": {"S": "ffd8c0", "s": "ffe6d4", "k": "f2b494", "K": "de9a7c",
                "H": "dfe6f0", "h": "f2f6fa", "g": "ffffff", "D": "b8c4d4", "d": "96a4b8",
                "J": "1e5a8a", "I": "5ab8e8",
                "V": "3a5a7a", "v": "4e74a0", "m": "2a4460",
                "N": "3a5a7a", "n": "4e74a0", "M": "2a4460", "O": "1c3048",
                "C": "ece6da", "c": "fbf8f2", "E": "ccc4b4",
                "T": "3a5a7a", "t": "4e74a0", "u": "2a4460", "U": "1c3048",
                "R": "8a5a3a", "r": "a8744e", "Q": "6a4228", "Y": "d8c8a8", "y": "b0a080",
                "P": "5a4a3c", "p": "74604e", "Z": "463a2e", "z": "362c22",
                "A": "e0d6c4", "a": "f2ead8", "G": "bcb09c", "X": "6a5a4a", "x": "54463a"},
        "details": [
            # strap from the left shoulder to the right hip, quiver on the back
            ("jacket", "front", 6, 2, "RQ"), ("jacket", "front", 5, 3, "RQ"), ("jacket", "front", 4, 4, "RQ"),
            ("jacket", "front", 3, 5, "RQ"), ("jacket", "front", 2, 6, "RQ"), ("jacket", "front", 1, 7, "RQ"),
            ("jacket", "back", 1, 1, "eo"), ("jacket", "back", 1, 2, "RR"), ("jacket", "back", 1, 3, "rR"),
            ("jacket", "back", 1, 4, "RR"), ("jacket", "back", 2, 5, "RR"), ("jacket", "back", 2, 6, "rR"),
            ("jacket", "back", 3, 7, "RQ"), ("jacket", "back", 3, 8, "QQ"),
        ],
        "extra_pal": {},
    },
    # 심해 연구원 지호: excitable young researcher, messy auburn hair, brass goggles, teal wetsuit
    # shirt, white lab coat with pens in the pocket and an ID badge, dark boots with yellow soles
    "morae": {
        "hair": "messy", "bangs": "messy", "headwear": "goggles",
        "outer": "coat", "coat_len": "knee", "sleeve": "long", "belt": False, "collar": "vneck",
        "pal": {"S": "ffcca0", "s": "ffdcb8", "k": "f2a678", "K": "dc8a5e",
                "H": "8a4a2e", "h": "a8623e", "g": "c88050", "D": "6a3420", "d": "4a2214",
                "J": "1e4a7a", "I": "4a9ad8",
                "C": "4ab4d8", "c": "8ae0f4", "Q": "3a3a44", "Y": "d8a838", "y": "b08420",
                "N": "f2f4f6", "n": "ffffff", "M": "d0d6de", "O": "b0b8c4",
                "T": "2a8a9a", "t": "3aa8b8", "u": "1e6a78", "U": "145260",
                "P": "3a4a5a", "p": "4c5e72", "Z": "2c3a48", "z": "222c38",
                "A": "2a3a4a", "a": "3a4e62", "G": "1c2834", "X": "f2c033", "x": "c8961c",
                "o": "e84a4a", "e": "4a7ae8"},
        "details": [
            ("jacket", "front", 0, 3, "OO"), ("jacket", "front", 0, 2, "oe"),
            ("jacket", "front", 6, 3, "Ci"), ("jacket", "front", 6, 4, "cj"),
        ],
    },
    # 떠돌이 행상 만복: wandering peddler, straw hat with a red band, stubble, striped poncho, big
    # backpack with a rolled blanket, brown trousers with a patch
    "peddler": {
        "hair": "short", "beard": "stubble", "headwear": "straw",
        "outer": "poncho", "sleeve": "long", "belt": True, "knee_patch": True,
        "pal": {"S": "f2b48a", "s": "fcc8a2", "k": "de9668", "K": "c47c50",
                "H": "5a3a28", "h": "74503a", "g": "8e6a4e", "D": "40281a", "d": "2c1a10",
                "b": "d49a76", "J": "4a2a14", "I": "9a6a3a",
                "V": "e8c66a", "v": "f6dc8e", "m": "c8a048",
                "C": "c9443a", "c": "e5675a", "E": "9a2e28",
                "N": "8a6a3a", "n": "a8864e", "M": "6a4e2a", "O": "4e3820",
                "T": "e8d8b0", "t": "f4e8c8", "u": "ccba90", "U": "b09e74",
                "R": "8a5a32", "r": "a8723e", "Q": "6a4224",
                "P": "6a5a44", "p": "847058", "Z": "564836", "z": "443828", "F": "a08868", "f": "847058"},
        "details": [("jacket", "front", 2, 2, "y"), ("jacket", "front", 5, 2, "y")],
    },
    # 수상한 선장: ghostly captain of the old kingdom, pale green skin, long white hair and beard,
    # tricorn with gold trim, long teal coat with gold edges and epaulettes, cravat, tall boots
    "captain": {
        "hair": "long", "beard": "long", "headwear": "tricorn",
        "outer": "coat", "coat_len": "knee", "gold_edge": True, "collar": "cravat",
        "sleeve": "long", "belt": True, "boots": "tall", "epaulettes": True,
        "pal": {"S": "c8d8c0", "s": "dce8d4", "k": "a8bca0", "K": "8aa084",
                "H": "c8ccd0", "h": "dfe2e6", "g": "f4f6f8", "D": "a0a6ae", "d": "7c838c",
                "B": "dfe2e6", "b": "f4f6f8", "q": "a8aeb6", "J": "14604e", "I": "3ad8a8",
                "V": "22303a", "v": "34444e", "m": "141e26",
                "N": "1e4a52", "n": "2e6a72", "M": "143840", "O": "0c262c",
                "C": "f0ecdc", "c": "ffffff", "E": "d0ccbc",
                "T": "e8e4d4", "t": "f8f6ec", "u": "ccc6b2", "U": "b0aa96",
                "P": "2a2a30", "p": "3a3a42", "Z": "1e1e24", "z": "16161a",
                "A": "2a2228", "a": "3e343a", "G": "1a1418", "X": "1a1418", "x": "100c10"},
        "details": [("jacket", "front", 2, 8, "QYyQ"), ("hat", "front", 3, 1, "Yy")],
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
