"""Fishing rod models for Creeper Harbor in the style of the server's hand-made tools
(reference tools: weapon_dagger_1, weapon_staff_1, weapon_hammer_1, weapon_sword_1).

Style taken from those tools:
- built upright on the Y axis, few chunky parts, a part may tilt in 22.5 degree steps
  (like the staff's branches); held with the staff's display (no hand rotation)
- 1 texture pixel per model unit; all four sides of a part carry the same picture (the game
  shades the faces), the ends show end grain (concentric squares)
- wraps are a shell 0.25 larger on every side with cloth bands and transparent gaps, no
  top or bottom face
- muted, earthy colors taken from those textures; patterns are drawn by rule, never random

Part sizes are multiples of 0.5 units; only the line and the hook are thinner (0.25).

Usage: python3 rodgen.py [out_dir] -> <id>.json per rod for the Blockbench import
{"texture_size": [w, h], "png": "data:image/png;base64,...", "cubes": [{name, from, to,
rotation: {axis, angle, origin} | null, faces: {dir: [u1, v1, u2, v2] | null}}]}
"""
import base64
import json
import math
import os
import struct
import sys
import zlib

# Ramps (dark -> light). wood/end/light_wood/cloth/dark_wood come from the reference textures.
RAMPS = {
    "wood": ["#644a29", "#705731", "#7e6237", "#8d7443", "#af8f55"],
    "end": ["#7e6237", "#917541", "#9b7a45", "#a38249", "#b39358"],
    "light_wood": ["#7e643a", "#9c7e4b", "#b39358", "#c3a875", "#e0ceac"],
    "cloth": ["#8f7863", "#a18b77", "#bba38b", "#cab39b", "#dcc7ae"],
    "dark_wood": ["#291a0c", "#3e2912", "#4f3218", "#53381a", "#68512e"],
    # Same saturation and value range, new hues
    "bamboo": ["#5e5f2c", "#6f7034", "#80823e", "#94964c", "#b0b065"],
    "bamboo_node": ["#6b5a2e", "#7f6c37", "#958043", "#a99352", "#c2ab68"],
    "navy": ["#1f2a40", "#283654", "#314366", "#3c5079", "#506690"],
    "gold": ["#6e5222", "#8c6a2b", "#a98136", "#c49a46", "#dcb862"],
    "cork": ["#7d6142", "#8f7150", "#a1825d", "#b2936b", "#c4a57c"],
    "metal": ["#44444a", "#56565d", "#6b6b72", "#83838a", "#a2a2a8"],
    "rubber": ["#1d1a1c", "#262225", "#2f2a2d", "#3a3437", "#4a4346"],
    "red": ["#6e2620", "#86302a", "#a03d31", "#b7503c", "#cc6a4f"],
    "line": ["#bba38b", "#cab39b", "#dcc7ae", "#e6d6bf", "#efe3cf"],
}

FACES = ("north", "south", "east", "west", "up", "down")


def part(name, frm, to, mat, side="grain", end="endgrain", rot=None, ends=True, x_end=False):
    """x_end: the east/west faces are the part's ends (a disk on the x axis)."""
    return {"name": name, "from": frm, "to": to, "mat": mat, "side": side, "end": end,
            "rot": rot, "ends": ends, "x_end": x_end}


def box(name, cx, cz, y0, y1, w, mat, **kw):
    return part(name, [cx - w / 2, y0, cz - w / 2], [cx + w / 2, y1, cz + w / 2], mat, **kw)


def bend(origin):
    return {"axis": "x", "angle": -22.5, "origin": origin}


def tip_point(origin, length):
    a = math.radians(-22.5)
    return origin[1] + length * math.cos(a), origin[2] + length * math.sin(a)


def hanging(tip_y, tip_z):
    """Line, bobber and hook hanging from the bent tip.

    The group tilts 45 degrees toward the front (x axis, around the tip): once the display
    lays the rod along the vanilla sprite's diagonal, the line hangs straight down like the
    string of the vanilla fishing rod sprite.
    """
    ty = round(tip_y * 4) / 4
    tz = round(tip_z * 4) / 4
    z0, z1 = tz - 0.125, tz + 0.125
    swing = {"axis": "x", "angle": 45, "origin": [8, ty, tz]}

    def hang(name, frm, to, mat, side, end):
        return part(name, frm, to, mat, side, end, rot=swing)

    return [
        hang("line", [7.875, ty - 7.5, z0], [8.125, ty, z1], "line", "solid", "solid"),
        hang("bobber", [7.5, ty - 5.5, tz - 0.5], [8.5, ty - 4, tz + 0.5], "red", "bobber",
             "bobber_end"),
        hang("bobber_cap", [7.75, ty - 4, tz - 0.25], [8.25, ty - 3.5, tz + 0.25], "red",
             "solid", "solid"),
        hang("hook_shank", [7.875, ty - 9, z0], [8.125, ty - 7.5, z1], "metal", "solid",
             "solid"),
        hang("hook_bend", [7.125, ty - 9.25, z0], [8.125, ty - 9, z1], "metal", "solid",
             "solid"),
        hang("hook_point", [7.125, ty - 9, z0], [7.375, ty - 8.25, z1], "metal", "solid",
             "solid"),
    ]


def apprentice_bamboo():
    bend_o = [8, 15.5, 8]
    ty, tz = tip_point(bend_o, 5)
    return [
        box("butt_cap", 8, 8, -3, -1.5, 2.5, "light_wood"),
        box("handle", 8, 8, -1.5, 5.5, 2, "wood"),
        box("grip_wrap", 8, 8, -1, 4, 2.5, "cloth", side="wrap", ends=False),
        box("collar", 8, 8, 5.5, 6.5, 2.5, "light_wood", side="ring"),
        box("blank_lower", 8, 8, 6.5, 11.5, 1.5, "bamboo"),
        box("node_1", 8, 8, 9, 10, 2, "bamboo_node", side="ring"),
        box("node_2", 8, 8, 11, 12, 2, "bamboo_node", side="ring"),
        box("blank_mid", 8, 8, 11.5, 15.5, 1, "bamboo"),
        box("node_3", 8, 8, 15, 16, 1.5, "bamboo_node", side="ring"),
        box("blank_top", 8, 8, 15.5, 20.5, 1, "bamboo", rot=bend(bend_o)),
        part("guide_1", [7.75, 8, 6.75], [8.25, 8.5, 7.25], "metal", "solid", "solid"),
        part("guide_2", [7.75, 13.5, 7], [8.25, 14, 7.5], "metal", "solid", "solid"),
        # Wooden spool reel on the front, its axis along x
        part("reel_foot", [7.5, 2, 5.5], [8.5, 3, 7], "light_wood"),
        part("reel_line", [7, 1.5, 3.5], [9, 3.5, 5.5], "line", "spool", "solid"),
        part("reel_plate_a", [6.5, 1.25, 3.25], [7, 3.75, 5.75], "light_wood", "solid", "disk",
             x_end=True),
        part("reel_plate_b", [9, 1.25, 3.25], [9.5, 3.75, 5.75], "light_wood", "solid", "disk",
             x_end=True),
        part("reel_knob", [9.5, 2, 4], [10.5, 3, 5], "dark_wood"),
    ] + hanging(ty, tz)


def harbor_standard():
    bend_o = [8, 15.5, 8]
    ty, tz = tip_point(bend_o, 5)
    return [
        box("butt_cap", 8, 8, -3, -1.5, 2.5, "rubber"),
        box("grip_lower", 8, 8, -1.5, 2, 2, "cork", side="cork"),
        box("reel_seat", 8, 8, 2, 4.5, 2, "metal", side="metal"),
        box("seat_ring_lo", 8, 8, 2.25, 2.75, 2.5, "gold", side="ring"),
        box("seat_ring_hi", 8, 8, 3.75, 4.25, 2.5, "gold", side="ring"),
        box("grip_upper", 8, 8, 4.5, 6.5, 2, "cork", side="cork"),
        box("winding_check", 8, 8, 6.5, 7, 2.5, "gold", side="ring"),
        box("blank_lower", 8, 8, 7, 12, 1.5, "navy"),
        box("wrap_1", 8, 8, 9, 9.5, 2, "gold", side="ring"),
        box("wrap_2", 8, 8, 11.75, 12.25, 2, "gold", side="ring"),
        box("blank_mid", 8, 8, 12, 15.5, 1, "navy"),
        box("wrap_3", 8, 8, 15.25, 15.75, 1.5, "gold", side="ring"),
        box("blank_top", 8, 8, 15.5, 20.5, 1, "navy", rot=bend(bend_o)),
        part("guide_1", [7.75, 9.5, 6.75], [8.25, 10, 7.25], "metal", "solid", "solid"),
        part("guide_2", [7.75, 13.5, 7], [8.25, 14, 7.5], "metal", "solid", "solid"),
        # Spinning reel on the front: stem, body, spool of line toward the tip, crank
        part("reel_stem", [7.5, 3, 5.5], [8.5, 3.5, 7], "metal", "metal"),
        part("reel_body", [6.5, 1.5, 3.5], [9.5, 4, 5.5], "metal", "metal", "disk"),
        part("reel_spool", [7, 4, 3.5], [9, 5.5, 5.5], "line", "spool", "disk"),
        part("reel_arm", [9.5, 2.5, 4], [10, 3, 5], "metal", "metal", "solid"),
        part("reel_knob", [10, 2, 4], [11, 3, 5], "rubber"),
    ] + hanging(ty, tz)


RODS = {"apprentice_bamboo": apprentice_bamboo, "harbor_standard": harbor_standard}


# ---------------------------------------------------------------- Layout (1 px per unit)

def px(n):
    return max(1, math.ceil(n - 1e-9))


def face_size(p, face):
    dx, dy, dz = (p["to"][i] - p["from"][i] for i in range(3))
    return {"north": (px(dx), px(dy)), "south": (px(dx), px(dy)), "east": (px(dz), px(dy)),
            "west": (px(dz), px(dy)), "up": (px(dx), px(dz)), "down": (px(dx), px(dz))}[face]


def layout(parts, width=32):
    items = []
    for i, p in enumerate(parts):
        for f in FACES:
            if f in ("up", "down") and not p["ends"]:
                continue
            w, h = face_size(p, f)
            items.append((h, w, i, f))
    items.sort(key=lambda t: (-t[0], -t[1], t[2]))
    x = y = shelf = 0
    rects = {}
    for h, w, i, f in items:
        if x + w > width:
            x, y, shelf = 0, y + shelf, 0
        rects[(i, f)] = (x, y, w, h)
        x += w
        shelf = max(shelf, h)
    height = 16
    while height < y + shelf:
        height *= 2
    return rects, width, height


# ---------------------------------------------------------------- Painting (by rule)

def tone_grain(u, v, w, h):
    """Wood grain: a fixed tone per column (light left, dark right) with short streaks."""
    base = {1: [2], 2: [3, 2], 3: [3, 2, 1]}.get(w, [3] + [2] * (w - 2) + [1])[min(u, w - 1)]
    if (v + 3 * u) % 5 == 0:
        return base - 1
    if (v + 2 * u) % 7 == 3:
        return base + 1
    return base


def tone_end(u, v, w, h, hub_dark=False):
    """End grain / disk: concentric squares."""
    ring = min(u, v, w - 1 - u, h - 1 - v)
    center = min((w - 1) / 2, (h - 1) / 2)
    if hub_dark and ring >= center - 0.01 and w >= 3:
        return 0
    return [1, 3, 2, 4][ring % 4]


def paint(img, p, face, rect):
    x0, y0, w, h = rect
    ramp = RAMPS[p["mat"]]
    end_faces = ("east", "west") if p["x_end"] else ("up", "down")
    side = face not in end_faces
    pat = p["side"] if side else p["end"]
    for v in range(h):
        for u in range(w):
            color, alpha = None, 255
            if pat == "grain":
                t = tone_grain(u, v, w, h)
            elif pat in ("endgrain", "disk"):
                t = tone_end(u, v, w, h, hub_dark=(pat == "disk"))
                if pat == "endgrain" and p["mat"] in ("wood", "light_wood"):
                    ramp = RAMPS["end"]
            elif pat == "ring":
                t = 4 if v == 0 else (1 if v == h - 1 and h > 1 else 3)
            elif pat == "wrap":
                # Cloth bands two pixels tall with a one pixel gap
                band = v % 3
                if band == 2:
                    alpha = 0
                t = 4 if band == 0 else 2
                if u in (0, w - 1):
                    t -= 1
            elif pat == "cork":
                band = v % 3
                t = 3 if band == 0 else (1 if band == 2 else 2)
                if u == w - 1:
                    t -= 1
            elif pat == "metal":
                t = 4 if v == 0 else (3 if u == 0 else 2)
            elif pat == "spool":
                # Wound line: alternating rows
                t = 3 if v % 2 == 0 else 2
            elif pat == "bobber":
                t = 3 if u == 0 else 2
                if v >= h // 2:
                    color = RAMPS["line"][t]
            elif pat == "bobber_end":
                t = 2
            else:  # solid
                t = 2 if side else 3
            t = max(0, min(4, t))
            if color is None:
                color = ramp[t]
            rgb = tuple(int(color[i:i + 2], 16) for i in (1, 3, 5))
            img[y0 + v][x0 + u] = rgb + (alpha,) if alpha else (0, 0, 0, 0)


def build(rod_id, out_dir):
    parts = RODS[rod_id]()
    for p in parts:
        size = [p["to"][i] - p["from"][i] for i in range(3)]
        thin_ok = p["name"] == "line" or p["name"].startswith("hook")
        assert thin_ok or all(abs(s * 2 - round(s * 2)) < 1e-9 for s in size), (p["name"], size)
    rects, tw, th = layout(parts)
    img = [[(0, 0, 0, 0)] * tw for _ in range(th)]
    out = []
    for i, p in enumerate(parts):
        faces = {}
        for f in FACES:
            r = rects.get((i, f))
            if r is None:
                faces[f] = None
                continue
            paint(img, p, f, r)
            faces[f] = [r[0], r[1], r[0] + r[2], r[1] + r[3]]
        out.append({"name": p["name"], "from": p["from"], "to": p["to"], "rotation": p["rot"],
                    "faces": faces})
    data = {"texture_size": [tw, th], "png": "data:image/png;base64,"
            + base64.b64encode(png_bytes(tw, th, img)).decode(), "cubes": out}
    with open(os.path.join(out_dir, rod_id + ".json"), "w") as fp:
        json.dump(data, fp)
    return len(out), tw, th


def png_bytes(w, h, pixels):
    raw = b"".join(b"\0" + b"".join(bytes(p) for p in row) for row in pixels)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


if __name__ == "__main__":
    out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.abspath(__file__))
    for rid in RODS:
        print(rid, build(rid, out_dir))
