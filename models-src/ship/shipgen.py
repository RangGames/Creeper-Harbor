"""Ship decoration models for Creeper Harbor (rigs/ships.yml: rig/ship/<ship>/<bone>).

Style follows the server's hand-made tools and rods (see models-src/rod/gen/rodgen.py):
- few chunky parts, sizes snapped to 0.5 model units, tilts only in 22.5 degree steps
  (the bow is two plank stages: 22.5 then 45 degrees)
- 1 texture pixel per model unit, patterns drawn by rule (plank seams, butt joints every
  9 px staggered per board, rivet grids, canvas seams), never random; the game shades faces
- muted, earthy ramps (the rod/tool wood ramps plus paints in the same value range)

Space: blocks, x = right, y = up, f = forward (the rig faces -Z, so z = -f). The hull's origin
is the boat centre at the decoration seat height; ShipFx shifts the rig back onto the boat
centre when the seat moves. Each part (bone) has its own origin (the bone pivot) and scale
(model unit = scale / 16 blocks), so tall masts still fit the model's -16..32 range.

Usage: python3 shipgen.py <pack assets/harbor dir> [rigs yml out]
Writes items/rig/ship/<ship>/<part>.json, models/item/rig/ship/<ship>/<part>.json and
textures/item/rig/ship/<ship>.png; prints the rig pivots/scales used by rigs/ships.yml.
"""
import json
import math
import os
import struct
import sys
import zlib

RAMPS = {
    "wood": ["#644a29", "#705731", "#7e6237", "#8d7443", "#af8f55"],
    "end": ["#7e6237", "#917541", "#9b7a45", "#a38249", "#b39358"],
    "light_wood": ["#7e643a", "#9c7e4b", "#b39358", "#c3a875", "#e0ceac"],
    "dark_wood": ["#291a0c", "#3e2912", "#4f3218", "#53381a", "#68512e"],
    "cloth": ["#8f7863", "#a18b77", "#bba38b", "#cab39b", "#dcc7ae"],
    "navy": ["#1f2a40", "#283654", "#314366", "#3c5079", "#506690"],
    "red": ["#6e2620", "#86302a", "#a03d31", "#b7503c", "#cc6a4f"],
    "cream": ["#a99f8c", "#bdb39f", "#cfc6b2", "#ded6c4", "#ece6d8"],
    "teal": ["#244a4a", "#2d5b5a", "#376d6b", "#43807d", "#5a9a96"],
    "yellow": ["#8a6a1e", "#a3802a", "#bb9636", "#cfab47", "#e0c062"],
    "black": ["#1d1a1c", "#262225", "#2f2a2d", "#3a3437", "#4a4346"],
    "metal": ["#44444a", "#56565d", "#6b6b72", "#83838a", "#a2a2a8"],
    "gold": ["#6e5222", "#8c6a2b", "#a98136", "#c49a46", "#dcb862"],
    "glass": ["#1b2a3a", "#24394f", "#2f4a66", "#4d6f8f", "#8fb3cf"],
    "net": ["#3d4a2a", "#4b5a33", "#5b6b3d", "#6e7f4a", "#879a5f"],
    "orange": ["#7a3a14", "#954a1b", "#b05e24", "#c7752f", "#da9045"],
    "rope": ["#6e5a3c", "#826c4a", "#977f58", "#ab9468", "#c2ac80"],
}
WOODS = {"wood", "light_wood", "dark_wood"}
PAINTS = {"navy", "red", "cream", "teal", "yellow", "black", "orange", "gold"}


def rgb(h):
    return (int(h[1:3], 16), int(h[3:5], 16), int(h[5:7], 16), 255)


def ramp(mat, i):
    r = RAMPS[mat]
    return rgb(r[max(0, min(len(r) - 1, i))])


# ---------------------------------------------------------------------- texture painting


def paint(mat, w, h, kind):
    """Pixels (rows of RGBA) for one face. kind: side | top | bottom | end."""
    px = [[(0, 0, 0, 0)] * w for _ in range(h)]
    for y in range(h):
        for x in range(w):
            px[y][x] = ramp(mat, pick(mat, x, y, w, h, kind))
    if mat == "flag_red" or mat == "flag_navy":
        pass
    return px


def pick(mat, x, y, w, h, kind):
    if mat in WOODS:
        if kind == "end":
            # End grain: concentric squares
            ring = min(x, y, w - 1 - x, h - 1 - y)
            return 1 if ring % 2 == 0 else 3
        if kind == "top":
            # Deck boards run along u; seams every 2 rows, butt joints staggered
            board = y // 2
            if y % 2 == 1:
                return 1
            return 0 if (x + board * 5) % 11 == 0 else 3
        board = y // 2
        if y % 2 == 1:
            return 1 if y < h - 1 else 0
        if (x + board * 5) % 9 == 0:
            return 0
        return 3 if y == 0 else 2
    if mat in PAINTS:
        if kind == "top":
            return 3
        if kind == "bottom":
            return 1
        if y == 0:
            return 4 if mat != "black" else 3
        if y == h - 1 and h > 2:
            return 1
        if w > 6 and x % 7 == 6:
            return 1  # plate seams
        return 2
    if mat == "metal":
        if kind != "side":
            return 2 if (x + y) % 4 else 3
        if x % 4 == 1 and y % 3 == 1:
            return 4
        if x % 4 == 2 and y % 3 == 1:
            return 0
        return 3 if y == 0 else 2
    if mat == "cloth":
        if x % 4 == 0:
            return 2
        if y == 0:
            return 4
        return 3 if y % 6 != 5 else 2
    if mat == "glass":
        if x == 0 or y == 0 or x == w - 1 or y == h - 1:
            return 0
        return 4 if (x - y) % 5 == 0 and x < 4 else 1
    if mat == "net":
        return 1 if x % 2 == 0 or y % 2 == 0 else 3
    if mat == "rope":
        return 1 if (x + y) % 3 == 0 else 3
    if mat == "end":
        ring = min(x, y, w - 1 - x, h - 1 - y)
        return 1 if ring % 2 == 0 else 3
    return 2


def flag_pixels(w, h, field, mark):
    """Flag: field color with an anchor-like mark (stock bar, shank and crown) by rule."""
    px = [[ramp(field, 2 if y > 0 else 3) for x in range(w)] for y in range(h)]
    cx = w // 2
    for y in range(h):
        for x in range(w):
            edge = x == w - 1
            shank = x == cx and 1 <= y <= h - 2
            stock = y == 1 and abs(x - cx) <= 1
            crown = y == h - 2 and abs(x - cx) <= 2
            if shank or stock or crown:
                px[y][x] = ramp(mark, 4)
            elif edge:
                px[y][x] = ramp(field, 1)
    return px


# ---------------------------------------------------------------------- atlas


class Atlas:
    def __init__(self, width):
        self.w = width
        self.rows = []  # (y, height, x cursor)
        self.h = 0
        self.cache = {}
        self.blits = []

    def place(self, key, pixels):
        if key in self.cache:
            return self.cache[key]
        h = len(pixels)
        w = len(pixels[0])
        for row in self.rows:
            if row[1] >= h and row[2] + w <= self.w:
                at = (row[2], row[0])
                row[2] += w
                break
        else:
            at = (0, self.h)
            self.rows.append([self.h, h, w])
            self.h += h
        self.blits.append((at, pixels))
        self.cache[key] = (at[0], at[1], w, h)
        return self.cache[key]

    def png(self):
        H = 1
        while H < self.h:
            H *= 2
        H = max(H, 16)
        img = [[(0, 0, 0, 0)] * self.w for _ in range(H)]
        for (x0, y0), pix in self.blits:
            for y, row in enumerate(pix):
                for x, c in enumerate(row):
                    img[y0 + y][x0 + x] = c
        raw = b"".join(b"\x00" + b"".join(bytes(c) for c in row) for row in img)

        def chunk(t, d):
            return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

        return H, (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", self.w, H, 8, 6, 0, 0, 0))
                   + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


# ---------------------------------------------------------------------- parts


class Part:
    def __init__(self, ship, name, scale, origin):
        self.ship = ship
        self.name = name
        self.scale = scale
        self.origin = origin  # (x, y, f) in blocks, rig space
        self.boxes = []

    def unit(self):
        return self.scale / 16.0

    def m(self, v, axis):
        """Block coordinate (rig space) -> model unit, snapped to 0.5 units."""
        o = self.origin[axis]
        u = 8 + (v - o) / self.unit()
        return round(u * 2) / 2

    def box(self, name, x0, x1, y0, y1, f0, f1, mat, rot=None, faces=None, pixels=None):
        """rot = (axis, angle, (x, y, f)) about a rig-space point."""
        fx = sorted((self.m(x0, 0), self.m(x1, 0)))
        fy = sorted((self.m(y0, 1), self.m(y1, 1)))
        fz = sorted((16 - self.m(f0, 2), 16 - self.m(f1, 2)))
        # z = -f in rig space: model z = 8 - (f - of) / unit  = 16 - m(f)
        frm = [fx[0], fy[0], fz[0]]
        to = [max(fx[1], fx[0] + 0.5), max(fy[1], fy[0] + 0.5), max(fz[1], fz[0] + 0.5)]
        for v in frm + to:
            if v < -16 or v > 32:
                raise ValueError(f"{self.ship}/{self.name}/{name} out of range: {frm} {to}")
        r = None
        if rot:
            axis, angle, (rx, ry, rf) = rot
            r = {"origin": [self.m(rx, 0), self.m(ry, 1), 16 - self.m(rf, 2)], "axis": axis, "angle": angle}
        self.boxes.append({"name": name, "from": frm, "to": to, "rotation": r, "mat": mat,
                           "faces": faces, "pixels": pixels})

    def mirror(self, name, x0, x1, *rest, **kw):
        """Left (x < 0) box and its mirror on the right; rotations flip their angle."""
        rot = kw.pop("rot", None)
        self.box(name + "_l", x0, x1, *rest, rot=rot, **kw)
        if rot:
            axis, angle, (rx, ry, rf) = rot
            rot = (axis, -angle if axis in ("y", "z") else angle, (-rx, ry, rf))
        self.box(name + "_r", -x1, -x0, *rest, rot=rot, **kw)


def plank_run(part, name, start, stages, y0, y1, thick, mat):
    """A side plank that turns toward the bow: stages = [(length, angle)], left side (x < 0)
    from start (x, f), mirrored to the right. Returns the end point."""
    x, f = start
    for i, (length, angle) in enumerate(stages):
        a = math.radians(angle)
        if i == len(stages) - 1 and length is None:
            # The last stage runs until it meets the centre line (the stem)
            length = (-x - 0.04) / math.sin(a)
        # Unrotated: straight forward from the joint; rotating about y by -angle swings the
        # forward end inward (toward +x) on the left side
        part.mirror(f"{name}{i}", x - thick / 2, x + thick / 2, y0, y1, f, f + length, mat,
                    rot=("y", -angle, (x, 0, f)) if angle else None)
        x += length * math.sin(a)
        f += length * math.cos(a)
    return x, f


# ---------------------------------------------------------------------- ships


def hull_common(p, L, B, top, paint_lo, paint_hi, band=None, cap="light_wood", deck="light_wood",
                bow=(0.62, 0.48)):
    """Shared hull: bottom, sides in paint bands, a two-stage bow, transom, deck and caps."""
    half = B / 2
    aft = -L / 2
    t = 0.1
    reach = (half - t / 2 - bow[0] * math.sin(math.radians(22.5)) - 0.04) / math.sin(math.radians(45))
    side_end = L / 2 - bow[0] * math.cos(math.radians(22.5)) - reach * math.cos(math.radians(45))
    bottom = -0.5
    split = -0.12
    # Bottom and keel
    p.box("bottom", -half + t, half - t, bottom, bottom + 0.12, aft + 0.05, side_end, paint_lo)
    p.box("bottom_bow", -half * 0.55, half * 0.55, bottom + 0.02, bottom + 0.14, side_end - 0.05,
          L / 2 - 0.2, paint_lo)
    p.box("keel", -0.05, 0.05, bottom - 0.08, bottom + 0.02, aft + 0.1, L / 2 - 0.15, "dark_wood")
    # Sides: lower paint, optional band, upper paint
    p.mirror("side_lo", -half, -half + t, bottom, split, aft, side_end, paint_lo)
    if band:
        p.mirror("side_band", -half - 0.02, -half + t, split, split + 0.08, aft, side_end, band)
        p.mirror("side_hi", -half, -half + t, split + 0.08, top, aft, side_end, paint_hi)
    else:
        p.mirror("side_hi", -half, -half + t, split, top, aft, side_end, paint_hi)
    # Bow: two stages per side, full height, then a stem post
    end = plank_run(p, "bow", (-half + t / 2, side_end), [(bow[0], 22.5), (None, 45)], bottom + 0.04,
                    top, t, paint_hi)
    p.box("stem", -0.06, 0.06, bottom + 0.02, top + 0.08, end[1] - 0.12, end[1] + 0.02, cap)
    # Transom and deck
    p.box("transom", -half, half, bottom, top, aft - 0.08, aft + 0.02, paint_hi)
    p.box("deck", -half + t, half - t, -0.32, -0.26, aft + 0.02, side_end + 0.05, deck)
    # Gunwale caps
    p.mirror("cap", -half - 0.03, -half + t + 0.03, top, top + 0.06, aft - 0.08, side_end, cap)
    p.box("cap_aft", -half - 0.03, half + 0.03, top, top + 0.06, aft - 0.1, aft + 0.02, cap)
    return side_end, end


def rowboat():
    s = Ship("rowboat")
    p = s.part("hull", 1.0, (0, 0, 0))
    L, B, top = 2.25, 1.375, 0.22
    side_end, _ = hull_common(p, L, B, top, "teal", "wood", band="cream", deck="dark_wood")
    # Thwarts (seats)
    p.box("thwart_aft", -0.6, 0.6, 0.0, 0.06, -0.78, -0.6, "light_wood")
    p.box("thwart_mid", -0.6, 0.6, 0.0, 0.06, 0.02, 0.2, "light_wood")
    # Oars resting along the gunwales, blades aft
    p.mirror("oar", -0.82, -0.76, 0.2, 0.26, -0.55, 0.75, "light_wood")
    p.mirror("oar_blade", -0.84, -0.74, 0.12, 0.3, -0.95, -0.55, "light_wood")
    p.mirror("oarlock", -0.74, -0.68, top, top + 0.12, 0.1, 0.16, "metal")
    # Stern pole carrying the pennant
    p.box("pole", -0.03, 0.03, top, 0.98, -1.05, -0.99, "dark_wood")
    p.box("lantern", -0.08, 0.08, 0.62, 0.76, -1.1, -0.94, "yellow")
    f = s.part("flag", 1.0, (0, 0.95, -1.02), parent="hull")
    f.box("pennant", -0.015, 0.015, 0.83, 0.95, -1.42, -1.03, "flag", pixels=("red", "cream"))
    s.length, s.beam = L, B
    return s


def trawler():
    s = Ship("harbor_trawler")
    p = s.part("hull", 1.25, (0, 0, 0))
    L, B, top = 3.0, 1.625, 0.3
    hull_common(p, L, B, top, "red", "navy", band="cream", cap="cream")
    # Wheelhouse aft
    p.box("cabin", -0.5, 0.5, -0.16, 0.7, -1.42, -0.86, "cream")
    p.box("cabin_roof", -0.56, 0.56, 0.7, 0.8, -1.48, -0.8, "navy")
    p.box("cabin_window", -0.4, 0.4, 0.36, 0.58, -0.86, -0.84, "glass")
    p.mirror("cabin_side_window", -0.52, -0.5, 0.36, 0.58, -1.32, -0.98, "glass")
    p.box("horn", -0.05, 0.05, 0.8, 0.94, -1.3, -1.2, "metal")
    # Life ring on the cabin back, buoys on the cabin sides
    p.box("ring_top", -0.16, 0.16, 0.48, 0.54, -1.46, -1.42, "orange")
    p.box("ring_bot", -0.16, 0.16, 0.2, 0.26, -1.46, -1.42, "orange")
    p.mirror("ring_side", -0.16, -0.1, 0.26, 0.48, -1.46, -1.42, "cream")
    p.mirror("buoy", -0.62, -0.5, 0.06, 0.24, -1.08, -0.96, "orange")
    # Net pile and fish crates forward of the driver
    p.box("net", -0.42, 0.18, -0.16, 0.04, 0.55, 0.95, "net")
    p.box("crate", 0.22, 0.52, -0.16, 0.1, 0.6, 0.9, "wood")
    s.part("mast", 1.5, (0, -0.16, 0.95), parent="hull")
    m = s.parts["mast"]
    m.box("mast", -0.05, 0.05, -0.16, 2.0, 0.9, 1.0, "light_wood")
    m.box("yard", -0.5, 0.5, 1.5, 1.56, 0.92, 0.98, "light_wood")
    m.box("light", -0.06, 0.06, 2.0, 2.1, 0.89, 1.01, "yellow")
    m.mirror("spreader_rope", -0.48, -0.46, 0.6, 1.5, 0.94, 0.96, "rope")
    sail = s.part("sail", 1.5, (0, 1.45, 0.95), parent="mast")
    # Fore-and-aft sail hanging behind the mast
    sail.box("sail", -0.02, 0.02, 0.35, 1.42, -0.05, 0.9, "cloth")
    sail.box("boom", -0.04, 0.04, 0.3, 0.36, -0.1, 0.92, "light_wood")
    f = s.part("flag", 1.5, (0, 2.05, 0.95), parent="mast")
    f.box("flag", -0.015, 0.015, 1.86, 2.04, 0.5, 0.92, "flag", pixels=("navy", "cream"))
    s.length, s.beam = L, B
    return s


def icebreaker():
    s = Ship("icebreaker")
    p = s.part("hull", 1.375, (0, 0, 0))
    L, B, top = 3.25, 1.75, 0.34
    side_end, end = hull_common(p, L, B, top, "black", "red", band="cream", cap="cream")
    # Ice belt: steel plates along the waterline, heavier on the bow
    p.mirror("belt", -B / 2 - 0.04, -B / 2 + 0.02, -0.3, -0.06, -L / 2 + 0.2, side_end, "metal")
    plank_run(p, "bow_plate", (-B / 2 - 0.05, side_end), [(0.62, 22.5), (None, 45)], -0.36, 0.1, 0.08,
              "metal")
    p.box("ice_knife", -0.05, 0.05, -0.62, -0.3, end[1] - 0.3, end[1] + 0.05, "metal")
    # Bridge, windows and funnel
    p.box("bridge", -0.6, 0.6, -0.16, 0.72, -1.36, -0.7, "cream")
    p.box("bridge_roof", -0.68, 0.68, 0.72, 0.8, -1.44, -0.62, "red")
    p.box("bridge_window", -0.5, 0.5, 0.44, 0.64, -0.7, -0.68, "glass")
    p.mirror("bridge_wing", -0.78, -0.6, 0.5, 0.56, -0.86, -0.7, "cream")
    p.box("funnel", -0.18, 0.18, 0.8, 1.32, -1.3, -1.0, "yellow")
    p.box("funnel_top", -0.2, 0.2, 1.32, 1.42, -1.32, -0.98, "black")
    # Bollards forward
    p.mirror("bollard", -0.5, -0.38, -0.16, 0.04, 0.6, 0.72, "black")
    s.part("mast", 1.5, (0, 0.8, -1.0), parent="hull")
    m = s.parts["mast"]
    m.box("mast", -0.05, 0.05, 0.8, 2.2, -0.95, -0.85, "metal")
    m.box("radar", -0.34, 0.34, 1.8, 1.86, -0.94, -0.86, "black")
    m.box("crosstree", -0.4, 0.4, 1.5, 1.55, -0.92, -0.88, "metal")
    m.box("light", -0.06, 0.06, 2.2, 2.3, -0.96, -0.84, "red")
    f = s.part("flag", 1.5, (0, 2.1, -0.9), parent="mast")
    f.box("flag", -0.015, 0.015, 1.92, 2.1, -1.32, -0.92, "flag", pixels=("red", "cream"))
    s.length, s.beam = L, B
    return s


def explorer():
    s = Ship("ocean_explorer")
    p = s.part("hull", 1.625, (0, 0, 0))
    L, B, top = 4.0, 1.9, 0.38
    side_end, end = hull_common(p, L, B, top, "dark_wood", "dark_wood", band="gold", cap="light_wood",
                                bow=(0.7, 0.55))
    # Raised aftcastle with rails and a lantern
    p.box("aftcastle", -B / 2 + 0.1, B / 2 - 0.1, -0.26, 0.42, -L / 2 + 0.02, -1.1, "light_wood")
    p.box("aft_door", -0.2, 0.2, -0.2, 0.3, -1.12, -1.08, "dark_wood")
    p.box("aft_stairs", -0.3, 0.3, -0.26, 0.1, -1.08, -0.86, "wood")
    p.mirror("aft_side", -B / 2, -B / 2 + 0.1, top, 0.62, -L / 2 - 0.08, -1.1, "dark_wood")
    p.box("aft_rail", -B / 2, B / 2, 0.62, 0.68, -L / 2 - 0.1, -L / 2 - 0.02, "light_wood")
    p.mirror("aft_post", -B / 2 + 0.02, -B / 2 + 0.1, 0.42, 0.82, -1.18, -1.1, "dark_wood")
    p.box("aft_window", -0.5, 0.5, 0.0, 0.26, -L / 2 - 0.1, -L / 2 - 0.08, "glass")
    p.box("lantern", -0.08, 0.08, 0.68, 0.86, -L / 2 - 0.02, -L / 2 + 0.14, "yellow")
    # Bowsprit and figurehead
    p.box("bowsprit", -0.05, 0.05, top + 0.05, top + 0.15, end[1] - 0.2, end[1] + 0.4, "light_wood",
          rot=("x", -22.5, (0, top + 0.1, end[1] - 0.2)))
    p.box("figure", -0.08, 0.08, -0.1, 0.24, end[1] - 0.04, end[1] + 0.1, "gold")
    # Cannons' ports along the sides (gold trim boxes)
    for i, f0 in enumerate((-0.5, 0.15, 0.8)):
        p.mirror(f"port{i}", -B / 2 - 0.03, -B / 2, 0.02, 0.16, f0, f0 + 0.2, "black")
    s.part("mast", 2.0, (0, 1.2, 0.25), parent="hull")
    m = s.parts["mast"]
    m.box("mast", -0.07, 0.07, -0.16, 3.0, 0.18, 0.32, "light_wood")
    m.box("nest", -0.24, 0.24, 2.3, 2.46, 0.01, 0.49, "wood")
    m.box("yard_low", -0.95, 0.95, 1.0, 1.08, 0.2, 0.3, "light_wood")
    m.box("yard_top", -0.8, 0.8, 2.12, 2.2, 0.2, 0.3, "light_wood")
    sail = s.part("sail", 2.0, (0, 2.12, 0.25), parent="mast")
    # Square sail hanging in front of the mast between the yards
    sail.box("sail", -0.88, 0.88, 1.1, 2.1, 0.34, 0.4, "cloth")
    sail.box("sail_stripe", -0.88, 0.88, 1.45, 1.62, 0.405, 0.42, "red")
    f = s.part("flag", 2.0, (0, 3.0, 0.25), parent="mast")
    f.box("flag", -0.015, 0.015, 2.72, 2.98, -0.35, 0.22, "flag", pixels=("navy", "gold"))
    s.length, s.beam = L, B
    return s


# ---------------------------------------------------------------------- output


class Ship:
    def __init__(self, name):
        self.name = name
        self.parts = {}
        self.parents = {}
        self.length = 2.2
        self.beam = 1.4

    def part(self, name, scale, origin, parent=None):
        p = Part(self.name, name, scale, origin)
        self.parts[name] = p
        self.parents[name] = parent
        return p


def face_dims(frm, to):
    dx, dy, dz = (to[i] - frm[i] for i in range(3))
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}, (dx, dy, dz)


def build(ship, out):
    atlas = Atlas(128)
    models = {}
    for pname, part in ship.parts.items():
        elements = []
        for b in part.boxes:
            dims, size = face_dims(b["from"], b["to"])
            longest = max(range(3), key=lambda i: size[i])
            faces = {}
            for face, (w, h) in dims.items():
                pw, ph = max(1, round(w)), max(1, round(h))
                axis = {"north": 2, "south": 2, "east": 0, "west": 0, "up": 1, "down": 1}[face]
                if b["mat"] == "flag":
                    field, mark = b["pixels"]
                    if face in ("east", "west"):
                        key = ("flag", field, mark, pw, ph)
                        pix = flag_pixels(pw, ph, field, mark)
                    else:
                        key = (field, pw, ph, "side")
                        pix = paint(field, pw, ph, "side")
                else:
                    kind = "top" if face == "up" else "bottom" if face == "down" else "side"
                    if b["mat"] in WOODS and axis == longest and size[longest] > 2 * min(size):
                        kind = "end"
                    key = (b["mat"], pw, ph, kind)
                    pix = paint(b["mat"], pw, ph, kind)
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
        with open(os.path.join(mdir, f"{pname}.json"), "w", newline="\n") as fh:
            json.dump(model, fh, separators=(",", ":"))
        with open(os.path.join(idir, f"{pname}.json"), "w", newline="\n") as fh:
            json.dump({"model": {"type": "minecraft:model",
                                 "model": f"harbor:item/rig/ship/{ship.name}/{pname}"}}, fh, indent=2)
            fh.write("\n")


def rig_info(ship):
    """Bone pivots (relative to the parent's origin, rig z = -f) and part scales."""
    out = []
    for name, part in ship.parts.items():
        parent = ship.parents[name]
        po = ship.parts[parent].origin if parent else (0, 0, 0)
        o = part.origin
        pivot = [round(o[0] - po[0], 4), round(o[1] - po[1], 4), round(-(o[2] - po[2]), 4)]
        out.append({"name": name, "parent": parent, "pivot": pivot, "scale": part.scale})
    return out


SHIPS = [rowboat, trawler, icebreaker, explorer]

if __name__ == "__main__":
    out = sys.argv[1] if len(sys.argv) > 1 else "pack/assets/harbor"
    info = {}
    for make in SHIPS:
        s = make()
        build(s, out)
        info[s.name] = {"length": s.length, "beam": s.beam, "bones": rig_info(s),
                        "elements": sum(len(p.boxes) for p in s.parts.values())}
    print(json.dumps(info, indent=1))
