"""Ship decorations built on the vanilla boat (rigs/ships.yml: rig/ship/<ship>/<bone>).

Every hull is the vanilla boat as the server's resource pack draws it: a plank floor between
two-texel walls six texels high (sides, bow board, stern board), wearing the pack's own boat
texture for the ship's wood (entity/boat/<wood>.png). Longer and wider ships stretch the boat by
tiling those plank faces, keeping their end columns, so every ship has the same texel size
(1.25 x vanilla: one texel = 1.25 / 16 block) instead of bigger pixels. Everything on deck is
made from the same pack: the boat's paddles (shafts become masts, booms and yards), the chest
boat's chest, and block textures (planks of the ship's wood, wool for sails, flags and roofs,
iron, glass, lantern).

The pack textures are read at build time and copied into one texture per ship; they are not
part of this repository (third-party art). Output and rig numbers follow shipgen.py.

Usage: python3 boatgen.py <server Harbor plugin dir (holds pack/)> <out assets/harbor dir>
Prints the rig pivots/scales rigs/ships.yml must use, and each hull's length and beam.
"""
import hashlib
import json
import os
import sys
import zlib
import struct

sys.path.insert(0, os.path.dirname(__file__))
import shipgen  # noqa: E402  (Atlas, Part, Ship, rig_info)

TEXEL = 1.25 / 16  # blocks per texel
SCALE = 2.5  # part scale: one model unit = two texels, so hulls up to 96 texels fit


# ---------------------------------------------------------------------- pack textures


def read_png(path):
    """RGBA rows of a PNG (any color type; palettes may use 1-8 bit indices)."""
    data = open(path, "rb").read()
    pos = 8
    idat = b""
    plte = trns = None
    while pos < len(data):
        ln, = struct.unpack(">I", data[pos:pos + 4])
        typ = data[pos + 4:pos + 8]
        body = data[pos + 8:pos + 8 + ln]
        pos += 12 + ln
        if typ == b"IHDR":
            w, h, bd, ct, _, _, il = struct.unpack(">IIBBBBB", body)
        elif typ == b"IDAT":
            idat += body
        elif typ == b"PLTE":
            plte = body
        elif typ == b"tRNS":
            trns = body
    if il != 0 or (bd != 8 and ct != 3):
        raise ValueError(f"unsupported PNG {path}: bit depth {bd}, color type {ct}, interlace {il}")
    ch = {6: 4, 2: 3, 0: 1, 4: 2, 3: 1}[ct]
    raw = zlib.decompress(idat)
    stride = (w * bd + 7) // 8 if ct == 3 else w * ch
    bpp = max(1, ch * bd // 8)
    rows = []
    prev = bytearray(stride)
    i = 0
    for _ in range(h):
        f = raw[i]
        i += 1
        line = bytearray(raw[i:i + stride])
        i += stride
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
                p = a + b - c
                pa, pb, pc = abs(p - a), abs(p - b), abs(p - c)
                line[x] = (line[x] + (a if pa <= pb and pa <= pc else b if pb <= pc else c)) & 255
        rows.append(line)
        prev = line
    px = []
    for line in rows:
        r = []
        for x in range(w):
            if ct == 3:
                per = 8 // bd
                j = (line[x // per] >> ((per - 1 - x % per) * bd)) & ((1 << bd) - 1)
                r.append(tuple(plte[j * 3:j * 3 + 3]) + ((trns[j] if trns and j < len(trns) else 255),))
                continue
            v = line[x * ch:(x + 1) * ch]
            if ct == 6:
                r.append(tuple(v))
            elif ct == 2:
                r.append((v[0], v[1], v[2], 255))
            elif ct == 0:
                r.append((v[0],) * 3 + (255,))
            else:
                r.append((v[0],) * 3 + (v[1],))
        px.append(r)
    return px


class Pack:
    def __init__(self, harbor_dir):
        self.root = os.path.join(harbor_dir, "pack", "assets", "minecraft", "textures")
        self.cache = {}

    def tex(self, rel):
        if rel not in self.cache:
            path = os.path.join(self.root, rel + ".png")
            if not os.path.isfile(path):
                raise FileNotFoundError(f"pack texture missing: {rel} ({path})")
            self.cache[rel] = read_png(path)
        return self.cache[rel]

    def crop(self, rel, x, y, w, h):
        t = self.tex(rel)
        return [list(t[y + j][x:x + w]) for j in range(h)]

    def block(self, name):
        return self.tex("block/" + name)


def opaque(px):
    """Alpha to 255 (block textures used as solid faces)."""
    return [[(c[0], c[1], c[2], 255) for c in row] for row in px]


def windowed(px, back=(38, 52, 66, 255)):
    """Glass: the pane's frame pixels over a dark sea-blue inside (see-through pixels)."""
    return [[c if c[3] >= 128 else back for c in row] for row in px]


def tile(src, w, h, keep=2):
    """w x h pixels from src by repeating its middle and keeping `keep` edge columns and rows at
    both ends (board ends and nail heads stay at the ends)."""
    sh, sw = len(src), len(src[0])

    def idx(i, n, size):
        k = min(keep, size // 3)
        if i < k:
            return i
        if i >= n - k:
            return size - (n - i)
        mid = size - 2 * k
        return k + (i - k) % max(mid, 1)

    return [[src[idx(y, h, sh)][idx(x, w, sw)] for x in range(w)] for y in range(h)]


def rot(px):
    """90 degrees clockwise (w x h -> h x w)."""
    h, w = len(px), len(px[0])
    return [[px[h - 1 - x][y] for x in range(h)] for y in range(w)]


def flip(px):
    return [list(reversed(r)) for r in px]


def solid(c, w, h):
    return [[c] * w for _ in range(h)]


def average(px):
    n = 0
    s = [0, 0, 0]
    for row in px:
        for c in row:
            if c[3] > 0:
                n += 1
                for i in range(3):
                    s[i] += c[i]
    return tuple(int(v / max(n, 1)) for v in s) + (255,)


# ---------------------------------------------------------------------- boat texture regions


class Boat:
    """Regions of entity/boat/<wood>.png (vanilla BoatModel box UVs) and chest_boat's chest."""

    def __init__(self, pack, wood):
        self.pack = pack
        b = "entity/boat/" + wood
        c = pack.crop
        self.floor = c(b, 3, 3, 28, 16)
        self.under = c(b, 34, 3, 28, 16)
        self.side = c(b, 2, 37, 28, 6)
        self.side_in = c(b, 32, 37, 28, 6)
        self.side_top = c(b, 2, 35, 28, 2)
        self.side_end = c(b, 0, 37, 2, 6)
        self.bow = c(b, 2, 29, 16, 6)
        self.bow_in = c(b, 20, 29, 16, 6)
        self.bow_top = c(b, 2, 27, 16, 2)
        self.stern = c(b, 2, 21, 18, 6)
        self.stern_in = c(b, 22, 21, 18, 6)
        self.stern_top = c(b, 2, 19, 18, 2)
        # Paddle: shaft box 2x2x18 and blade box 1x6x7 share texOffs(62, 0)
        self.shaft = c(b, 62, 18, 18, 2)
        self.shaft_top = c(b, 80, 0, 2, 18)
        self.shaft_end = c(b, 80, 18, 2, 2)
        self.blade = c(b, 62, 7, 7, 6)
        self.blade_b = c(b, 70, 7, 7, 6)
        self.blade_edge = c(b, 69, 7, 1, 6)
        self.blade_top = c(b, 69, 0, 1, 7)
        cb = "entity/chest_boat/" + wood
        self.chest_side = c(cb, 12, 88, 12, 8)
        self.chest_back = c(cb, 36, 88, 12, 8)
        self.chest_lid_side = c(cb, 12, 71, 12, 4)
        self.chest_lid_top = c(cb, 12, 59, 12, 12)


# ---------------------------------------------------------------------- texel boxes


class Hull:
    """Boxes in texels on one part. x across (left < 0), y up, f forward."""

    def __init__(self, ship, name, origin_t, parent=None):
        self.part = ship.part(name, SCALE, tuple(v * TEXEL for v in origin_t), parent=parent)
        self.origin_t = origin_t

    def box(self, name, x0, x1, y0, y1, f0, f1, faces, rot_t=None):
        """faces: {face: pixels}; omitted faces are not drawn. rot_t = (axis, angle, (x, y, f))."""
        rot_b = None
        if rot_t:
            axis, angle, (rx, ry, rf) = rot_t
            rot_b = (axis, angle, (rx * TEXEL, ry * TEXEL, rf * TEXEL))
        self.part.box(name, x0 * TEXEL, x1 * TEXEL, y0 * TEXEL, y1 * TEXEL, f0 * TEXEL, f1 * TEXEL,
                      "src", rot=rot_b, faces=faces)

    def pole(self, name, x, y0, y1, f, size, B, vertical=True, along="y"):
        """Square pole of paddle-shaft wood, `size` texels thick, along y (mast) or f / x."""
        h = size / 2
        if along == "y":
            n = int(round(y1 - y0))
            side = tile(rot(B.shaft), size, n, keep=1)
            ends = tile(B.shaft_end, size, size, keep=0)
            self.box(name, x - h, x + h, y0, y1, f - h, f + h,
                     {"north": side, "south": side, "east": side, "west": side, "up": ends, "down": ends})
        elif along == "f":
            n = int(round(y1 - y0))  # y0..y1 are f0..f1 here
            side = tile(B.shaft, n, size, keep=1)
            top = tile(B.shaft_top, size, n, keep=1)
            ends = tile(B.shaft_end, size, size, keep=0)
            self.box(name, x - h, x + h, f - h, f + h, y0, y1,
                     {"east": side, "west": side, "up": top, "down": top, "north": ends, "south": ends})
        else:  # along x: y0..y1 are x0..x1, x is the height, f the position
            n = int(round(y1 - y0))
            side = tile(B.shaft, n, size, keep=1)
            ends = tile(B.shaft_end, size, size, keep=0)
            self.box(name, y0, y1, x - h, x + h, f - h, f + h,
                     {"north": side, "south": side, "up": side, "down": side, "east": ends, "west": ends})


def cube_faces(sides, top=None, bottom=None, ns=None):
    """Faces for a box whose four walls share `sides` (callable(w, h) -> pixels)."""
    return sides, top, bottom, ns


def walled(h, x0, x1, y0, y1, f0, f1, wall, top=None, bottom=None, name="block", skip=()):
    """Box with every wall tiled from one source (a block texture)."""
    w = int(round(x1 - x0))
    d = int(round(f1 - f0))
    hh = int(round(y1 - y0))
    faces = {
        "north": tile(wall, w, hh, keep=0), "south": tile(wall, w, hh, keep=0),
        "east": tile(wall, d, hh, keep=0), "west": tile(wall, d, hh, keep=0),
        "up": tile(top or wall, w, d, keep=0), "down": tile(bottom or wall, w, d, keep=0),
    }
    for s in skip:
        faces.pop(s, None)
    h.box(name, x0, x1, y0, y1, f0, f1, faces)


def vanilla_hull(h, B, L, W):
    """The vanilla boat stretched to L x W texels: floor between 2-texel walls 6 high."""
    hw = W / 2
    hl = L / 2
    iw = W - 4
    il = L - 4
    # Floor: planks run along the hull
    h.box("floor", -hw + 2, hw - 2, -6, -3, -hl + 2, hl - 2,
          {"up": rot(tile(B.floor, il, iw)), "down": rot(tile(B.under, il, iw))})
    side = tile(B.side, L, 6)
    side_in = tile(B.side_in, L, 6)
    side_top = rot(tile(B.side_top, L, 2, keep=1))
    end = B.side_end
    h.box("side_l", -hw, -hw + 2, -6, 0, -hl, hl,
          {"west": side, "east": flip(side_in), "up": side_top, "down": side_top,
           "north": end, "south": end})
    h.box("side_r", hw - 2, hw, -6, 0, -hl, hl,
          {"east": side, "west": flip(side_in), "up": side_top, "down": side_top,
           "north": end, "south": end})
    # Bow (forward, model north) and stern boards between the sides
    h.box("bow", -hw + 2, hw - 2, -6, 0, hl - 2, hl,
          {"north": tile(B.bow, iw, 6), "south": tile(B.bow_in, iw, 6),
           "up": tile(B.bow_top, iw, 2, keep=1), "down": tile(B.bow_top, iw, 2, keep=1)})
    h.box("stern", -hw + 2, hw - 2, -6, 0, -hl, -hl + 2,
          {"south": tile(B.stern, iw, 6), "north": tile(B.stern_in, iw, 6),
           "up": tile(B.stern_top, iw, 2, keep=1), "down": tile(B.stern_top, iw, 2, keep=1)})


def paddle(h, B, name, x, f0, y=1.0):
    """A vanilla paddle (2x2x18 shaft, 1x6x7 blade) lying along the boat, blade aft."""
    h.pole(name, x, f0, f0 + 18, y, 2, B, along="f")
    h.box(name + "_blade", x - 0.5, x + 0.5, y - 3, y + 3, f0 - 7, f0,
          {"west": B.blade, "east": B.blade_b, "north": B.blade_edge, "south": B.blade_edge,
           "up": B.blade_top, "down": B.blade_top})


def chest(h, B, x, y, f, name="chest"):
    """The chest boat's chest (12 texels, lid on top)."""
    h.box(name, x - 6, x + 6, y, y + 8, f - 6, f + 6,
          {"north": B.chest_side, "south": B.chest_back, "east": B.chest_side, "west": B.chest_side,
           "up": B.chest_lid_top, "down": B.chest_lid_top})
    h.box(name + "_lid", x - 6, x + 6, y + 8, y + 12, f - 6, f + 6,
          {"north": B.chest_lid_side, "south": B.chest_lid_side, "east": B.chest_lid_side,
           "west": B.chest_lid_side, "up": B.chest_lid_top})


def lantern(h, pack, x, y, f, name="lantern"):
    """The pack's lantern body (side 6x7 and top 6x6 of block/lantern), 6 texels wide."""
    side = pack.crop("block/lantern", 0, 2, 6, 7)
    top = pack.crop("block/lantern", 0, 9, 6, 6)
    h.box(name, x - 3, x + 3, y, y + 7, f - 3, f + 3,
          {"north": side, "south": side, "east": side, "west": side, "up": top, "down": top})


def masthead(h, pack, x, y, f, name="light"):
    """Small glowstone light (2 texels) on a masthead."""
    g = tile(opaque(pack.block("glowstone")), 2, 2, keep=0)
    h.box(name, x - 1, x + 1, y, y + 2, f - 1, f + 1,
          {"north": g, "south": g, "east": g, "west": g, "up": g, "down": g})


def flag_px(pack, w, h, field, mark):
    """Wool flag with an anchor-like mark in a second wool, drawn by rule."""
    fp = tile(opaque(pack.block(field + "_wool")), w, h, keep=0)
    mc = average(pack.block(mark + "_wool"))
    cx = w // 2
    for y in range(h):
        for x in range(w):
            if (x == cx and 1 <= y <= h - 2) or (y == 1 and abs(x - cx) <= 1) or (y == h - 2 and abs(x - cx) <= 2):
                fp[y][x] = mc
    return fp


def flag(h, pack, x, y0, y1, f0, f1, field, mark):
    w = int(round(f1 - f0))
    hh = int(round(y1 - y0))
    px = flag_px(pack, w, hh, field, mark)
    edge = tile(opaque(pack.block(field + "_wool")), 1, hh, keep=0)
    h.box("flag", x - 0.5, x + 0.5, y0, y1, f0, f1,
          {"east": px, "west": flip(px), "north": edge, "south": edge})


# ---------------------------------------------------------------------- ships


HULL_SIZES = [(32, 20), (46, 24), (52, 26), (62, 30)]


def rectangular_ship(pack, i):
    wood = ["oak", "spruce", "dark_oak", "mangrove"][i]
    B = Boat(pack, wood)
    s = shipgen.Ship(["rowboat", "harbor_trawler", "icebreaker", "ocean_explorer"][i])
    L, W = HULL_SIZES[i]
    l = L // 2
    w = W // 2
    h = Hull(s, "hull", (0, 0, 0))

    def mat(k):
        return opaque(pack.block(k))

    plank = mat(wood + "_planks")
    dark = mat("dark_oak_planks")
    light = mat("oak_planks")
    iron = mat("iron_block")
    glass = windowed(pack.block("glass"))
    blue, red, white, cyan, black, yellow = [
        mat(k + "_wool") for k in ("blue", "red", "white", "cyan", "black", "yellow")
    ]
    brass = [row[3:10] for row in mat("gold_block")[7:13]]

    def box(n, x, X, y, Y, f, F, c, b=h):
        walled(b, x, X, y, Y, f, F, c, name=n)

    def pair(n, x, X, y, Y, f, F, c, b=h):
        box(n + "_r", x, X, y, Y, f, F, c, b)
        box(n + "_l", -X, -x, y, Y, f, F, c, b)

    # Full-width bow and straight rails.
    vanilla_hull(h, B, L, W)
    rail = [light, light, iron, dark][i]
    pair("gunwale", w - 2, w, 0, 1, -l, l, rail)
    box("foredeck", 2 - w, w - 2, -3, 0, l - [5, 5, 8, 9][i], l - 2, plank)
    box("bowrail", 2 - w, w - 2, 0, 1, l - 2, l, rail)
    box("sternrail", 2 - w, w - 2, 0, 1, -l, 2 - l, plank)

    def lamp(x, y, f):
        box("lamp_base" + str(x), x - 3, x + 3, y, y + 1, f - 3, f + 3, iron)
        box(
            "lamp_body" + str(x),
            x - 2,
            x + 2,
            y + 1,
            y + 5,
            f - 2,
            f + 2,
            pack.crop("block/lantern", 2, 26, 4, 4),
        )
        box("lamp_cap" + str(x), x - 3, x + 3, y + 5, y + 6, f - 3, f + 3, iron)
        box("lamp_top" + str(x), x - 1, x + 1, y + 6, y + 7, f - 1, f + 1, brass)

    if i == 0:
        for j, f in enumerate([-10, 0, 8]):
            box("seat" + str(j), -8, 8, -2, 0, f - 2, f + 2, light)
        for x in [-11, 11]:
            paddle(h, B, "oar" + str(x), x, -5, 2)
        pair("rowlock", 9, 12, 0, 1, 2, 5, iron)
        pair("grip", 10, 12, 1, 3, 13, 15, cyan)
        box("bowtrim", -5, 5, 1, 2, 14, 16, cyan)
        box("seatpad", -5, 5, 0, 1, -2, 2, cyan)
        h.pole("pole", -6, 1, 16, -15, 2, B)
        fl = Hull(s, "flag", (-6, 16, -15), parent="hull")
        flag(fl, pack, -6, 11, 16, -24, -16, "red", "white")
        box("finial", -7, -5, 16, 17, -16, -14, brass)
        lamp(4, 0, -10)
    if i == 1:
        # Keep the blue wheelhouse and its life ring together at the stern.
        walled(h, -7, 7, -3, 9, -21, -12, plank, top=blue, name="cabin")
        box("cabin_roof", -8, 8, 9, 10, -22, -11, blue)
        h.box("cabin_window", -5, 5, 4, 7, -12, -11, {"north": tile(glass, 10, 3, keep=0)})
        h.box("cabin_window_l", -8, -7, 4, 7, -19, -14, {"west": tile(glass, 5, 3, keep=0)})
        h.box("cabin_window_r", 7, 8, 4, 7, -19, -14, {"east": tile(glass, 5, 3, keep=0)})
        ring = mat("orange_wool")
        box("ring_top", -3, 3, 7, 8, -22, -21, ring)
        box("ring_bot", -3, 3, 2, 3, -22, -21, ring)
        box("ring_l", -3, -2, 3, 7, -22, -21, ring)
        box("ring_r", 2, 3, 3, 7, -22, -21, ring)
        chest(h, B, 0, -3, 11)
        pair("stripe", 12, 13, -3, -1, -23, 23, blue)
        pair("trim", 12, 13, -1, 0, -23, 23, white)
        box("bluefront", -13, 13, -3, -1, 23, 24, blue)
        box("whitefront", -13, 13, -1, 0, 23, 24, white)
        pair("buoy", 13, 14, -2, 3, -17, -14, red)
        pair("float", 13, 14, 3, 5, -17, -14, white)
        pair("brace", 8, 10, -3, 1, 11, 15, dark)
        pair("cleat", 7, 11, 1, 2, 12, 14, iron)
        m = Hull(s, "mast", (0, -3, -8), parent="hull")
        m.pole("mast", 0, -3, 37, -8, 2, B)
        masthead(m, pack, 0, 37, -8)
        m.pole("yard", 24, -7, 7, -8, 1, B, along="x")
        sail = Hull(s, "sail", (0, 29, -8), parent="mast")
        box("sail", -0.5, 0.5, 13, 29, -21, -9, white, sail)
        box("hem", -0.5, 0.5, 12, 13, -21, -9, blue, sail)
        sail.pole("boom", 0, -22, -8, 11.5, 1, B, along="f")
        fl = Hull(s, "flag", (0, 37, -8), parent="mast")
        flag(fl, pack, 0, 32, 37, -18, -9, "blue", "white")
    if i == 2:
        pair("icebelt", 13, 14, -6, -1, -26, 26, iron)
        pair("stripe", 13, 14, -1, 1, -26, 26, red)
        box("plate", -14, 14, -6, -1, 26, 27, iron)
        box("redline", -14, 14, -1, 1, 26, 27, red)
        pair("bumper", 8, 11, 1, 2, 23, 27, iron)
        chest(h, B, 0, -3, 11)
        pair("bollard", 8, 10, -3, 3, 13, 16, iron)
        pair("bollardtop", 7, 11, 3, 4, 13, 16, yellow)
        box("bridge", -9, 9, -3, 11, -24, -10, plank)
        box("band", -10, 10, 3, 5, -25, -9, red)
        pair("window", 9, 10, 6, 10, -22, -12, glass)
        for j in [-6, 0, 6]:
            box("glass" + str(j), j - 2, j + 2, 6, 10, -10, -9, glass)
        box("roof", -11, 11, 11, 13, -25, -8, red)
        pair("stack", 4, 8, 13, 21, -23, -18, yellow)
        pair("stackrim", 3, 9, 21, 23, -24, -17, black)
        m = Hull(s, "mast", (0, 13, -13), parent="hull")
        box("tower", -1, 1, 13, 32, -14, -12, iron, m)
        box("radar", -7, 7, 25, 27, -14, -12, white, m)
        masthead(m, pack, 0, 32, -13)
        fl = Hull(s, "flag", (0, 32, -13), parent="mast")
        flag(fl, pack, 0, 27, 32, -23, -14, "red", "white")
    if i == 3:
        pair("bluebelt", 15, 16, -4, -1, -31, 31, blue)
        pair("brass", 15, 16, -1, 0, -31, 31, brass)
        box("quarterdeck", -13, 13, -3, 6, -29, -15, plank)
        pair("aftwall", 13, 15, 1, 8, -31, -15, plank)
        pair("rail", 13, 15, 8, 9, -31, -15, brass)
        box("back", -13, 13, 1, 8, -31, -29, plank)
        box("rearband", -13, 13, 8, 9, -31, -29, brass)
        for j in [-8, 0, 8]:
            box("aftglass" + str(j), j - 3, j + 3, 3, 6, -32, -31, glass)
        for x in [-9, 9]:
            lamp(x, 6, -24)
        for x in [-7, 7]:
            chest(h, B, x, -3, 14, "chest" + str(x))
            body, lid = h.part.boxes[-2:]
            body["to"][1] -= 1.5
            for k in ("north", "south", "east", "west"):
                body["faces"][k] = body["faces"][k][:5]
            for key in ("from", "to"):
                lid[key][1] -= 1.5
        box("bluefront", -16, 16, -4, -1, 31, 32, blue)
        box("brassfront", -16, 16, -1, 0, 31, 32, brass)
        pair("cap", 12, 15, 1, 2, 28, 31, brass)
        m = Hull(s, "mast", (0, -3, -11), parent="hull")
        m.pole("mast", 0, -3, 43, -11, 3, B)
        box("nest", -4, 4, 35, 37, -15, -7, dark, m)
        box("nestcap", -4, 4, 37, 38, -15, -7, brass, m)
        m.pole("yard_top", 32, -15, 15, -9, 2, B, along="x")
        m.pole("yard_low", 14, -17, 17, -9, 2, B, along="x")
        sail = Hull(s, "sail", (0, 32, -11), parent="mast")
        px = tile(white, 30, 16, keep=0)
        for y in range(16):
            for x in range(30):
                a = abs(x - 14.5)
                b = abs(y - 7.5)
                if y in [1, 14] or x in [0, 29]:
                    px[y][x] = red[y][x % 16]
                if min(a, b) * 3 + max(a, b) <= 6:
                    px[y][x] = blue[y][x % 16]
                if a + b <= 2:
                    px[y][x] = brass[y % 6][x % 7]
        sail.box(
            "canvas",
            -15,
            15,
            15,
            31,
            -8,
            -7,
            {
                "north": px,
                "south": flip(px),
                "east": tile(white, 1, 16, 0),
                "west": tile(white, 1, 16, 0),
            },
        )
        fl = Hull(s, "flag", (0, 43, -11), parent="mast")
        flag(fl, pack, 0, 38, 43, -23, -12, "blue", "yellow")
    s.length = L * TEXEL
    s.beam = W * TEXEL
    return s


def rowboat(pack):
    return rectangular_ship(pack, 0)


def trawler(pack):
    return rectangular_ship(pack, 1)


def icebreaker(pack):
    return rectangular_ship(pack, 2)


def explorer(pack):
    return rectangular_ship(pack, 3)


SHIPS = [rowboat, trawler, icebreaker, explorer]


# ---------------------------------------------------------------------- output


def build(ship, out):
    atlas = shipgen.Atlas(256)
    models = {}
    for pname, part in ship.parts.items():
        elements = []
        for b in part.boxes:
            faces = {}
            for face, pix in (b["faces"] or {}).items():
                key = hashlib.sha1(repr(pix).encode()).hexdigest()
                faces[face] = atlas.place(key, pix)
            elements.append((b, faces))
        models[pname] = elements
    H, png = atlas.png()
    W = atlas.w
    tex = f"harbor:item/rig/ship/{ship.name}"
    os.makedirs(os.path.join(out, "textures/item/rig/ship"), exist_ok=True)
    with open(os.path.join(out, f"textures/item/rig/ship/{ship.name}.png"), "wb") as fh:
        fh.write(png)
    for pname, elements in models.items():
        els = []
        for b, faces in elements:
            fj = {}
            for face, (x, y, w, h) in faces.items():
                fj[face] = {"uv": [round(x * 16 / W, 4), round(y * 16 / H, 4), round((x + w) * 16 / W, 4),
                                   round((y + h) * 16 / H, 4)], "texture": "#0"}
            e = {"name": b["name"], "from": b["from"], "to": b["to"], "faces": fj}
            if b["rotation"]:
                e["rotation"] = b["rotation"]
            els.append(e)
        model = {"texture_size": [W, H], "textures": {"0": tex, "particle": tex}, "elements": els}
        mdir = os.path.join(out, f"models/item/rig/ship/{ship.name}")
        idir = os.path.join(out, f"items/rig/ship/{ship.name}")
        os.makedirs(mdir, exist_ok=True)
        os.makedirs(idir, exist_ok=True)
        # Bones that no longer exist must not linger
        for old in os.listdir(mdir):
            if old.endswith(".json") and old[:-5] not in models:
                os.remove(os.path.join(mdir, old))
                if os.path.isfile(os.path.join(idir, old)):
                    os.remove(os.path.join(idir, old))
        with open(os.path.join(mdir, f"{pname}.json"), "w", newline="\n") as fh:
            json.dump(model, fh, separators=(",", ":"))
        with open(os.path.join(idir, f"{pname}.json"), "w", newline="\n") as fh:
            json.dump({"model": {"type": "minecraft:model",
                                 "model": f"harbor:item/rig/ship/{ship.name}/{pname}"}}, fh, indent=2)
            fh.write("\n")


if __name__ == "__main__":
    harbor = sys.argv[1]
    out = sys.argv[2]
    pack = Pack(harbor)
    info = {}
    for make in SHIPS:
        s = make(pack)
        build(s, out)
        info[s.name] = {"length": round(s.length, 4), "beam": round(s.beam, 4),
                        "bones": shipgen.rig_info(s),
                        "elements": sum(len(p.boxes) for p in s.parts.values())}
    print(json.dumps(info, indent=1))
