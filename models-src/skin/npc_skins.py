"""Harbor NPC skins (64x64 classic), one generator for every story NPC.

Same style as reo_skin.py (the user's example sheets in Desktop/스킨/스킨 예시):
- eyes 3 wide: warm-brown lash row, outer sclera (lavender over white), 2x2 iris (dark over light).
  No shine on the base layer; one white glint pixel on the hat layer. No mouth.
- a skin shadow row under the bangs; large 2-3 tone blocks, warm shadows, no noise.
- the outer layer carries the 3D parts: bangs, hats, beards, coats, aprons, cuffs, soles.

Each character is a palette plus a few style choices (hair, headwear, beard, top, outer, sleeves,
legs). Usage: python3 npc_skins.py <out dir> [only_id ...]  -> <out dir>/<id>.png
"""

import os
import struct
import sys
import zlib

BASE_PAL = {
    # skin
    "S": "ffc9a0", "s": "ffd9b6", "k": "f3a67a", "K": "de8a62",
    # hair
    "H": "e8863a", "h": "f6a453", "g": "ffc070", "D": "c8652a", "d": "9e4a20",
    # beard / brows (mid, light, dark)
    "B": "b8bec6", "b": "d4d8de", "q": "8e949c",
    # eyes
    "L": "6a3524", "W": "ffffff", "w": "d4d6f2", "J": "1d6f6a", "I": "3fb2a2",
    # shirt
    "T": "f6f1e6", "t": "ffffff", "u": "ddd5c4", "U": "c2b8a4",
    # outer garment (mid, light, dark, darker)
    "N": "3f63a8", "n": "5a82c8", "M": "2e4a86", "O": "223868",
    # accent: scarf, trim, band (mid, light, dark)
    "C": "36b4a6", "c": "62d4c3", "E": "23857b",
    # leather
    "R": "a86438", "r": "c47e4a", "Q": "7c4422",
    # brass
    "Y": "ffc94a", "y": "d39a2c",
    # trousers
    "P": "50689c", "p": "6683b8", "Z": "3e5384", "z": "31426b", "F": "86a0d0", "f": "6f8bc0",
    # boots and soles
    "A": "8a5230", "a": "a86a42", "G": "643820", "X": "f3ead6", "x": "d8ccb2",
    # headwear (mid, light, dark)
    "V": "2e4a86", "v": "3f63a8", "m": "223868",
    # skirt (mid, light, dark)
    "1": "2aa8a0", "2": "4cc8bc", "3": "1e8a84",
    # small accessory (flower, hairpin)
    "o": "ff7a8a", "e": "ffd0d8",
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


def solid(w, h, ch):
    return [ch * w for _ in range(h)]


def blank(w, h):
    return solid(w, h, ".")


def paint(rows, x, y, text):
    """Overwrite text into rows at (x, y), '.' in text keeps what is there."""
    row = list(rows[y])
    for i, ch in enumerate(text):
        if ch != "." and 0 <= x + i < len(row):
            row[x + i] = ch
    rows[y] = "".join(row)
    return rows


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


# ---------------------------------------------------------------- limbs


def limb(w, segments):
    """Vertical strip, segments = [(rows, light, mid, dark)]: right column and the last row of a
    segment take the dark tone, the first two rows get a light accent on the left column."""
    out = []
    for n, lt, md, dk in segments:
        for r in range(n):
            row = [md] * (w - 1) + [dk]
            if r == n - 1 and n > 2:
                row = [md] * (w - 2) + [dk, dk]
            if r in (0, 1) and n > 3:
                row[0] = lt
            out.append("".join(row))
    assert len(out) == 12, segments
    return out


def wrap(skin, part, strip_front, strip_side, mirror):
    """Paint the four sides of a limb. mirror for the left arm and leg."""
    f = rev(strip_front) if mirror else strip_front
    s = strip_side
    skin.put(part, "front", f)
    skin.put(part, "back", rev(f))
    skin.put(part, "right", s if not mirror else rev(s))
    skin.put(part, "left", rev(s) if not mirror else s)


def wrap_layer(skin, part, front, side, back, inner=None, mirror=False):
    """Outer-layer limb: separate rows for front, outer side, back, inner side (None = empty)."""
    w, _ = skin.size(part, "front")
    inner = inner or blank(4, 12)
    if mirror:
        skin.put(part, "front", rev(front))
        skin.put(part, "back", rev(back))
        skin.put(part, "left", rev(side))
        skin.put(part, "right", inner)
    else:
        skin.put(part, "front", front)
        skin.put(part, "back", back)
        skin.put(part, "right", side)
        skin.put(part, "left", rev(inner))


# ---------------------------------------------------------------- head

HAIR_TOP = ["HHhhHHHD", "HhhgHHHD", "HhggHhHH", "HHhHHhhH", "DHHHhhgH", "DHHHhgHH", "HHhHHHHD", "HHHHhHHH"]
HAIR_BACK = ["HHhHHhHD", "HhgHHhHD", "HhHHHHHD", "DHHhHHHD", "DHHHHhHD", "DDHHHHDD", "dDHDDHDd", "dkkkkkkd"]
# right side of the head: x0 = back, x7 = temple
HAIR_RIGHT = ["DHHhHHhH", "HHhHHhHH", "HHHhHHHH", "DHHHHHHk", "DHHkKkSS", "DHHkKkSS", "dDHSkSSS", "dDkkkkkk"]

FACE = [
    "HHhhHHHD",
    "HHHHHHHH",
    "HHHHHHHH",
    "kkkSSkkk",
    "LLLSSLLL",
    "wJJSSJJw",
    "WIISSIIW",
    "kSSSSSSk",
]

HAT_TOP = ["HhhHHHhH", "hggHHhhH", "HhHHhggH", "HHHhHhHH", "DHhggHHD", "HHHhHHhH", "HhHHHhgH", "hHHhHHHh"]
BANGS = ["HhhHHhhH", "HHhHHhHH", "HHHDDHHH", "DH.HD.HD", "D..D...D", "........", "........", "........"]
BANGS_MESSY = ["hH.HhH.H", "HHhHHhHH", "HHhDHHhH", "DHDHD.HD", "D.D....D", "........", "........", "........"]
BANGS_PARTED = ["HhhHHhhH", "HHhHHhHH", "HHHH.HHH", "HHD..DHH", "D......D", "........", "........", "........"]

SIDE_BY_STYLE = {
    # x0 = back, x7 = temple
    "short": ["HhHHgHHh", "HHHhHHhH", "DHHHHHHH", "DHH...HD", "DH.....D", "D.......", "........", "........"],
    "messy": ["HhH.gHHh", "HHHhHHhH", "DHHhHHHH", "DHH..HHD", "DHD....D", "DD......", "........", "........"],
    "bob": ["HhHHgHHh", "HHHhHHhH", "HHHHHHHH", "HHHH..HD", "HHHh...D", "DHHH...D", "DDHD....", "........"],
    "long": ["HhHHgHHh", "HHHhHHhH", "HHHHHHHH", "HHHH..HD", "HHHh...D", "HHHH...D", "DHHH...D", "DDHD...."],
    "ponytail": ["HhHHgHHh", "HHHhHHhH", "DHHHHHHH", "DHH...HD", "DH.....D", "D.......", "........", "........"],
}
BACK_BY_STYLE = {
    "short": ["HhHHgHHH", "HHhHHHhH", "HHHHhHHD", "DHhHHHHD", "DHHHHhHD", "HDHHDHHD", "D.HD.HD.", ".D....D."],
    "messy": ["HhHHgHHH", "HHhHHHhH", "HHHHhHHD", "DHhHHHHD", "DHHHHhHD", "HDHHDHHD", "DDHD.HDD", ".D..D.D."],
    "bob": ["HhHHgHHH", "HHhHHHhH", "HHHHhHHD", "DHhHHHHD", "DHHHHhHD", "DHHhHHHD", "DHHHHHHD", "DDHDDHDD"],
    "long": ["HhHHgHHH", "HHhHHHhH", "HHHHhHHD", "DHhHHHHD", "DHHHHhHD", "DHHhHHHD", "DHHHHHHD", "DHHhHHHD"],
    "ponytail": ["HhHHgHHH", "HHhHHHhH", "HHHHhHHD", "DHhHHHHD", "DHHCCHHD", "HD.HD.HD", "...HD...", "...hD..."],
}


def head(skin, c):
    style = c["hair"]
    bangs = {"messy": BANGS_MESSY, "parted": BANGS_PARTED}.get(c.get("bangs"), BANGS)
    side_style = style if style in SIDE_BY_STYLE else "short"
    # base layer
    skin.put("head", "top", HAIR_TOP)
    skin.put("head", "front", list(FACE))
    skin.put("head", "right", HAIR_RIGHT)
    skin.put("head", "left", rev(HAIR_RIGHT))
    skin.put("head", "back", HAIR_BACK)
    skin.put("head", "bottom", ["kkkkkkkk"] * 3 + ["KkkkkkkK", "KKkkkkKK", "KKKKKKKK", "DKKKKKKD", "DDKKKKDD"])

    hat = {
        "top": list(HAT_TOP),
        "front": list(bangs),
        "right": list(SIDE_BY_STYLE[side_style]),
        "back": list(BACK_BY_STYLE[side_style]),
    }
    if c.get("female"):
        paint(hat["front"], 0, 4, "L")
        paint(hat["front"], 7, 4, "L")

    beard = c.get("beard")
    front = skin_face = list(FACE)
    if beard in ("full", "long"):
        skin_face = paint(front, 0, 7, "qBBBBBBq")
        paint(hat["front"], 0, 7, "BbBBBBbB")
        side = list(HAIR_RIGHT)
        paint(side, 3, 6, "qBBBB")
        paint(side, 2, 7, "qqBBBB")
        skin.put("head", "right", side)
        skin.put("head", "left", rev(side))
        paint(hat["right"], 4, 5, "BBBB")
        paint(hat["right"], 3, 6, "BBbBB")
        paint(hat["right"], 3, 7, "qBBbB")
        skin.put("head", "bottom", ["kkkkkkkk"] * 2 + ["BBBBBBBB"] * 5 + ["qBBBBBBq"])
    elif beard == "stubble":
        skin_face = paint(front, 0, 7, "kbbbbbbk")
        side = list(HAIR_RIGHT)
        paint(side, 4, 7, "bbbb")
        skin.put("head", "right", side)
        skin.put("head", "left", rev(side))
    skin.put("head", "front", skin_face)
    if c.get("brows"):
        paint(hat["front"], 0, 3, "bBB..BBb")

    hw = c.get("headwear")
    if hw in ("cap", "tricorn", "bucket", "straw"):
        hat["top"] = ["vvVVVVVV", "vVVVVVVV", "VVVVVVVV", "VVVVvVVV", "VVVVVVVV", "VVVVVVVV", "VVVVVVVV", "VVVVVVVV"]
        band = {"cap": "mmmmmmmm", "tricorn": "YYyYYyYY", "bucket": "mmmmmmmm", "straw": "CCCCCCCC"}[hw]
        brim = "mmmmmmmm" if hw != "tricorn" else "m......m"
        for face in ("front", "right", "back"):
            rows = hat[face]
            paint(rows, 0, 0, "vVVVVVVV" if face == "front" else "VVVVVVVV")
            paint(rows, 0, 1, "VVVVVVVV")
            paint(rows, 0, 2, band)
            if face == "front":
                rows[3] = brim if hw != "cap" else "mmmmmmmm"
            elif hw in ("bucket", "straw"):
                rows[3] = brim
        if hw == "cap":
            paint(hat["front"], 3, 1, "YY")
        if hw == "tricorn":
            paint(hat["front"], 0, 0, "m......m")
            paint(hat["front"], 3, 1, "Yy")
    elif hw == "bandana":
        hat["top"] = ["CCcCCCCC", "CcCCCCCE", "CCCCCCCC", "CCCCcCCE", "CCCCCCCE", "CCCCCCEE", "CCCCCEEE", "CCCCCCCE"]
        for face in ("front", "right", "back"):
            paint(hat[face], 0, 0, "CCCCCCCC")
            paint(hat[face], 0, 1, "ECCCCCCE" if face == "front" else "CCCCCCCC")
        paint(hat["front"], 0, 1, "cCCCCCCE")
        hat["back"][2] = hat["back"][2][:3] + "CE" + hat["back"][2][5:]
        hat["back"][3] = hat["back"][3][:3] + "EC" + hat["back"][3][5:]
        hat["back"][4] = hat["back"][4][:2] + "CE.E" + hat["back"][4][6:]
    elif hw == "towel":
        for face in ("front", "right", "back"):
            paint(hat[face], 0, 1, "vvvvvvvv")
            paint(hat[face], 0, 2, "VVVVVVVV")
        paint(hat["front"], 2, 1, "vmmv")
        paint(hat["front"], 2, 2, "mVVm")
    elif hw == "hood":
        hat["top"] = ["VVVVVVVV", "VvVVVVVV", "VVVVVVVV", "VVVVvVVV", "VVVVVVVm", "VVVVVVVm", "VVVVVVmm", "VVVVVmmm"]
        hat["front"] = ["vvvvvvvv", "vVVVVVVv", "vV....Vv", "v......v", "........", "........", "........", "v......v"]
        hat["right"] = ["VVVVVVVv", "VVvVVVVv", "VVVVVVVv", "VVVVVVVv", "VVVVVVvv", "mVVVVVVv", "mmVVVVVv", "mmmVVVVv"]
        hat["back"] = ["VVVVVVVV", "VVvVVVVV", "VVVVVVVV", "VVVVVVVm", "mVVVVVVm", "mVVVVVVm", "mmVVVVmm", "mmmmmmmm"]
        if beard in ("full", "long"):
            paint(hat["front"], 0, 7, "BbBBBBbB")
    elif hw == "goggles":
        for face in ("right", "back"):
            paint(hat[face], 0, 2, "QQQQQQQQ")
        hat["front"][1] = "QyYyyYyQ"
        hat["front"][2] = "QcCyyCcQ"
    if c.get("flower"):
        paint(hat["front"], 5, 0, ".eo")
        paint(hat["front"], 6, 1, "oo")
        paint(hat["right"], 6, 0, "eo")
        paint(hat["right"], 6, 1, "oo")
    if c.get("hairpin"):
        paint(hat["front"], 5, 2, "YY")

    # glint: one white pixel per eye on the hat layer (never on the base face)
    paint(hat["front"], 0, 5, "..W...W.")
    for face, rows in hat.items():
        if face == "right":
            skin.put("hat", "right", rows)
            skin.put("hat", "left", rev(rows))
        else:
            skin.put("hat", face, rows)


# ---------------------------------------------------------------- body


def body(skin, c):
    top = c.get("top", "shirt")
    belt = c.get("belt", True)
    collar = c.get("collar")

    shirt = []
    for r in range(8):
        row = list("TTTTTTTu")
        if r in (3, 4):
            row[1] = "t"
        if r >= 6:
            row[6] = "u"
        if r == 7:
            row = list("uTTTTuuU")
        shirt.append("".join(row))
    waist = "QQQYYQQQ" if belt else "ZPPPPPPZ"
    pants = ["ZPPPPPPZ", "ZPPPPPPZ", "zZPPPPZz"]
    front = shirt + [waist] + pants
    back = [r.replace("t", "T") for r in shirt] + ["QQQQQQQQ" if belt else "ZPPPPPPZ"] + ["ZPPPPPPZ", "ZPPPPPPZ", "zZZZZZZz"]
    side = ["TTTT"] * 7 + ["uuuu", "QQQQ" if belt else "ZPPZ", "ZPPZ", "ZPPZ", "zZZz"]
    if collar == "scarf":
        paint(front, 0, 0, "TTCCCCTT")
        paint(front, 0, 1, "TTuCCuTT")
        paint(front, 0, 2, "TTTECTTT")
        paint(back, 0, 0, "TTCCCCTT")
        paint(back, 0, 1, "TTTCCTTT")
    elif collar == "vneck":
        paint(front, 0, 0, "TTkSSkTT")
        paint(front, 0, 1, "TTTkkTTT")
    elif collar == "cravat":
        paint(front, 0, 0, "TTCCCCTT")
        paint(front, 0, 1, "TTTccTTT")
        paint(front, 0, 2, "TTTCCTTT")
    if top == "tank":
        paint(front, 0, 0, "STTkkTTS")
        paint(back, 0, 0, "STTTTTTS")
    if top == "overall":
        for r in range(0, 3):
            paint(front, 0, r, ".P....P.")
        for r in range(3, 9):
            paint(front, 0, r, ".pPPPPZ." if r < 8 else "ZPPPPPPZ")
        paint(front, 0, 3, ".YPPPPY.")
        paint(front, 0, 6, "..ZZZZ..")
        for r in range(0, 6):
            paint(back, 0, r, "..P..P..")
        for r in range(6, 9):
            back[r] = "ZPPPPPPZ"
        side = ["TTTT"] * 6 + ["PPPZ", "PPPZ", "PPPZ", "ZPPZ", "ZPPZ", "zZZz"]
    skin.put("body", "front", front)
    skin.put("body", "back", back)
    skin.put("body", "right", side)
    skin.put("body", "left", rev(side))
    skin.put("body", "top", ["TTTTTTTT", "TTTTTTTT", "TTTTTTTT", "UTTTTTTU"])
    skin.put("body", "bottom", ["ZZZZZZZZ", "ZZZZZZZZ", "zZZZZZZz", "zzzzzzzz"])

    outer(skin, c)


def outer(skin, c):
    kind = c.get("outer")
    J = {k: blank(*skin.size("jacket", k)) for k in ("front", "back", "right", "left", "top")}
    legs = None  # (rows, faces) for the pants layer: coat skirts and aprons

    if kind in ("vest", "coat", "cloak"):
        length = {"vest": 8, "coat": 12, "cloak": 12}[kind]
        for r in range(length):
            last = r == length - 1
            J["front"][r] = ("MM....MM" if last else ("nN....NM" if r < 5 else "NN....NM"))
            J["back"][r] = ("MMMMMMMM" if last else ("NnNNNNNM" if r < 3 else "NNNNNNNM"))
            J["right"][r] = J["left"][r] = "MMMM" if last else "NNNN"
        J["top"] = ["NNNNNNNN", "NNNNNNNN", "NNNNNNNN", "MNNNNNNM"]
        if c.get("lapels", kind == "coat"):
            paint(J["front"], 2, 0, "n..n")
            paint(J["front"], 2, 1, "n..n")
            paint(J["front"], 2, 2, "M..M")
        if c.get("buttons"):
            paint(J["front"], 1, 4, "Y....Y")
            paint(J["front"], 1, 7, "Y....Y")
        if c.get("trim"):
            for r in range(length):
                paint(J["front"], 1, r, "C....C" if r >= 3 else "")
            J["front"][length - 1] = "CC....CC"
            J["back"][length - 1] = "CCCCCCCC"
            J["right"][length - 1] = J["left"][length - 1] = "CCCC"
            J["top"] = ["CCCCCCCC", "CNNNNNNC", "CNNNNNNC", "CCCCCCCC"]
        if kind == "cloak":
            J["front"][11] = "N.N...N."
            J["back"][11] = "N.NN.NN."
        if c.get("coat_len") == "knee" or kind == "cloak":
            n = 6 if kind == "coat" else 7
            last = "MMMM" if kind == "coat" else "N.N."
            if c.get("trim"):
                last = "CCCC"
            col = ["NNNN"] * (n - 1) + [last] + ["...."] * (12 - n)
            fr = [("N..." if i < n - 1 else last[0] + "...") if i < n else "...." for i in range(12)]
            legs = (fr, col, col)
    elif kind == "parka":
        for r in range(11):
            J["front"][r] = "nNNMMNNM" if r < 4 else "NNNMMNNM"
            J["back"][r] = "NnNNNNNM" if r < 3 else "NNNNNNNM"
            J["right"][r] = J["left"][r] = "NNNN"
        J["front"][0] = J["back"][0] = "CcCCCCcC"
        J["right"][0] = J["left"][0] = "CCCC"
        J["front"][1] = "CCcEECcC"
        paint(J["front"], 3, 4, "YY")
        paint(J["front"], 3, 7, "YY")
        J["front"][11] = J["back"][11] = "CCCCCCCC"
        J["right"][11] = J["left"][11] = "CCCC"
        J["top"] = ["CCCCCCCC", "CcCCCCcC", "CCCCCCCC", "NNNNNNNN"]
        col = ["NNNN", "NNNN", "CCCC"] + ["...."] * 9
        legs = (col, col, col)
    elif kind == "apron":
        J["front"][0] = ".n....n."
        J["front"][1] = ".n....n."
        for r in range(2, 12):
            J["front"][r] = ".nNNNNM." if r < 5 else ".NNNNNM."
        J["front"][6] = ".NMMMMM."
        J["front"][7] = ".NMMMMM."
        J["front"][11] = ".MMMMMM."
        J["back"][0] = "...nn..."
        J["back"][7] = "nnnnnnnn"
        J["right"][7] = J["left"][7] = "nnnn"
        fr = ["NNNN"] * 5 + ["MMMM"] + ["...."] * 6
        legs = (fr, blank(4, 12), blank(4, 12), True)
    elif kind == "poncho":
        for r in range(8):
            J["front"][r] = "NNNNNNNM" if r != 7 else "MMMMMMMM"
            J["back"][r] = "NNNNNNNM" if r != 7 else "MMMMMMMM"
            J["right"][r] = J["left"][r] = "NNNN" if r != 7 else "MMMM"
        J["front"][0] = "nNN..NNM"
        J["front"][1] = "nNNNNNNM"
        for r in (4, 5):
            J["front"][r] = J["back"][r] = "CCCCCCCE"
            J["right"][r] = J["left"][r] = "CCCC"
        J["top"] = ["NNNNNNNN", "NNN..NNN", "NNNNNNNN", "MNNNNNNM"]
        # backpack on the back, over the poncho
        for r in range(1, 11):
            paint(J["back"], 1, r, "RRRRRQ" if r > 3 else "rrrrrQ")
        paint(J["back"], 3, 4, "YY")
        J["back"][10] = ".QQQQQQ."
        # straps on the front
        for r in range(0, 8):
            paint(J["front"], 0, r, "R" if r else ".")
            paint(J["front"], 7, r, "Q" if r else ".")
    if kind == "sash":
        diag = [".....CE.", "....CE..", "...CE...", "..CE....", ".CE.....", "CE......", "E......."]
        for r, s in enumerate(diag):
            paint(J["front"], 0, r + 1, s)
            paint(J["back"], 0, r + 1, s[::-1])
        paint(J["front"], 0, 8, "YYyYYyYY")

    if c.get("beard") == "long":
        paint(J["front"], 1, 0, "BBbBBB")
        paint(J["front"], 2, 1, "BbBB")
        paint(J["front"], 3, 2, "qB")
    if c.get("hair") == "long":
        for r in range(5):
            paint(J["back"], 1, r, "HHhHHD" if r < 4 else "DHDDHD")
    if c.get("hair") == "ponytail":
        for r in range(4):
            paint(J["back"], 3, r, "hD" if r < 3 else "D.")

    skin.put("jacket", "front", J["front"])
    skin.put("jacket", "back", J["back"])
    skin.put("jacket", "right", J["right"])
    skin.put("jacket", "left", rev(J["left"]))
    skin.put("jacket", "top", J["top"])
    c["_legs"] = legs


# ---------------------------------------------------------------- arms and legs


def arms(skin, c):
    w, _ = skin.size("rarm", "front")
    kind = c.get("outer")
    sleeve = c.get("sleeve", "rolled")
    coated = kind in ("coat", "cloak", "parka")
    cloth = ("n", "N", "M") if coated else ("t", "T", "u")
    hand = ("s", "S", "k")
    glove = ("r", "R", "Q")
    hands = glove if c.get("gloves") else hand
    if coated or sleeve == "long":
        segs = [(10, *cloth), (2, *hands)]
    elif sleeve == "rolled":
        segs = [(5, *cloth), (7, *hands)]
    elif sleeve == "short":
        segs = [(3, *cloth), (9, *hands)]
    else:  # bare
        segs = [(12, *hand)]
    if c.get("gloves") and segs[-1][0] > 2:
        n = segs[-1][0]
        segs[-1] = (n - 2, *hand)
        segs.append((2, *glove))
    front, side = limb(w, segs), limb(4, segs)
    for part, mirror in (("rarm", False), ("larm", True)):
        wrap(skin, part, front, side, mirror)
        top = ["".join(cloth[1] for _ in range(w))] * 4 if segs[0][1] != "s" else ["S" * w] * 4
        skin.put(part, "top", top)
        skin.put(part, "bottom", [hands[1] * w] * 3 + [hands[2] * w])

    # outer layer
    def row(ch, n):
        return ch * n

    fr = blank(w, 12)
    sd = blank(4, 12)
    if coated:
        cuff = ("C", "C") if c.get("trim") or kind == "parka" else ("n", "M")
        fr[8], fr[9] = row(cuff[0], w), row(cuff[1], w)
        sd[8], sd[9] = row(cuff[0], 4), row(cuff[1], 4)
    elif sleeve == "rolled":
        fr[3], fr[4] = row("t", w), row("u", w)
        sd[3], sd[4] = row("t", 4), row("u", 4)
    if kind == "poncho":
        for r in range(5):
            fr[r] = row("N" if r < 4 else "M", w)
            sd[r] = row("N" if r < 4 else "M", 4)
        fr[2] = fr[3] = row("C", w)
        sd[2] = sd[3] = row("C", 4)
    if kind == "vest":
        fr[0] = row("N", w)
        sd[0] = row("N", 4)
    if c.get("bracelet"):
        fr[9] = row("Y", w)
        sd[9] = row("Y", 4)
    for part, mirror in (("rsleeve", False), ("lsleeve", True)):
        wrap_layer(skin, part, fr, sd, fr, sd, mirror)


def legs(skin, c):
    boots = c.get("boots", "boots")
    pants = ("p", "P", "Z")
    if boots == "tall":
        segs = [(5, *pants), (7, "a", "A", "G")]
    elif boots == "sandals":
        segs = [(8, *pants), (4, "s", "S", "k")]
    else:
        segs = [(8, *pants), (4, "a", "A", "G")]
    strip = limb(4, segs)
    for part, mirror in (("rleg", False), ("lleg", True)):
        wrap(skin, part, strip, strip, mirror)
        skin.put(part, "top", ["PPPP", "PPPP", "PPPZ", "ZZZZ"])
        skin.put(part, "bottom", ["xxxx", "xXXx", "xXXx", "xxxx"] if boots != "sandals" else ["kkkk"] * 4)

    lay = blank(4, 12)
    if c.get("cuffs"):
        lay[6], lay[7] = "FFFF", "ffff"
    if boots == "tall":
        lay[5], lay[6] = "aaaa", "AAAA"
    if boots == "sandals":
        lay[9] = "RrRR"
    lay[11] = "XXXX"
    front, side, back, inner = list(lay), list(lay), list(lay), list(lay)

    skirt = c.get("skirt")
    if skirt:
        for r in range(skirt):
            ch = "3" if r == skirt - 1 else ("2" if r == 0 else "1")
            front[r] = side[r] = back[r] = inner[r] = ch * 4
            front[r] = (ch * 3) + ("3" if r else ch)
    legs_layer = c.get("_legs")
    apron = False
    if legs_layer:
        lf, ls, lb = legs_layer[:3]
        apron = len(legs_layer) > 3
        for r in range(12):
            if lf[r] != "....":
                front[r] = lf[r] if apron else (lf[r][0] + front[r][1:])
            if ls[r] != "....":
                side[r] = ls[r]
            if lb[r] != "....":
                back[r] = lb[r]
    for part, mirror in (("rpants", False), ("lpants", True)):
        wrap_layer(skin, part, front, side, back, inner, mirror)


def build(c, out):
    pal = dict(BASE_PAL)
    pal.update(c.get("pal", {}))
    skin = Skin(pal, c.get("slim", False))
    head(skin, c)
    body(skin, c)
    arms(skin, c)
    legs(skin, c)
    skin.png(out)


# ---------------------------------------------------------------- characters

GREY_HAIR = {"H": "9aa0a8", "h": "b8bec6", "g": "d4d8de", "D": "767c86", "d": "5a5f68"}
OLD_SKIN = {"S": "f4bf98", "s": "ffd2b0", "k": "e09a70", "K": "c8805a"}
TAN_SKIN = {"S": "e8a878", "s": "f4bd8e", "k": "d08a5c", "K": "b86e44"}

CHARACTERS = {
    # 항구장 한솔: grey-haired harbor master, navy coat, white cap
    "hansol": {
        "hair": "short", "beard": "full", "brows": True, "headwear": "cap",
        "outer": "coat", "buttons": True, "collar": "scarf", "sleeve": "long",
        "pal": {**GREY_HAIR, **OLD_SKIN,
                "B": "b8bec6", "b": "d4d8de", "q": "8e949c", "J": "2b4a7a", "I": "5a86c8",
                "V": "f4f4f0", "v": "ffffff", "m": "24365e",
                "N": "2e4a86", "n": "3f63a8", "M": "223868", "O": "1a2a50",
                "C": "d8a838", "c": "f0c858", "E": "b08420",
                "P": "3a4466", "p": "4a5680", "Z": "2c3450", "z": "22283e",
                "A": "3a3036", "a": "4e4248", "G": "26202a"},
    },
    # 길드 마스터 석주: burly fisherman, red bandana, yellow oilskin vest
    "bawi": {
        "hair": "short", "beard": "full", "headwear": "bandana",
        "outer": "vest", "sleeve": "rolled", "belt": True, "cuffs": False,
        "pal": {**TAN_SKIN,
                "H": "5a3a28", "h": "74503a", "g": "8e6a4e", "D": "40281a", "d": "2c1a10",
                "B": "5a3a28", "b": "74503a", "q": "40281a", "J": "4a2a14", "I": "8a5a30",
                "C": "d4463a", "c": "ee6a5a", "E": "a02e28",
                "N": "f2b632", "n": "ffd060", "M": "d08e1c", "O": "a86a10",
                "T": "a8c8e8", "t": "c8def4", "u": "88a8cc", "U": "6a88b0",
                "P": "5a5048", "p": "706458", "Z": "463e38", "z": "36302a",
                "A": "3e6a48", "a": "528a5e", "G": "2a4a32"},
    },
    # 수족관 관장 이슬: archivist, long navy hair, lavender cardigan, long skirt (slim)
    "iseul": {
        "slim": True, "female": True, "hair": "long",
        "outer": "coat", "coat_len": "hip", "lapels": False, "collar": "scarf", "sleeve": "long",
        "belt": False, "skirt": 9, "boots": "boots",
        "pal": {"S": "ffd2b0", "s": "ffe0c6", "k": "f5ae86", "K": "e0927a",
                "H": "3a3f6e", "h": "535a92", "g": "6e78b4", "D": "2a2c52", "d": "1c1d3a",
                "J": "5a3080", "I": "a070d0",
                "N": "b89ae0", "n": "d0b8f4", "M": "9478c4", "O": "7a5ea8",
                "C": "4ab4c8", "c": "6ad0e0", "E": "2a8a9e",
                "1": "3a4678", "2": "4c5a94", "3": "2a325a",
                "P": "3a4678", "p": "4c5a94", "Z": "2a325a", "z": "1e2442",
                "A": "6a3e28", "a": "8a5636", "G": "4a2a1a"},
    },
    # 사육사 나린: cheerful young keeper, caramel bob, teal rubber apron, yellow boots
    "aquarium_keeper": {
        "female": True, "hair": "bob", "hairpin": True,
        "outer": "apron", "sleeve": "rolled", "belt": False, "cuffs": True,
        "pal": {"S": "ffcfa8", "s": "ffdfc0", "k": "f4aa80", "K": "e08e66",
                "H": "b87444", "h": "d08f5a", "g": "e6ab76", "D": "965a30", "d": "74421e",
                "J": "1e6a8a", "I": "4ab4d4",
                "N": "3ab0b0", "n": "5cd0cc", "M": "278a8c", "O": "1c6a6c",
                "T": "fff4e0", "t": "ffffff", "u": "e8dcc0", "U": "cfc0a0",
                "P": "6a8cc8", "p": "86a6dc", "Z": "52709e", "z": "40587e",
                "F": "a6c0ea", "f": "86a6dc",
                "A": "f2c033", "a": "ffd85a", "G": "c8961c"},
    },
    # 어시장 상인 덕수: loud fishmonger, towel headband, navy apron, white rubber boots
    "fish_market": {
        "hair": "short", "beard": "stubble", "headwear": "towel",
        "outer": "apron", "sleeve": "short", "belt": False,
        "pal": {"S": "f0b082", "s": "fac498", "k": "dc9466", "K": "c27a4c",
                "H": "2e2a2a", "h": "46403e", "g": "605854", "D": "1e1a1a", "d": "120f0f",
                "b": "c8987a", "J": "3a2414", "I": "7a5030",
                "V": "f4f4f4", "v": "ffffff", "m": "c8ccd4",
                "N": "2e4a6e", "n": "446a96", "M": "223852", "O": "182838",
                "T": "e86a3a", "t": "f68a56", "u": "c8522a", "U": "a84020",
                "P": "4a4a52", "p": "5e5e68", "Z": "3a3a40", "z": "2c2c32",
                "A": "e8e8ec", "a": "ffffff", "G": "c4c4cc", "X": "b8b8c0", "x": "a0a0a8"},
    },
    # 낚시용품점 주인 소이: friendly shopkeeper, ponytail, bucket hat, khaki fishing vest
    "tackle_keeper": {
        "female": True, "hair": "ponytail", "headwear": "bucket",
        "outer": "vest", "sleeve": "rolled", "belt": True, "cuffs": True,
        "pal": {"S": "ffcca4", "s": "ffdcbc", "k": "f4a87c", "K": "de8c62",
                "H": "7a3e2a", "h": "98563c", "g": "b8744e", "D": "5a2a1c", "d": "3e1c12",
                "J": "2e6a24", "I": "6aaa48",
                "V": "8a9a4a", "v": "a8b866", "m": "6a7836",
                "C": "e86a5a", "c": "f88a7a", "E": "c04e42",
                "N": "c8a86a", "n": "dcc088", "M": "a8885a", "O": "886a44",
                "T": "bfe6d0", "t": "d8f4e4", "u": "98c8ae", "U": "78a890",
                "P": "4a5a8a", "p": "60729e", "Z": "3a4870", "z": "2c3858",
                "F": "7a8cba", "f": "60729e"},
    },
    # 조선공 태석: shipwright, messy black hair, orange bandana, denim overalls, leather gloves
    "shipwright": {
        "hair": "messy", "bangs": "messy", "headwear": "bandana",
        "top": "overall", "outer": None, "sleeve": "bare", "belt": False, "gloves": True,
        "pal": {"S": "eab08a", "s": "f6c4a0", "k": "d69468", "K": "bc7a50",
                "H": "2c3040", "h": "444a5e", "g": "5e6680", "D": "1c1f2c", "d": "12141e",
                "J": "5a3a1e", "I": "a8743e",
                "C": "ff8c2e", "c": "ffaa5a", "E": "d06a1a",
                "T": "f4f4f0", "t": "ffffff", "u": "dcdcd4", "U": "c4c4bc",
                "P": "4a6a9e", "p": "5e82b8", "Z": "3a5482", "z": "2c4066",
                "A": "6a4a30", "a": "84603e", "G": "4e3420"},
    },
    # 늪지 은둔자: ragged old man in a mossy hooded cloak, long grey beard
    "hermit": {
        "hair": "long", "beard": "long", "brows": True, "headwear": "hood",
        "outer": "cloak", "sleeve": "long", "belt": True,
        "pal": {"S": "e8b894", "s": "f4caa8", "k": "d0986e", "K": "b07a54",
                "H": "8a9488", "h": "a6b0a2", "g": "c2cabc", "D": "6a7268", "d": "4e544c",
                "B": "b4bcb0", "b": "d0d6cc", "q": "8a9488", "J": "3a4a3a", "I": "6a8a62",
                "V": "4e6a3a", "v": "6a8a4e", "m": "344a26",
                "N": "4e6a3a", "n": "6a8a4e", "M": "344a26", "O": "22321a",
                "T": "8a7656", "t": "a08c6a", "u": "6e5c40", "U": "54442e",
                "Q": "54442e", "Y": "8a9488", "y": "6a7268",
                "P": "6e5c40", "p": "866e50", "Z": "54442e", "z": "403422",
                "A": "7a5a3a", "a": "94704a", "G": "5a4028", "X": "6e5c40", "x": "54442e"},
    },
    # 등대지기 한결: the hermit cleaned up, grey ponytail, brown fur-trimmed long coat
    "hangyeol": {
        "hair": "ponytail", "beard": "full", "brows": True,
        "outer": "coat", "coat_len": "knee", "trim": True, "sleeve": "long", "belt": True,
        "pal": {"S": "e8b894", "s": "f4caa8", "k": "d0986e", "K": "b07a54",
                **GREY_HAIR, "B": "b8bec6", "b": "d4d8de", "q": "8e949c",
                "J": "2a4a3a", "I": "5a8a6a",
                "N": "7a5236", "n": "966a48", "M": "5e3e28", "O": "442c1c",
                "C": "e8dcc8", "c": "f8f0e2", "E": "c8b8a0",
                "T": "4e6a3a", "t": "6a8a4e", "u": "3e5630", "U": "2e4224",
                "P": "4a4a52", "p": "5e5e68", "Z": "3a3a40", "z": "2c2c32",
                "A": "5a3a24", "a": "74503a", "G": "40281a"},
    },
    # 산호섬 족장 해란: relaxed island chief, long black hair with a flower, sarong, gold sash
    "coral": {
        "female": True, "hair": "long", "flower": True,
        "outer": "sash", "top": "shirt", "sleeve": "bare", "belt": False, "bracelet": True,
        "skirt": 9, "boots": "sandals",
        "pal": {"S": "d89068", "s": "e8a67c", "k": "c07650", "K": "a4603e",
                "H": "2a2230", "h": "3e3448", "g": "584a64", "D": "1c1622", "d": "100c14",
                "J": "1e5a4a", "I": "3aa88e",
                "T": "ff7f6a", "t": "ff9e88", "u": "e05e4e", "U": "c0483c",
                "C": "ffd166", "c": "ffe08a", "E": "e0a83a",
                "1": "2aa8a0", "2": "4cc8bc", "3": "1e8a84",
                "P": "2aa8a0", "p": "4cc8bc", "Z": "1e8a84", "z": "166a66",
                "R": "a86438", "r": "c47e4a", "X": "c47e4a", "x": "a86438"},
    },
    # 협만 사냥꾼 설아: quiet hunter, silver hair, white fur hood, slate parka, fur boots
    "seori": {
        "female": True, "hair": "long", "headwear": "hood",
        "outer": "parka", "sleeve": "long", "belt": True, "gloves": True,
        "pal": {"S": "ffd8c0", "s": "ffe6d4", "k": "f2b494", "K": "de9a7c",
                "H": "dfe6f0", "h": "f2f6fa", "g": "ffffff", "D": "b8c4d4", "d": "96a4b8",
                "J": "1e5a8a", "I": "5ab8e8",
                "V": "e8e2d6", "v": "fbf8f2", "m": "c8c0b0",
                "N": "3a5a7a", "n": "4e74a0", "M": "2a4460", "O": "1c3048",
                "C": "e8e2d6", "c": "fbf8f2", "E": "c8c0b0",
                "T": "3a5a7a", "t": "4e74a0", "u": "2a4460", "U": "1c3048",
                "R": "7a5236", "r": "966a48", "Q": "5e3e28",
                "P": "5a4a3c", "p": "74604e", "Z": "463a2e", "z": "362c22",
                "A": "e0d6c4", "a": "f2ead8", "G": "bcb09c", "X": "6a5a4a", "x": "54463a"},
    },
    # 심해 연구원 지호: excitable young researcher, messy auburn hair, goggles, white lab coat
    "morae": {
        "hair": "messy", "bangs": "messy", "headwear": "goggles",
        "outer": "coat", "coat_len": "knee", "sleeve": "long", "belt": False, "collar": "vneck",
        "pal": {"S": "ffcca0", "s": "ffdcb8", "k": "f2a678", "K": "dc8a5e",
                "H": "8a4a2e", "h": "a8623e", "g": "c88050", "D": "6a3420", "d": "4a2214",
                "J": "1e4a7a", "I": "4a9ad8",
                "C": "4ab4d8", "c": "8ae0f4", "Q": "3a3a44", "Y": "c8ccd4", "y": "9aa0aa",
                "N": "f2f4f6", "n": "ffffff", "M": "d0d6de", "O": "b0b8c4",
                "T": "2a8a9a", "t": "3aa8b8", "u": "1e6a78", "U": "145260",
                "P": "3a4a5a", "p": "4c5e72", "Z": "2c3a48", "z": "222c38",
                "A": "2a3a4a", "a": "3a4e62", "G": "1c2834", "X": "f2c033", "x": "c8961c"},
    },
    # 떠돌이 행상 만복: wandering peddler, straw hat, striped poncho, big backpack
    "peddler": {
        "hair": "short", "beard": "stubble", "headwear": "straw",
        "outer": "poncho", "sleeve": "long", "belt": True,
        "pal": {"S": "f2b48a", "s": "fcc8a2", "k": "de9668", "K": "c47c50",
                "H": "5a3a28", "h": "74503a", "g": "8e6a4e", "D": "40281a", "d": "2c1a10",
                "b": "d49a76", "J": "4a2a14", "I": "9a6a3a",
                "V": "e8c66a", "v": "f6dc8e", "m": "c8a048",
                "C": "c9443a", "c": "e5675a", "E": "9a2e28",
                "N": "8a6a3a", "n": "a8864e", "M": "6a4e2a", "O": "4e3820",
                "T": "e8d8b0", "t": "f4e8c8", "u": "ccba90", "U": "b09e74",
                "R": "8a5a32", "r": "a8723e", "Q": "6a4224",
                "P": "6a5a44", "p": "847058", "Z": "564836", "z": "443828"},
    },
    # 수상한 선장: ghostly captain of the old kingdom, pale green skin, tricorn, long teal coat
    "captain": {
        "hair": "long", "beard": "long", "brows": True, "headwear": "tricorn",
        "outer": "coat", "coat_len": "knee", "buttons": True, "collar": "cravat",
        "sleeve": "long", "belt": True, "boots": "tall",
        "pal": {"S": "c8d8c0", "s": "dce8d4", "k": "a8bca0", "K": "8aa084",
                "H": "c8ccd0", "h": "dfe2e6", "g": "f4f6f8", "D": "a0a6ae", "d": "7c838c",
                "B": "dfe2e6", "b": "f4f6f8", "q": "a0a6ae", "J": "14604e", "I": "3ad8a8",
                "L": "3a4a44",
                "V": "22303a", "v": "34444e", "m": "141e26",
                "N": "1e4a52", "n": "2e6a72", "M": "143840", "O": "0c262c",
                "C": "f0ecdc", "c": "ffffff", "E": "d0ccbc",
                "T": "e8e4d4", "t": "f8f6ec", "u": "ccc6b2", "U": "b0aa96",
                "P": "2a2a30", "p": "3a3a42", "Z": "1e1e24", "z": "16161a",
                "A": "2a2228", "a": "3e343a", "G": "1a1418"},
    },
}


if __name__ == "__main__":
    out_dir = sys.argv[1]
    only = set(sys.argv[2:])
    os.makedirs(out_dir, exist_ok=True)
    for cid, spec in CHARACTERS.items():
        if only and cid not in only:
            continue
        build(dict(spec), os.path.join(out_dir, cid + ".png"))
        print(cid)
