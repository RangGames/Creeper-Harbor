"""Fishing rod models for Creeper Harbor: parts, UV layout and a pixel texture in the
Whimscape palette (2 px per model unit, so a 0.5 unit part is exactly one pixel).

Usage: python3 rodgen.py <out_dir>
Writes <id>.json per rod: {"texture_size": [w, h], "png": "data:image/png;base64,...",
"cubes": [{name, from, to, rotated, faces: {dir: [u1, v1, u2, v2]}}]}. Blockbench builds the
cubes from it (rotated parts turn -45 degrees around Z at (8, 8, 8): the rod lies from bottom
left to top right like the vanilla sprite, so the vanilla handheld_rod display fits).

Part sizes are multiples of 0.5 units; only the line and the hook are thinner (0.25).
"""
import base64
import json
import os
import random
import struct
import sys
import zlib

PX = 2  # texture pixels per model unit

# Ramps from the Whimscape pack: 0 outline, 1 dark, 2 mid, 3 light, 4 highlight
RAMPS = {
    "bamboo": ["#4e671d", "#647b14", "#7f8f24", "#9eab38", "#bfb85f"],
    "bamboo_node": ["#765d2b", "#997739", "#b09441", "#c7b558", "#e1d06a"],
    "twine": ["#493a3b", "#72625e", "#9e7e73", "#ccbdad", "#ede1cf"],
    "spruce": ["#34191c", "#552f27", "#663b2a", "#77482a", "#96683a"],
    "reel_wood": ["#341512", "#4c2424", "#8a4e34", "#a86a38", "#d79256"],
    "cork": ["#956455", "#b48666", "#c7a06f", "#d6b576", "#e0cb88"],
    "gold": ["#82432c", "#ba7839", "#d19944", "#f7cb58", "#ffff80"],
    "iron": ["#332b34", "#4b4d53", "#5f6770", "#849599", "#9bcdd4"],
    "navy": ["#202a6b", "#293a85", "#224f97", "#1a67b5", "#1d83ba"],
    "rubber": ["#131014", "#1d181f", "#271f27", "#2f2831", "#493a3b"],
    "red": ["#6e1622", "#a3101d", "#d93316", "#f86e19", "#f86e19"],
    "white": ["#9bcdd4", "#c2c7c7", "#dadad2", "#edede9", "#ffffff"],
    "line": ["#9e7e73", "#ccbdad", "#ede1cf", "#ede1cf", "#ffffff"],
}

# Base tone per face. Rotated parts: local -x faces the upper left (the light), +x the lower
# right, +y the upper right, +z the viewer (the sprite side).
FACE_TONE = {"west": 3, "up": 3, "south": 2, "north": 2, "down": 1, "east": 1}


def hexrgb(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


def cube(name, frm, to, mat, rotated=True, pattern="plain"):
    return {"name": name, "from": frm, "to": to, "mat": mat, "rotated": rotated,
            "pattern": pattern}


def centered(name, y0, y1, width, mat, pattern="plain", cx=8.0, cz=8.0, depth=None):
    d = width if depth is None else depth
    return cube(name, [cx - width / 2, y0, cz - d / 2], [cx + width / 2, y1, cz + d / 2], mat,
                True, pattern)


def hanging(tip_y, line_bottom, bob_y):
    """Line, bobber and hook hanging straight down from the rod tip (world aligned)."""
    off = (tip_y - 8) * 0.70710678
    tx = 8 + off
    ty = 8 + off
    lx = round(tx * 4) / 4  # line on the 0.25 grid
    return [
        cube("line", [lx - 0.125, line_bottom, 7.875], [lx + 0.125, ty, 8.125], "line", False),
        cube("bobber", [lx - 0.5, bob_y, 7.5], [lx + 0.5, bob_y + 2, 8.5], "red", False,
             "bobber"),
        cube("bobber_cap", [lx - 0.25, bob_y + 2, 7.75], [lx + 0.25, bob_y + 2.5, 8.25], "red",
             False),
        cube("hook_shank", [lx - 0.125, line_bottom - 1.5, 7.875], [lx + 0.125, line_bottom,
                                                                     8.125], "iron", False),
        cube("hook_bend", [lx - 1.125, line_bottom - 1.75, 7.875],
             [lx + 0.125, line_bottom - 1.5, 8.125], "iron", False),
        cube("hook_point", [lx - 1.125, line_bottom - 1.5, 7.875],
             [lx - 0.875, line_bottom - 0.75, 8.125], "iron", False),
    ]


def apprentice_bamboo():
    parts = [
        centered("butt_cap", -2.5, -1.5, 2, "spruce", "end"),
        centered("grip_twine", -1.5, 4.5, 1.5, "twine", "wrap"),
        centered("grip_collar", 4.5, 5, 2, "spruce", "band"),
        centered("blank_lower", 5, 11, 1, "bamboo", "streak"),
        centered("blank_upper", 11, 16.5, 1, "bamboo", "streak"),
        centered("tip", 16.5, 20, 0.5, "bamboo", "streak"),
        centered("node_1", 7.5, 8, 1.5, "bamboo_node", "band"),
        centered("node_2", 10.25, 10.75, 1.5, "bamboo_node", "band"),
        centered("node_3", 13.5, 14, 1.5, "bamboo_node", "band"),
        centered("node_4", 16.75, 17.25, 1, "bamboo_node", "band"),
        # Wooden spool reel under the rod (local +x), its axis along z
        cube("reel_foot", [8.75, 1.5, 7.75], [9.75, 2.5, 8.25], "spruce"),
        cube("reel_spool", [9.5, 0.75, 7.25], [12, 3.25, 8.75], "reel_wood", True, "disk"),
        cube("reel_knob", [11, 1.75, 8.75], [11.5, 2.25, 9.75], "spruce"),
        cube("guide_1", [8.5, 9, 7.75], [9.5, 9.5, 8.25], "iron"),
        cube("guide_2", [8.5, 13, 7.75], [9, 13.5, 8.25], "iron"),
        cube("guide_tip", [8.25, 18, 7.75], [8.75, 18.5, 8.25], "iron"),
    ]
    return parts + hanging(20, 10, 12)


def harbor_standard():
    parts = [
        centered("butt_cap", -3, -2, 2, "rubber", "end"),
        centered("grip_cork_lower", -2, 1.5, 1.5, "cork", "cork"),
        centered("reel_seat", 1.5, 4, 1.5, "iron", "plain"),
        centered("seat_ring_lo", 1.75, 2.25, 2, "gold", "band"),
        centered("seat_ring_hi", 3.25, 3.75, 2, "gold", "band"),
        centered("grip_cork_upper", 4, 6, 1.5, "cork", "cork"),
        centered("winding_check", 6, 6.5, 1.5, "gold", "band"),
        centered("blank_lower", 6.5, 12.5, 1, "navy", "gloss"),
        centered("ferrule", 12.25, 12.75, 1.5, "gold", "band"),
        centered("blank_upper", 12.5, 17, 1, "navy", "gloss"),
        centered("tip", 17, 20.5, 0.5, "navy", "gloss"),
        centered("wrap_1", 9, 9.5, 1.5, "gold", "band"),
        centered("wrap_2", 14, 14.5, 1.5, "gold", "band"),
        centered("wrap_3", 17.25, 17.75, 1, "gold", "band"),
        cube("guide_1", [8.5, 9.25, 7.75], [9.5, 9.75, 8.25], "iron"),
        cube("guide_2", [8.5, 14.25, 7.75], [9.5, 14.75, 8.25], "iron"),
        cube("guide_3", [8.25, 17.5, 7.75], [8.75, 18, 8.25], "iron"),
        centered("tip_top", 20.25, 20.75, 1, "iron", "band"),
        # Spinning reel under the rod
        cube("reel_stem", [8.75, 2.5, 7.75], [10.25, 3, 8.25], "iron"),
        cube("reel_body", [10, 1.75, 7.25], [12, 3.75, 8.75], "iron", True, "plain"),
        cube("reel_spool", [10.25, 3.75, 7.25], [11.75, 5.25, 8.75], "white", True, "plain"),
        cube("spool_line", [10, 4.25, 7], [12, 4.75, 9], "line", True, "band"),
        cube("reel_arm", [10.75, 2.5, 8.75], [11.25, 3, 9.75], "iron"),
        cube("reel_knob", [10.5, 2.25, 9.75], [11.5, 3.25, 10.25], "rubber"),
    ]
    return parts + hanging(20.75, 10.5, 12.5)


RODS = {"apprentice_bamboo": apprentice_bamboo, "harbor_standard": harbor_standard}


# ---------------------------------------------------------------- UV layout

def face_dims(c, face):
    dx, dy, dz = (round((c["to"][i] - c["from"][i]) * PX) for i in range(3))
    dx, dy, dz = max(dx, 1), max(dy, 1), max(dz, 1)
    return {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]


def layout(cubes, width=64):
    items = []
    for ci, c in enumerate(cubes):
        for f in ("north", "south", "east", "west", "up", "down"):
            w, h = face_dims(c, f)
            items.append((h, w, ci, f))
    items.sort(key=lambda t: (-t[0], -t[1]))
    x = y = shelf = 0
    rects = {}
    for h, w, ci, f in items:
        if x + w > width:
            x = 0
            y += shelf
            shelf = 0
        rects[(ci, f)] = (x, y, w, h)
        x += w
        shelf = max(shelf, h)
    height = 16
    while height < y + shelf:
        height *= 2
    return rects, width, height


# ---------------------------------------------------------------- Painting

def paint_face(img, c, face, rect, rnd):
    x0, y0, w, h = rect
    ramp = RAMPS[c["mat"]]
    base = FACE_TONE[face]
    pat = c["pattern"]
    side = face in ("north", "south", "east", "west")
    for v in range(h):
        for u in range(w):
            t = base
            if side and w >= 2:
                # Cylinder shading across the face: light toward local -x, dark toward +x
                light_first = face in ("south", "west")
                edge_lo, edge_hi = (u == 0), (u == w - 1)
                if face in ("south", "north"):
                    if (edge_lo and light_first) or (edge_hi and not light_first):
                        t += 1
                    if (edge_hi and light_first) or (edge_lo and not light_first):
                        t -= 1
            if pat == "wrap" and side and v % 2 == 1:
                t -= 1
            elif pat == "streak" and side:
                if rnd.random() < 0.18:
                    t += 1 if rnd.random() < 0.5 else -1
            elif pat == "cork":
                # Stacked cork rings: a light top row, the body, a dark seam every third row
                if side:
                    ring = v % 3
                    t += 1 if ring == 0 else (-1 if ring == 2 else 0)
                elif u in (0, w - 1) or v in (0, h - 1):
                    t -= 1
            elif pat == "speckle":
                if rnd.random() < 0.22:
                    t -= 2
                elif rnd.random() < 0.1:
                    t += 1
            elif pat == "band" and side:
                if h >= 2:
                    t += 1 if v == 0 else (-1 if v == h - 1 else 0)
            elif pat == "gloss" and side and face in ("south", "north"):
                if u == (0 if face == "south" else w - 1):
                    t += 1
            elif pat == "end" and not side:
                if u in (0, w - 1) or v in (0, h - 1):
                    t -= 1
            elif pat == "bobber" and side:
                pass
            t = max(0, min(4, t))
            color = ramp[t]
            if pat == "bobber" and side and v >= h // 2:
                color = RAMPS["white"][max(0, min(4, t))]
            if pat == "disk" and face in ("south", "north"):
                color = disk_pixel(u, v, w, h, ramp)
            img[y0 + v][x0 + u] = hexrgb(color)


def disk_pixel(u, v, w, h, ramp):
    """Round reel face like the Whimscape fishing rod sprite: dark corners, warm ring, dark hub."""
    corner = (u in (0, w - 1)) and (v in (0, h - 1))
    if corner:
        return ramp[0]
    cx, cy = (w - 1) / 2, (h - 1) / 2
    if abs(u - cx) <= 0.5 and abs(v - cy) <= 0.5:
        return ramp[1]
    if u == 0 or v == 0:
        return ramp[4] if (u + v) <= 2 else ramp[3]
    if u == w - 1 or v == h - 1:
        return ramp[2]
    return ramp[3]


def build(rod_id, out_dir):
    cubes = RODS[rod_id]()
    for c in cubes:
        size = [c["to"][i] - c["from"][i] for i in range(3)]
        if c["name"] not in ("line",) and not c["name"].startswith("hook"):
            assert all(abs(s * 2 - round(s * 2)) < 1e-9 for s in size), (c["name"], size)
    rects, tw, th = layout(cubes)
    img = [[(0, 0, 0, 0)] * tw for _ in range(th)]
    rnd = random.Random(rod_id)
    out = []
    for ci, c in enumerate(cubes):
        faces = {}
        for f in ("north", "south", "east", "west", "up", "down"):
            r = rects[(ci, f)]
            paint_face(img, c, f, r, rnd)
            faces[f] = [r[0], r[1], r[0] + r[2], r[1] + r[3]]
        out.append({"name": c["name"], "from": c["from"], "to": c["to"],
                    "rotated": c["rotated"], "faces": faces})
    data = {"texture_size": [tw, th], "png": "data:image/png;base64," +
            base64.b64encode(png_bytes(tw, th, img)).decode(), "cubes": out}
    with open(os.path.join(out_dir, rod_id + ".json"), "w") as fp:
        json.dump(data, fp)
    return len(out), tw, th


def png_bytes(w, h, px):
    raw = b"".join(b"\0" + b"".join(bytes(p) for p in row) for row in px)

    def chunk(t, d):
        return struct.pack(">I", len(d)) + t + d + struct.pack(">I", zlib.crc32(t + d) & 0xFFFFFFFF)

    return (b"\x89PNG\r\n\x1a\n" + chunk(b"IHDR", struct.pack(">IIBBBBB", w, h, 8, 6, 0, 0, 0))
            + chunk(b"IDAT", zlib.compress(raw, 9)) + chunk(b"IEND", b""))


if __name__ == "__main__":
    out_dir = sys.argv[1] if len(sys.argv) > 1 else os.path.dirname(os.path.abspath(__file__))
    for rid in RODS:
        print(rid, build(rid, out_dir))
