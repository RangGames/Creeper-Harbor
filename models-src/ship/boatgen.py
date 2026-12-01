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


def rowboat(pack):
    s = shipgen.Ship("rowboat")
    B = Boat(pack, "oak")
    L, W = 28, 20
    h = Hull(s, "hull", (0, 0, 0))
    vanilla_hull(h, B, L, W)
    planks = opaque(pack.block("oak_planks"))
    # Thwarts (seats) across the boat
    walled(h, -8, 8, -2, 0, -3, 1, planks, name="thwart_aft", skip=("east", "west"))
    walled(h, -8, 8, -2, 0, 5, 9, planks, name="thwart_mid", skip=("east", "west"))
    # The vanilla paddles shipped inside, resting on the thwarts, blades aft over the floor
    paddle(h, B, "oar_l", -5, -4, y=1.0)
    paddle(h, B, "oar_r", 5, -4, y=1.0)
    # Stern pole with the pennant streaming aft
    h.pole("pole", 0, 0, 17, -13, 2, B)
    f = Hull(s, "flag", (0, 16, -13), parent="hull")
    flag(f, pack, 0, 12, 17, -21, -14, "red", "white")
    s.length, s.beam = L * TEXEL, W * TEXEL
    return s


def trawler(pack):
    s = shipgen.Ship("harbor_trawler")
    B = Boat(pack, "spruce")
    L, W = 38, 22
    h = Hull(s, "hull", (0, 0, 0))
    vanilla_hull(h, B, L, W)
    planks = opaque(pack.block("spruce_planks"))
    roof = opaque(pack.block("blue_wool"))
    glass = windowed(pack.block("glass"))
    # Wheelhouse aft: spruce planks, blue wool roof, glass windows
    walled(h, -7, 7, -3, 9, -17, -8, planks, top=roof, name="cabin")
    walled(h, -8, 8, 9, 10, -18, -7, roof, name="cabin_roof")
    # Windows stand one texel proud of the walls (no shared planes)
    h.box("cabin_window", -5, 5, 4, 7, -8, -7, {"north": tile(glass, 10, 3, keep=0)})
    h.box("cabin_window_l", -8, -7, 4, 7, -15, -10, {"west": tile(glass, 5, 3, keep=0)})
    h.box("cabin_window_r", 7, 8, 4, 7, -15, -10, {"east": tile(glass, 5, 3, keep=0)})
    # Catch crate between the wheelhouse and the mast: the chest boat's chest
    chest(h, B, 0, -3, -1)
    # Life ring on the cabin back (orange wool), above the stern board
    ring = opaque(pack.block("orange_wool"))
    walled(h, -3, 3, 7, 8, -18, -17, ring, name="ring_top")
    walled(h, -3, 3, 2, 3, -18, -17, ring, name="ring_bot")
    walled(h, -3, -2, 3, 7, -18, -17, ring, name="ring_l")
    walled(h, 2, 3, 3, 7, -18, -17, ring, name="ring_r")
    m = Hull(s, "mast", (0, -3, 6), parent="hull")
    # The mast runs up past the flag so the flag flies from it, the light on top
    m.pole("mast", 0, -3, 37, 6, 2, B)
    m.pole("yard", 22, -7, 7, 6, 1, B, along="x")
    masthead(m, pack, 0, 37, 6)
    sail = Hull(s, "sail", (0, 27, 6), parent="mast")
    # Fore-and-aft sail behind the mast, above the crate, boom under it
    cloth = opaque(pack.block("white_wool"))
    sail.box("sail", -0.5, 0.5, 11, 27, -7, 5,
             {"east": tile(cloth, 12, 16, keep=0), "west": tile(cloth, 12, 16, keep=0),
              "north": tile(cloth, 1, 16, keep=0), "south": tile(cloth, 1, 16, keep=0)})
    sail.pole("boom", 0, -8, 6, 10, 1, B, along="f")
    f = Hull(s, "flag", (0, 37, 6), parent="mast")
    flag(f, pack, 0, 33, 37, -1, 5, "blue", "white")
    s.length, s.beam = L * TEXEL, W * TEXEL
    return s


def icebreaker(pack):
    s = shipgen.Ship("icebreaker")
    B = Boat(pack, "dark_oak")
    L, W = 42, 24
    h = Hull(s, "hull", (0, 0, 0))
    vanilla_hull(h, B, L, W)
    iron = opaque(pack.block("iron_block"))
    planks = opaque(pack.block("dark_oak_planks"))
    red = opaque(pack.block("red_wool"))
    black = opaque(pack.block("black_wool"))
    yellow = opaque(pack.block("yellow_wool"))
    glass = windowed(pack.block("glass"))
    # Ice belt: iron plates over the lower half of the sides and across the bow
    walled(h, -13, -12, -6, -3, -21, 21, iron, name="belt_l", skip=("east",))
    walled(h, 12, 13, -6, -3, -21, 21, iron, name="belt_r", skip=("west",))
    walled(h, -13, 13, -6, -2, 21, 22, iron, name="belt_bow", skip=("south",))
    walled(h, -1, 1, -8, -2, 22, 24, iron, name="ice_knife")
    # Bridge aft: dark oak planks, red wool roof, glass front, funnel behind it
    walled(h, -8, 8, -3, 9, -19, -9, planks, top=red, name="bridge")
    walled(h, -9, 9, 9, 10, -20, -8, red, name="bridge_roof")
    h.box("bridge_window", -6, 6, 4, 7, -9, -8, {"north": tile(glass, 12, 3, keep=0)})
    walled(h, -2, 2, 10, 16, -17, -13, yellow, top=black, name="funnel")
    walled(h, -2, 2, 16, 18, -17, -13, black, name="funnel_top")
    # Mooring bollards forward (iron)
    walled(h, -8, -6, -3, 0, 12, 14, iron, name="bollard_l")
    walled(h, 6, 8, -3, 0, 12, 14, iron, name="bollard_r")
    chest(h, B, 0, -3, 4)
    m = Hull(s, "mast", (0, 10, -11), parent="hull")
    m.pole("mast", 0, 10, 36, -11, 2, B)
    walled(m, -5, 5, 24, 25, -11.5, -10.5, iron, name="radar")
    m.pole("crosstree", 20, -5, 5, -11, 1, B, along="x")
    masthead(m, pack, 0, 36, -11)
    f = Hull(s, "flag", (0, 36, -11), parent="mast")
    flag(f, pack, 0, 32, 36, -17, -12, "red", "white")
    s.length, s.beam = L * TEXEL, W * TEXEL
    return s


def explorer(pack):
    s = shipgen.Ship("ocean_explorer")
    B = Boat(pack, "mangrove")
    L, W = 52, 26
    h = Hull(s, "hull", (0, 0, 0))
    vanilla_hull(h, B, L, W)
    planks = opaque(pack.block("mangrove_planks"))
    glass = windowed(pack.block("glass"))
    cloth = opaque(pack.block("white_wool"))
    red = opaque(pack.block("red_wool"))
    # Raised aftcastle: mangrove planks with a rail of boat sides on top, stern windows, lantern
    walled(h, -10, 10, -3, 6, -23, -14, planks, name="aftcastle")
    rail = tile(B.side, 12, 6)
    h.box("aft_rail_l", -13, -11, 0, 6, -26, -14, {"west": rail, "east": flip(tile(B.side_in, 12, 6)),
                                                    "up": rot(tile(B.side_top, 12, 2, keep=1)), "north": B.side_end})
    h.box("aft_rail_r", 11, 13, 0, 6, -26, -14, {"east": rail, "west": flip(tile(B.side_in, 12, 6)),
                                                  "up": rot(tile(B.side_top, 12, 2, keep=1)), "north": B.side_end})
    h.box("aft_rail_back", -11, 11, 0, 6, -26, -24, {"south": tile(B.stern, 22, 6), "north": tile(B.stern_in, 22, 6),
                                                       "up": tile(B.stern_top, 22, 2, keep=1)})
    h.box("aft_window", -6, 6, -4, 0, -27, -26, {"south": tile(glass, 12, 4, keep=0)})
    lantern(h, pack, 0, 6, -21)
    # Bowsprit (paddle shaft) out over the bow
    h.pole("bowsprit", 0, 22, 34, 1, 2, B, along="f")
    chest(h, B, -4, -3, 12)
    chest(h, B, 0, -3, -8, name="chest_b")
    m = Hull(s, "mast", (0, -3, 2), parent="hull")
    m.pole("mast", 0, -3, 40, 2, 3, B)
    walled(m, -4, 4, 33, 35, -2, 6, planks, name="nest")
    m.pole("yard_low", 14, -14, 14, 3.5, 2, B, along="x")
    m.pole("yard_top", 30, -11, 11, 3.5, 2, B, along="x")
    sail = Hull(s, "sail", (0, 30, 2), parent="mast")
    # Square sail in front of the mast between the yards, a red band across
    sw, sh = 26, 15
    face = tile(cloth, sw, sh, keep=0)
    for y in range(6, 9):
        face[y] = tile(red, sw, 1, keep=0)[0]
    sail.box("sail", -13, 13, 15, 30, 4.5, 5.5,
             {"north": face, "south": flip(face), "east": tile(cloth, 1, sh, keep=0),
              "west": tile(cloth, 1, sh, keep=0)})
    f = Hull(s, "flag", (0, 40, 2), parent="mast")
    flag(f, pack, 0, 35, 40, -6, 1, "blue", "yellow")
    s.length, s.beam = L * TEXEL, W * TEXEL
    return s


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
