"""Fish painter in the style of the reference pond koi (the user's chosen example).

What the koi texture does, and this painter copies:
- Bright, high-value colors. Shade by shifting hue, not by going dark: the shade of yellow is
  orange, the shade of white is a cool blue-grey, the shade of red leans to crimson.
- Side faces in rows: the top rows in the body color, one darker row across the middle (the
  lateral band), the lowest third a pale belly; a few shade pixels in short vertical runs every
  3-4 pixels (scale rows).
- Top faces in the body color with a highlight pixel in each corner and a shade row every 4
  pixels; bottom faces pale belly with a soft checker in the middle; rear faces a step darker.
- Markings are clean patches/bands in their own 3-tone ramp (lighter top-left, darker bottom).
- Eyes: 2x2 (dark violet top row, black bottom row) with pale pixels in front and below.
- Mouth: a grey line across the snout's front face.
- Fins pale and light: the root in the body color, the rest a pale tint of the fin color, the
  outline a step darker than the inside.

Species colors are designed from the real fish (fantasy species from their name): SPECIES.
"""
import colorsys
import math


def hexc(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def hsv(c):
    return colorsys.rgb_to_hsv(*(x / 255 for x in c))


def rgb(h, s, v):
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h % 1.0, max(0, min(1, s)), max(0, min(1, v))))


def toward(h, target, amount):
    d = (target - h + 0.5) % 1.0 - 0.5
    return h + max(-amount, min(amount, d))


def ramp(c):
    """[highlight, base, shade, deep] with hue-shifted shades like the koi."""
    h, s, v = hsv(c)
    if s < 0.12:
        # white / grey: cool blue-grey shades
        return [rgb(0.6, s * 0.5, min(1, v + 0.03)), c, rgb(0.62, s + 0.07, v - 0.08),
                rgb(0.64, s + 0.12, v - 0.18)]
    warm = h < 0.2 or h > 0.9
    shade_to = 0.98 if warm else 0.68  # warm colors shade toward red, cool toward blue-violet
    return [rgb(toward(h, 0.14, 0.03), s - 0.18, v + 0.08), c,
            rgb(toward(h, shade_to, 0.035), s + 0.08, v - 0.08),
            rgb(toward(h, shade_to, 0.06), s + 0.12, v - 0.18)]


def mix(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def hsh(a, b, salt=0):
    n = (int(a) * 73856093) ^ (int(b) * 19349663) ^ (salt * 83492791)
    n = (n ^ (n >> 13)) * 1274126177
    return ((n ^ (n >> 16)) & 0xFFFF) / 65536.0


EYE_TOP = (49, 43, 60)
EYE_BOTTOM = (0, 0, 0)
MOUTH = (155, 156, 171)

# ---------------------------------------------------------------- Species designs
# base: flank color; back: top color (optional); belly; fin; marks: list of markings
#   ("bands", color, [(t, width_px), ...], edge)   vertical bands at body fraction t (0 snout, 1 tail end)
#   ("bars", color, period, zone)                  thin dark bars over the back (zone: top share of the side)
#   ("stripe", color, f0, f1, t0, t1)              a lengthwise stripe between side rows f0..f1
#   ("saddle", color, t0, t1, f1)                  a dark patch over the back from t0..t1 down to row f1
#   ("spots", color, density, zone)                small spots
#   ("patches", color, density)                    koi-like blobs
# tail: color of tail_2 + caudal fin (optional); fin_tip: color of fin tips (optional)
SPECIES = {
    "harbor_mackerel": {"base": "#4f9fb4", "back": "#2f7f8e", "belly": "#eef3f6", "fin": "#8fb9c4",
                        "marks": [("bars", "#1d4f5e", 3, 0.5)]},
    "clown_coralfish": {"base": "#ff8a2a", "belly": "#ffb25a", "fin": "#ff9a3a",
                        "marks": [("bands", "#fbfbff", [(0.24, 2), (0.56, 2), (0.92, 1)], None)], "bands_top": True,
                        },
    "archipelago_marlin": {"base": "#3f78c8", "back": "#24418a", "belly": "#e8eef6", "fin": "#3a5fb8",
                           "marks": [("bands", "#8fd0f4", [(0.3, 1), (0.42, 1), (0.54, 1), (0.66, 1)], None)],
                           "fin_pale": False},
    "blue_tang": {"base": "#2f6fe6", "belly": "#5f97f2", "fin": "#2a58c8",
                  "marks": [("saddle", "#1a1a3a", 0.18, 0.78, 0.45)],
                  "tail": "#ffd23a", "fin_pale": False},
}


class Painter:
    def __init__(self, spec, length_z, z_front, z_back):
        self.spec = spec
        self.base = hexc(spec["base"])
        self.back = hexc(spec["back"]) if spec.get("back") else self.base
        self.belly = hexc(spec["belly"])
        self.fin = hexc(spec["fin"])
        self.tail = hexc(spec["tail"]) if spec.get("tail") else None
        self.fin_edge = hexc(spec["fin_edge"]) if spec.get("fin_edge") else None
        self.z0, self.z1 = z_front, z_back
        self.rb, self.rk, self.rl, self.rf = ramp(self.base), ramp(self.back), ramp(self.belly), ramp(self.fin)

    def t(self, z):
        return (z - self.z0) / max(1e-6, self.z1 - self.z0)

    # -------- markings: color (as ramp index 0..2 of the mark color) or None
    def mark(self, z, f, face):
        for m in self.spec.get("marks", []):
            kind = m[0]
            if face == "up" and (kind in ("stripe", "saddle") or (kind == "bands" and not self.spec.get("bands_top"))):
                continue
            if kind == "bands":
                col, bands, edge = hexc(m[1]), m[2], m[3]
                for tb, wpx in bands:
                    zc = self.z0 + tb * (self.z1 - self.z0)
                    half = wpx / 2
                    if zc - half <= z < zc + half:
                        return ramp(col)[0 if f < 0.2 else (1 if f < 0.75 else 2)]
                    if edge and (zc - half - 1 <= z < zc - half or zc + half <= z < zc + half + 1):
                        return hexc(edge)
            elif kind == "bars":
                col, period, zone = hexc(m[1]), m[2], m[3]
                wob = round(1.2 * math.sin(f * 9.0 + math.floor(z) * 0.7))
                if f < zone and (math.floor(z) + wob) % period == 0:
                    return ramp(col)[1]
            elif kind == "stripe":
                col, f0, f1, t0, t1 = hexc(m[1]), m[2], m[3], m[4], m[5]
                if f0 <= f < f1 and t0 <= self.t(z) <= t1:
                    return ramp(col)[1]
            elif kind == "saddle":
                col, t0, t1, f1 = hexc(m[1]), m[2], m[3], m[4]
                tt = self.t(z)
                # A curved patch: deepest in the middle of its span
                if t0 <= tt <= t1:
                    k = math.sin(math.pi * (tt - t0) / (t1 - t0))
                    if f < f1 * (0.4 + 0.6 * k):
                        return ramp(col)[1 if f > 0.1 else 0]
            elif kind == "spots":
                col, dens, zone = hexc(m[1]), m[2], m[3]
                if f < zone and hsh(math.floor(z) // 2, math.floor(f * 8), 7) < dens and (math.floor(z) % 2 == 0):
                    return ramp(col)[1]
            elif kind == "patches":
                col, dens = hexc(m[1]), m[2]
                cell = hsh(math.floor(z) // 3, math.floor(f * 3), 9)
                if f < 0.6 and cell < dens:
                    return ramp(col)[1 if f > 0.15 else 0]
        return None

    def tail_zone(self, bone):
        return self.tail is not None and bone in ("tail_2", "tail_fin")

    # -------- boxes
    def box(self, bone, box, face, u, v, w, h, a, b, eye, is_head):
        """box: element (px coordinates); (a, b) world coordinates of the pixel."""
        rb = ramp(self.tail) if self.tail_zone(bone) else self.rb
        rk = ramp(self.tail) if self.tail_zone(bone) else self.rk
        rl = self.rl
        if face in ("east", "west"):
            z, y = a, b
            f = (v + 0.5) / h
            if eye:
                ey, ez = eye
                zi, yi = math.floor(z), math.floor(y)
                ez0, ey0 = math.floor(ez), math.floor(ey)
                big = h >= 5 and w >= 5
                ew = 2 if big else 1
                eh = 2 if h >= 4 else 1
                if ez0 <= zi < ez0 + ew and ey0 - eh + 1 <= yi <= ey0:
                    return EYE_TOP if (yi == ey0 and eh == 2) else EYE_BOTTOM
                # pale rim in front of the eye (and below it on big heads)
                if zi == ez0 - 1 and ey0 - eh + 1 <= yi <= ey0:
                    return rl[0]
                if big and yi == ey0 - eh and ez0 <= zi < ez0 + ew:
                    return rl[0]
            if f >= 0.68:
                return rl[2] if v == h - 1 else rl[1 if hsh(z, y, 3) > 0.15 else 0]
            m = self.mark(z, f, face)
            if m is not None:
                return m
            if v == 0 and (u == 0 or u == w - 1) and h > 2:
                return rk[0]  # corner highlight
            if 0.48 <= f < 0.62 or (f >= 0.62 and h <= 3):
                return rb[2]  # the darker band across the middle
            row = rk if f < 0.25 else rb
            return row[1]
        if face == "up":
            x, z = a, b
            m = self.mark(z, 0.0, face)
            if m is not None:
                return m
            if (u == 0 or u == w - 1) and (v == 0 or v == h - 1):
                return rk[0]
            if math.floor(z) % 4 == 2:
                return rk[2]
            return rk[1]
        if face == "down":
            x, z = a, b
            mid = 0 < u < w - 1 and (math.floor(z) + u) % 2 == 0 and 0 < v < h - 1
            return rl[2] if mid and hsh(x, z, 5) < 0.5 else rl[1]
        # north (front) / south (rear)
        f = (v + 0.5) / h
        if face == "north" and is_head and h >= 3 and v == max(1, round(h * 0.6)):
            return MOUTH
        if f >= 0.68:
            return rl[1] if face == "north" else rl[2]
        if face == "south":
            return rb[2] if f > 0.3 else rk[2]
        return rk[1] if f < 0.25 else rb[1]

    # -------- fins (planes)
    def plane(self, bone, face, u, v, w, h, root_frac, covered_edge):
        tint = self.tail if self.tail_zone(bone) else self.fin
        rf = ramp(tint)
        pale = self.spec.get("fin_pale", True)
        light = mix(tint, self.belly, 0.45) if pale else rf[0]
        if covered_edge and self.fin_edge and root_frac > 0.6:
            return self.fin_edge
        if root_frac < 0.25:
            return rf[1]
        if covered_edge:
            return rf[1] if pale else rf[2]
        return light if root_frac > 0.5 else mix(rf[1], light, 0.5)
