"""Fish painter following the part-by-part rules read from all the reference models
(pond koi, swordfish/marlin/sailfish, hammerhead, eels, rays, squid).

Rules (what the references do, per part):
- Palette: muted (saturation ~0.15-0.4), ~5 tones per color with even value steps; darker tones
  shift hue (cool colors toward blue, warm toward red), lighter tones lose saturation.
- Side faces, top to bottom: the body color dithered with its neighbour tones (never a flat fill,
  never a smooth gradient); one darker shadow row just above the belly; an optional thin accent
  line (lateral line) in a muted contrasting hue; the belly zone pale and dithered; the last row a
  step darker.
- Top faces: mirror-symmetric about the spine; the long edges one step darker (rim), the middle a
  step lighter (spine highlight), symmetric darker marks.
- Bottom faces: pale; a darker cross row every 3 rows (belly folds) on long faces, darker rim.
- Front faces follow the side rows (mouth row darker); rear faces one step darker.
- Segments: each tail segment one step darker than the one before (head and body equal).
- Eyes: small. An iris pixel in front and a black pixel behind; 2x2 on tall heads. Gills: a
  darker vertical line at the rear of the head side.
- Fins: darker than the body (body color two steps down), dithered; the leading edge a step
  lighter, the rest of the outline a step darker; optional ray stripes (alternating columns).
  Koi-like species set pale fins (the body color only at the root).
- Markings: patches/bands in their own ramp, a darker one-pixel rim around a lighter inside, and
  continuous across faces (painted from world coordinates).
"""
import colorsys
import json
import math
import os

# Look variants for trying directions: FISH_STYLE='{"dither": 1, "sat": 1, "val": 0, "step": 1}'
# and FISH_SPEC='{"harbor_mackerel": {...overrides}}'
STYLE = {"dither": 1.0, "sat": 1.0, "val": 0.0, "step": 1.0}
STYLE.update(json.loads(os.environ.get("FISH_STYLE", "{}")))


def hexc(h):
    h = h.lstrip("#")
    return tuple(int(h[i:i + 2], 16) for i in (0, 2, 4))


def _hsv(c):
    return colorsys.rgb_to_hsv(*(x / 255 for x in c))


def _rgb(h, s, v):
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb(h % 1.0, max(0, min(1, s)), max(0, min(1, v))))


def _toward(h, target, amount):
    d = (target - h + 0.5) % 1.0 - 0.5
    return h + max(-amount, min(amount, d))


def ramp(c):
    """7 tones, index 0 darkest .. 3 = c .. 6 lightest."""
    h, s, v = _hsv(c)
    s, v = s * STYLE["sat"], v + STYLE["val"]
    warm = h < 0.17 or h > 0.92
    out = []
    for k in range(-3, 4):
        if s < 0.12:
            hh, ss = (_toward(h, 0.6, 0.05 * -k), s + 0.03 * -k) if k < 0 else (h, s * 0.7)
        elif k < 0:
            hh, ss = _toward(h, 0.99 if warm else 0.66, (0.01 if warm else 0.02) * -k), s + 0.04 * -k
        else:
            hh, ss = _toward(h, 0.13, 0.012 * k), s - 0.06 * k
        out.append(_rgb(hh, ss, v + 0.085 * STYLE["step"] * k))
    return out


def hsh(a, b, salt=0):
    n = (int(math.floor(a)) * 73856093) ^ (int(math.floor(b)) * 19349663) ^ (salt * 83492791)
    n = (n ^ (n >> 13)) * 1274126177
    return ((n ^ (n >> 16)) & 0xFFFF) / 65536.0


def dither(r, idx, a, b, salt=0):
    """A tone around r[idx]: mostly idx, some neighbours (the references' mixed pixels)."""
    x = hsh(a, b, salt)
    if x < 0.2 * STYLE["dither"]:
        idx -= 1
    elif x > 1 - 0.18 * STYLE["dither"]:
        idx += 1
    return r[max(0, min(len(r) - 1, idx))]


BLACK = (14, 14, 20)
SEGMENT_STEP = {"head": 0, "body": 0, "tail_1": -1, "tail_2": -2, "tail_fin": -2}

# ---------------------------------------------------------------- Species designs
# base: side color; back: top color (optional, defaults to base); belly; fin (optional: base two
# steps down); eye: iris color; line: lateral line color (optional)
# marks:
#   ("bars", color, period, zone)            vertical wavy bars over the back (zone: share of the side)
#   ("bands", color, [(t, width_px), ...])    full-height bands at body fraction t (0 snout .. 1 tail end)
#   ("patch", color, t0, t1, f0, f1)          a rounded patch on the side (f: side row fraction)
#   ("spots", color, density, zone)           small spots
# tail: color for tail_2 + caudal (optional); fin_pale: koi-like pale fins; rays: ray stripes on fins
SPECIES = {
    "harbor_mackerel": {"base": "#6f9a98", "back": "#3f6f74", "belly": "#dfe6e4", "eye": "#c9b46a",
                        "line": "#a8a77a", "marks": [("bars", "#243c44", 3, 0.55)], "marks_top": True},
    "clown_coralfish": {"base": "#d9702f", "belly": "#e59a55", "eye": "#3a2a1e",
                        "marks": [("bands", "#ece6dc", [(0.22, 2), (0.55, 2), (0.93, 1)], "#2a2224")],
                        "fin": "#d0662a", "fin_edge": "#2a2224", "marks_top": True},
    "archipelago_marlin": {"base": "#3f5f8a", "back": "#2b3d5e", "belly": "#d3dbe0", "eye": "#4ab8b0",
                           "line": "#8a9a72",
                           "marks": [("bands", "#8fb3cc", [(0.34, 1), (0.46, 1), (0.58, 1), (0.7, 1)])],
                           "fin": "#26324d", "rays": True},
    "blue_tang": {"base": "#3d64b0", "belly": "#5f82c0", "eye": "#2a2a40",
                  "marks": [("patch", "#262c4c", 0.2, 0.85, 0.15, 0.5)],
                  "tail": "#d9b23a", "fin": "#2f4f96", "fin_edge": "#1c2034"},
}


for _k, _v in json.loads(os.environ.get("FISH_SPEC", "{}")).items():
    SPECIES[_k] = {**SPECIES.get(_k, {}), **_v}


class Painter:
    def __init__(self, spec, length_z, z_front, z_back):
        self.spec = spec
        base = hexc(spec["base"])
        self.rb = ramp(base)
        self.rk = ramp(hexc(spec["back"])) if spec.get("back") else self.rb
        self.rl = ramp(hexc(spec["belly"]))
        self.rf = ramp(hexc(spec["fin"])) if spec.get("fin") else ramp(self.rb[1])
        self.rt = ramp(hexc(spec["tail"])) if spec.get("tail") else None
        self.eye = hexc(spec.get("eye", "#c9b46a"))
        self.line = ramp(hexc(spec["line"])) if spec.get("line") else None
        self.fin_edge = hexc(spec["fin_edge"]) if spec.get("fin_edge") else None
        self.z0, self.z1 = z_front, z_back

    def t(self, z):
        return (z - self.z0) / max(1e-6, self.z1 - self.z0)

    # -------- markings: the mark's ramp, or None
    def mark_at(self, z, f):
        for m in self.spec.get("marks", []):
            kind = m[0]
            if kind == "bands":
                for tb, wpx in m[2]:
                    zc = self.z0 + tb * (self.z1 - self.z0)
                    if zc - wpx / 2 <= z < zc + wpx / 2:
                        return m
                    if len(m) > 3 and self.z1 - self.z0 >= 18 and (zc - wpx / 2 - 1 <= z < zc - wpx / 2 or zc + wpx / 2 <= z < zc + wpx / 2 + 1):
                        return ("edge", m[3])
            elif kind == "bars":
                period, zone = m[2], m[3]
                wob = round(1.2 * math.sin(f * 9.0 + math.floor(z) * 0.7))
                if f < zone and (math.floor(z) + wob) % period == 0:
                    return m
            elif kind == "patch":
                t0, t1, f0, f1 = m[2], m[3], m[4], m[5]
                tt = self.t(z)
                if t0 <= tt <= t1:
                    k = math.sin(math.pi * (tt - t0) / (t1 - t0)) ** 0.5
                    mid = (f0 + f1) / 2
                    if abs(f - mid) <= (f1 - f0) / 2 * k:
                        return m
            elif kind == "spots":
                dens, zone = m[2], m[3]
                if f < zone and math.floor(z) % 2 == 0 and hsh(z // 2, f * 8, 7) < dens:
                    return m
        return None

    def mark(self, z, f, fstep, a, b):
        """Marked pixel color with a darker rim and lighter inside, or None."""
        m = self.mark_at(z, f)
        if m is None:
            return None
        if m[0] == "edge":
            return hexc(m[1])
        r = ramp(hexc(m[1]))
        rim = any(self.mark_at(z + dz, f + df) is not m
                  for dz, df in ((1, 0), (-1, 0), (0, fstep), (0, -fstep)) if 0 <= f + df < 1)
        if rim and m[0] == "patch":
            return r[2]
        return dither(r, 4 if f < 0.3 else 3, a, b, 11)

    def tail_zone(self, bone):
        return self.rt is not None and bone in ("tail_2", "tail_fin")

    # -------- boxes
    def box(self, bone, q, face, u, v, w, h, a, b, eye, is_head):
        step = SEGMENT_STEP.get(bone, 0)
        rb = self.rt if self.tail_zone(bone) else self.rb
        rk = self.rt if self.tail_zone(bone) else self.rk
        rl = self.rl
        mid = 3 + step
        if face in ("east", "west"):
            z, y = a, b
            f = (v + 0.5) / h
            if eye:
                ey, ez = eye
                zi, yi, ez0, ey0 = math.floor(z), math.floor(y), math.floor(ez), math.floor(ey)
                if h >= 6:
                    if ez0 <= zi <= ez0 + 1 and ey0 - 1 <= yi <= ey0:
                        return self.eye if (zi == ez0 and yi == ey0) else BLACK
                elif yi == ey0 and ez0 <= zi <= ez0 + 1:
                    return self.eye if zi == ez0 else BLACK
            belly0 = 0.62 if h >= 4 else 0.67
            if f >= belly0:
                if v == h - 1 and h >= 4:
                    return dither(rl, 2 + step, a, b, 3)
                return dither(rl, 4 + step, a, b, 3)
            if is_head and u in (0, w - 1) and h >= 4 and 0.25 < f < belly0 and \
                    ((face == "east" and u == w - 1) or (face == "west" and u == 0)):
                return rb[max(0, mid - 1)]  # gill line at the rear of the head
            m = self.mark(z, f, 1 / h, a, y)
            if m is not None:
                return m
            row_shadow = belly0 - 1 / h
            if self.line is not None and h >= 5 and row_shadow <= f < belly0:
                return dither(self.line, 3 + step, a, b, 5)
            if row_shadow - (1 / h if self.line is not None and h >= 5 else 0) <= f < belly0:
                return dither(rb, mid - 1, a, b, 4)
            r = rk if f < 0.3 else rb
            return dither(r, mid + (1 if f < 0.3 and r is rb else 0), a, b, 1)
        if face == "up":
            x, z = a, b
            dx = abs(x - 8)
            m = self.mark(z, 0.05, 1 / max(1, h), dx, z) if self.spec.get("marks_top") else None
            if m is not None:
                return m
            if u in (0, w - 1) and w >= 3:
                return dither(rk, mid - 1, dx, z, 2)
            if w >= 3 and dx < 1:
                return dither(rk, mid + 1, dx, z, 2)
            return dither(rk, mid, dx, z, 2)
        if face == "down":
            x, z = a, b
            dx = abs(x - 8)
            if (u in (0, w - 1) and w >= 3) or (h >= 6 and v % 3 == 2):
                return dither(rl, 3 + step, dx, z, 6)
            return dither(rl, 4 + step, dx, z, 6)
        # north (front) / south (rear)
        f = (v + 0.5) / h
        x = a
        dx = abs(x - 8)
        back = -1 if face == "south" else 0
        if f >= 0.62:
            if face == "north" and is_head and v == math.floor(h * 0.62) and h >= 3:
                return rl[2]  # mouth
            return dither(rl, 4 + step + back, dx, v, 8)
        return dither(rk if f < 0.3 else rb, mid + back, dx, v, 8)

    # -------- fins (planes)
    def plane(self, bone, face, u, v, w, h, root_frac, edge, a, b, leading):
        step = -1 if bone == "tail_fin" else 0
        if self.spec.get("fin_pale"):
            pale = ramp(self.rl[4])
            r = self.rb if root_frac < 0.25 else pale
            return dither(r, 3, a, b, 9)
        r = self.rt if self.tail_zone(bone) else self.rf
        if edge:
            if self.fin_edge is not None and root_frac > 0.75:
                return self.fin_edge
            return r[4 + step] if leading else r[2 + step]
        idx = 3 + step - (1 if root_frac > 0.7 else 0)
        if self.spec.get("rays") and math.floor(a) % 2 == 0:
            idx += 1
        return dither(r, idx, a, b, 10)
