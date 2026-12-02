"""Worn cosmetic item models: harbor:cosmetic/backpack/tackle and harbor:cosmetic/balloon/puffer.

Both are shown by an ItemDisplay (FIXED) placed by code, so display.fixed is the identity;
gui and ground get their own values. Same rules as cosmeticrigs.py (fish style): 0.5 grid sizes,
1 texture pixel per unit, cut-out planes for thin things, hue-shifted ramps with hand-laid
blotches, pure black only for eyes.

- backpack/tackle: centre (8, 8, 8); the north face (-Z) rests on the player's back, the
  outside faces +Z. Canvas bag 8 x 10 x 4 with an outer pocket and buckled leather straps, a
  rolled net tied on top, a landing net handle hung on the right (+X), a bobber on a string on
  the left (-X)
- balloon/puffer: centre (8, 8, 8), about 10 x 10 x 10; the face looks to -Z. A core box and three crossed
  boxes make a round puffed body, spines poke out, big black eyes, small fins and tail, the
  string knot at the bottom centre

Usage: python3 cosmeticitems.py <pack assets/harbor dir>...
"""
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
import cosmeticrigs as cr  # noqa: E402
from cosmeticrigs import blotch, box, plane, ramp, world, xplane, zplane  # noqa: E402

CANVAS = ramp((150, 128, 86))
POCKET = ramp((120, 100, 66))
LEATHER = ramp((112, 64, 38))
BRASS = ramp((196, 158, 70))
NET = ramp((196, 176, 128))
WOOD = ramp((128, 88, 50))
RED = ramp((206, 64, 48))
WHITE = ramp((232, 228, 216))
STRING = ramp((210, 200, 180))

PUFF = ramp((250, 204, 52))
PUFF_SPOT = ramp((236, 128, 40))
BELLY = (248, 236, 200)
BELLY_SHADE = (236, 206, 160)
SPINE = ramp((214, 118, 36))
FIN = ramp((246, 160, 64))
EYE = cr.EYE


# ---------------------------------------------------------------- Tackle backpack

def canvas(tones):
    def paint(e, face, u, v, w, h):
        a, b = world(e, face, u, v, w, h)
        ai, bi = math.floor(a), math.floor(b)
        # Stitched seam one pixel in from every edge, panels otherwise blotched
        if face not in ("up", "down") and (v == 0 or v == h - 1) and w > 2:
            return tones[0] if v == h - 1 else tones[2]
        if face not in ("up", "down") and u == w - 1 and h > 2 and w > 4:
            return tones[0]
        return tones[max(0, min(3, 1 + (1 if face == "up" else 0) + blotch(ai, bi)))]
    return paint


def strap(e, face, u, v, w, h):
    # Leather with a brass buckle on its lowest pixel row of the outside face
    if face == "south" and v == h - 1:
        return BRASS[2]
    return LEATHER[2 if face == "up" or u == 0 else 1]


def net_roll(e, face, u, v, w, h):
    if face in ("east", "west"):
        ring = min(u, v, w - 1 - u, h - 1 - v)
        return NET[2 if ring % 2 == 0 else 0]
    return NET[3 if (u + v) % 2 == 0 else 1]  # mesh knots


def tie(e, face, u, v, w, h):
    return LEATHER[2 if v == 0 else 1]


def wood(e, face, u, v, w, h):
    if face in ("up", "down"):
        return WOOD[2]
    a, b = world(e, face, u, v, w, h)
    if b < 4:  # cord-wrapped grip at the lower end
        return STRING[1 if math.floor(b) % 2 else 2]
    return WOOD[1 if (math.floor(b) // 3) % 2 else 2]


def hoop(e, face, z, y):
    # Landing net hoop above the handle: wooden rim, mesh inside, empty corners
    z0, z1, y0, y1 = e["from"][2], e["to"][2], e["from"][1], e["to"][1]
    cz, cy = (z0 + z1) / 2, (y0 + y1) / 2
    d = max(abs(z - cz) / ((z1 - z0) / 2), abs(y - cy) / ((y1 - y0) / 2))
    if abs(z - cz) > (z1 - z0) / 2 - 0.6 and abs(y - cy) > (y1 - y0) / 2 - 0.6:
        return None  # cut the corners round
    if d > 0.7:
        return WOOD[2]
    return NET[2] if (math.floor(z) + math.floor(y)) % 2 == 0 else None


def bobber(e, face, u, v, w, h):
    if face == "up":
        return RED[2]
    if face == "down":
        return WHITE[1]
    return RED[2] if v < h // 2 else WHITE[2]


def string(e, face, u, v, w, h):
    return STRING[2]


def backpack():
    return "backpack/tackle", [
        box("bag", [4, 3, 6], [12, 13, 10], canvas(CANVAS)),
        box("pocket", [5, 4, 10], [11, 8, 11], canvas(POCKET)),
        box("strap_l", [5.5, 8, 10], [6.5, 13, 10.5], strap),
        box("strap_r", [9.5, 8, 10], [10.5, 13, 10.5], strap),
        box("flap_l", [5.5, 13, 6], [6.5, 13.5, 10.5], strap),
        box("flap_r", [9.5, 13, 6], [10.5, 13.5, 10.5], strap),
        box("net_roll", [3, 13.5, 6.5], [13, 15.5, 9.5], net_roll),
        box("tie_l", [4.5, 13.25, 6.25], [5.5, 15.75, 9.75], tie),
        box("tie_r", [10.5, 13.25, 6.25], [11.5, 15.75, 9.75], tie),
        box("handle", [12, 1, 7.5], [13, 14, 8.5], wood),
        xplane("hoop", [12.5, 14, 5.5], [12.5, 18, 10.5], hoop),
        box("string", [3.25, 7, 7.75], [3.75, 10, 8.25], string),
        box("bobber", [2.5, 5, 7.5], [3.5, 7, 8.5], bobber),
    ], {
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
        "gui": {"rotation": [20, 150, 0], "translation": [0, -0.5, 0], "scale": [0.75] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.4] * 3},
    }


# ---------------------------------------------------------------- Puffer balloon

# Orange spots on the yellow back, laid by hand (pixel x, y on the side faces / x, z on top)
SPOTS = {(5, 10), (9, 11), (11, 8), (6, 6), (10, 5), (4, 8), (8, 7), (12, 11)}


def puff(e, face, u, v, w, h):
    a, b = world(e, face, u, v, w, h)
    ai, bi = math.floor(a), math.floor(b)
    if face == "down":
        return BELLY_SHADE if blotch(ai, bi) < 0 else BELLY
    if face in ("east", "west"):
        # Big eye: 2 x 2 black with a white catchlight, high and toward the front (-Z)
        if bi in (9, 10) and ai in (5, 6):
            return WHITE[3] if (ai, bi) == (5, 10) else EYE
    if face == "north":
        # Small round mouth in the middle low on the face
        if bi == 7 and ai in (7, 8):
            return SPINE[0]
    if face != "up" and bi < 7:
        return BELLY_SHADE if blotch(ai, bi) < 0 else BELLY
    if (ai, bi) in SPOTS:
        return PUFF_SPOT[2]
    return PUFF[max(0, min(3, 1 + (1 if face == "up" else 0) + blotch(ai, bi)))]


def spine(e, face, u, v, w, h):
    return SPINE[2 if face == "up" else 1]


def fin(e, face, a, b):
    return FIN[2 if face in ("north", "east", "up") else 1]


def tail(e, face, z, y):
    z0, z1 = e["from"][2], e["to"][2]
    s = (z - z0) / (z1 - z0)
    if abs(y - 8) > 1 + 1.6 * s:
        return None
    return FIN[3 if s > 0.66 else (2 if s > 0.33 else 1)]


def knot(e, face, u, v, w, h):
    return SPINE[0 if face == "down" else 1]


def balloon():
    parts = [
        box("core", [4, 4, 4], [12, 12, 12], puff),
        box("body_x", [3, 5, 5], [13, 11, 11], puff),
        box("body_y", [5, 3, 5], [11, 13, 11], puff),
        box("body_z", [5, 5, 3], [11, 11, 13], puff),
    ]
    # Spines: short stubs on the top and sides (hand-placed, one per spot)
    for i, (f, t) in enumerate([
        ([6, 13, 6], [6.5, 14, 6.5]), ([9.5, 13, 9], [10, 14, 9.5]), ([7.5, 13, 10.5], [8, 14, 11]),
        ([13, 9.5, 6], [14, 10, 6.5]), ([13, 6, 10], [14, 6.5, 10.5]),
        ([2, 9.5, 6], [3, 10, 6.5]), ([2, 6, 10], [3, 6.5, 10.5]),
        ([5.5, 10, 13], [6, 10.5, 14]), ([10, 6.5, 13], [10.5, 7, 14]),
    ]):
        parts.append(box(f"spine_{i}", f, t, spine))
    parts += [
        zplane("fin_r", [13, 6.5, 8], [14.5, 9, 8], fin),
        zplane("fin_l", [1.5, 6.5, 8], [3, 9, 8], fin),
        xplane("tail", [8, 5.5, 13], [8, 10.5, 15.5], tail),
        box("knot", [7.5, 2, 7.5], [8.5, 3, 8.5], knot),
        box("knot_end", [7.75, 1.5, 7.75], [8.25, 2, 8.25], knot),
    ]
    return "balloon/puffer", parts, {
        "fixed": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
        "gui": {"rotation": [20, 210, 0], "translation": [0, 0, 0], "scale": [0.8] * 3},
        "ground": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.4] * 3},
    }


# ---------------------------------------------------------------- Output

def compile_parts(item, parts, tex_w=64):
    """Texture atlas and model elements for the parts: (elements, tex_w, tex_h, rgba rows)."""
    pics = []
    for i, p in enumerate(parts):
        size = [p["to"][k] - p["from"][k] for k in range(3)]
        flat = p["kind"] != "box"
        assert all(abs(s * 2 - round(s * 2)) < 1e-9 and (s >= 0.5 or (flat and s == 0))
                   for s in size), (item, p["name"], size)
        for face in (cr.FACES if p["kind"] == "box" else cr.PLANE_FACES[p["kind"]]):
            pics.append(((i, face), cr.picture(p, face)))
    pics.sort(key=lambda t: (-len(t[1]), -len(t[1][0])))
    x = y = shelf = 0
    rects = {}
    for key, pic in pics:
        h, w = len(pic), len(pic[0])
        if x + w > tex_w:
            x, y, shelf = 0, y + shelf, 0
        rects[key] = (x, y, w, h, pic)
        x += w
        shelf = max(shelf, h)
    th = 16
    while th < y + shelf:
        th *= 2
    canvas_px = [[(0, 0, 0, 0)] * tex_w for _ in range(th)]
    for rx, ry, w, h, pic in rects.values():
        for j in range(h):
            for k in range(w):
                if pic[j][k] is not None:
                    canvas_px[ry + j][rx + k] = tuple(int(c) for c in pic[j][k][:3]) + (255,)
    els = []
    for i, p in enumerate(parts):
        faces = {}
        for face in cr.FACES:
            r = rects.get((i, face))
            if r:
                rx, ry, w, h, _ = r
                faces[face] = {"uv": [round(rx * 16 / tex_w, 4), round(ry * 16 / th, 4),
                                      round((rx + w) * 16 / tex_w, 4), round((ry + h) * 16 / th, 4)],
                               "texture": "#0"}
                if p.get("tint"):
                    faces[face]["tintindex"] = 0
        e = {"name": p["name"], "from": p["from"], "to": p["to"], "faces": faces}
        if p.get("rot"):
            e["rotation"] = p["rot"]
        els.append(e)
    return els, tex_w, th, canvas_px


def build(item, parts, display, packs, tex_w=64):
    els, tex_w, th, canvas_px = compile_parts(item, parts, tex_w)
    tex = "harbor:item/cosmetic/" + item
    model = {"texture_size": [tex_w, th], "textures": {"0": tex, "particle": tex},
             "elements": els, "display": display, "gui_light": "front"}
    png = cr.png_bytes(tex_w, th, canvas_px)
    for pack in packs:
        cr.put(pack, f"items/cosmetic/{item}.json", cr.select_item(item))
        cr.put(pack, f"models/item/cosmetic/{item}.json", model)
        path = os.path.join(pack, "textures", "item", "cosmetic", item + ".png")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as fp:
            fp.write(png)
    return len(els), (tex_w, th)


if __name__ == "__main__":
    for make in (backpack, balloon):
        item, parts, display = make()
        print(item, build(item, parts, display, sys.argv[1:]))
