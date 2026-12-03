"""Outfit cosmetics (Harbor-Shop category outfit): resource pack assets.

- raincoat: equipment asset harbor:raincoat (humanoid armor layer, 64x32, body + arms of the
  legacy armor UV layout). Yellow hue-shifted ramp, a placket with three dark toggles, collar
  flaps, two pockets, darker hems and cuffs; patterns laid by hand, no noise. Dyeable (cosmetics.yml
  dyeable: true): the coat is a grey layer marked "dyeable" whose undyed color is the yellow
  (raincoat.png), and the toggles sit on a second, undyed layer (raincoat_overlay.png), the way
  vanilla leather armor is split.
- frost_coat (boss loot, white sturgeon): equipment harbor:frost_coat, not dyeable. Ice-white coat,
  a fur trim (collar, hem, cuffs) of alternating tufts, silver-blue clasps down the front, a
  sturgeon scute row (diamonds every 3 columns) across the back.
- hangyeol_coat (story reward, chapter 5): equipment harbor:hangyeol_coat, not dyeable. The old
  lighthouse keeper's brown leather coat with a cream sheepskin collar and cuffs, brass buttons,
  a darker square patch on the front and both elbows, a worn lighter stripe across the shoulders.
- starter_hat: item model harbor:cosmetic/outfit/starter_hat (worn in the head slot, drawn on the
  head). A beige bucket hat: brim box + crown box, navy band, stitched rings on top.

Usage: python3 outfitgen.py <pack_assets_harbor_dir> [...more dirs]
"""
import json
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, os.path.join(HERE, "..", "fish"))
import png_util  # noqa: E402


def hexc(h):
    return tuple(int(h[i:i + 2], 16) for i in (1, 3, 5)) + (255,)


# ---------------------------------------------------------------- Raincoat (armor layer)

Y = {"hi": hexc("#ffe98f"), "light": hexc("#ffd75a"), "base": hexc("#f2b82e"),
     "shade": hexc("#d6951c"), "dark": hexc("#a8661a")}
TOGGLE, TOGGLE_HI = hexc("#5e3a12"), hexc("#8c5a24")


def raincoat():
    w, h = 64, 32
    px = [[(0, 0, 0, 0)] * w for _ in range(h)]

    def fill(x0, y0, x1, y1, c):
        for y in range(y0, y1):
            for x in range(x0, x1):
                px[y][x] = c

    # Body: top (20,16) 8x4, bottom (28,16) 8x4, right (16,20) 4x12, front (20,20) 8x12,
    # left (28,20) 4x12, back (32,20) 8x12
    fill(20, 16, 28, 20, Y["light"])
    fill(28, 16, 36, 20, Y["shade"])
    fill(16, 20, 40, 32, Y["base"])
    fill(16, 31, 40, 32, Y["shade"])                       # hem all around
    for x in range(16, 40):                               # shoulder line
        px[20][x] = Y["light"]
    # Front: collar flaps, placket, toggles, pockets
    for x in (20, 21, 26, 27):
        px[20][x] = Y["hi"]
    for x in (22, 25):
        px[20][x] = Y["shade"]
    for x in (23, 24):
        px[20][x] = Y["dark"]
    for y in range(21, 31):
        px[y][23] = Y["shade"]
    for y in (22, 25, 28):
        px[y][23], px[y][24] = TOGGLE, TOGGLE_HI
    for x0 in (20, 26):
        px[28][x0], px[28][x0 + 1] = Y["dark"], Y["dark"]  # pocket flaps
        px[29][x0], px[29][x0 + 1] = Y["shade"], Y["shade"]
    # Back: yoke and center pleat
    fill(32, 21, 40, 22, Y["light"])
    for y in range(23, 31):
        px[y][35] = Y["shade"]
        px[y][36] = Y["shade"]
    # Sides: a lighter seam stripe
    for y in range(21, 31):
        px[y][17] = Y["light"]
        px[y][30] = Y["light"]
    # Arm: top (44,16) 4x4, bottom (48,16) 4x4, sides (40..56, 20..32)
    fill(44, 16, 48, 20, Y["light"])
    fill(48, 16, 52, 20, Y["shade"])
    fill(40, 20, 56, 32, Y["base"])
    for x in range(40, 56):
        px[20][x] = Y["light"]
        px[29][x] = Y["dark"]                              # cuff seam
        px[30][x] = Y["shade"]
        px[31][x] = Y["shade"]
    for y in range(21, 29):                                # sleeve seam on the inner side
        px[y][50] = Y["shade"]
    return w, h, px


# ---------------------------------------------------------------- Fur coats (armor layer)

FROST = {"hi": hexc("#f6fbff"), "light": hexc("#e4eef6"), "base": hexc("#cfdeea"),
         "shade": hexc("#a9bfd2"), "dark": hexc("#7f9ab2")}
FROST_FUR = {"hi": hexc("#ffffff"), "base": hexc("#e8eef2"), "shade": hexc("#c4d0da")}
FROST_CLASP, FROST_CLASP_HI = hexc("#4f6f8f"), hexc("#86a8c8")

KEEPER = {"hi": hexc("#a8754a"), "light": hexc("#8f603a"), "base": hexc("#76492b"),
          "shade": hexc("#5c3820"), "dark": hexc("#432716")}
KEEPER_FUR = {"hi": hexc("#f2e6cc"), "base": hexc("#dccaa4"), "shade": hexc("#bba680")}
KEEPER_BUTTON, KEEPER_BUTTON_HI = hexc("#9a7428"), hexc("#d8b450")


def fur_coat(c, fur, clasp, clasp_hi, back_pattern, patch):
    """A heavy coat on the legacy armor layout (body + arms, like raincoat): fur collar, hem and
    cuffs of alternating tufts, clasps down the placket, a back pattern by rule."""
    w, h = 64, 32
    px = [[(0, 0, 0, 0)] * w for _ in range(h)]

    def fill(x0, y0, x1, y1, col):
        for y in range(y0, y1):
            for x in range(x0, x1):
                px[y][x] = col

    def tufts(x0, x1, y, phase=0):
        for x in range(x0, x1):
            px[y][x] = fur["hi"] if (x + phase) % 2 == 0 else fur["base"]

    # Body top/bottom and sides
    fill(20, 16, 28, 20, fur["base"])                     # shoulders seen from above: fur collar
    fill(28, 16, 36, 20, c["shade"])
    fill(16, 20, 40, 32, c["base"])
    for x in range(16, 40):
        px[20][x] = fur["hi"] if x % 2 == 0 else fur["base"]     # collar row all around
        px[21][x] = fur["shade"] if x % 2 == 0 else c["light"]   # collar fringe
    tufts(16, 40, 30, 1)                                  # hem fur
    tufts(16, 40, 31, 0)
    # Front (20..28): placket and clasps
    for y in range(22, 30):
        px[y][23] = c["shade"]
        px[y][24] = c["light"]
    for y in (23, 26):
        px[y][23], px[y][24] = clasp, clasp_hi
    # Sides: seam
    for y in range(22, 30):
        px[y][17] = c["light"]
        px[y][30] = c["light"]
    # Back (32..40)
    back_pattern(px)
    if patch:
        patch(px)
    # Arms: top, bottom, sides; fur cuffs on the last two rows
    fill(44, 16, 48, 20, fur["base"])
    fill(48, 16, 52, 20, c["shade"])
    fill(40, 20, 56, 32, c["base"])
    for x in range(40, 56):
        px[20][x] = c["light"]
        px[29][x] = c["dark"]
    tufts(40, 56, 30, 1)
    tufts(40, 56, 31, 0)
    for y in range(21, 29):
        px[y][50] = c["shade"]
    return w, h, px


def frost_back(px):
    # Sturgeon scutes: a row of diamonds every 3 columns across the back at rows 24..26
    c = FROST
    for x in range(32, 40):
        px[22][x] = c["light"]
    for i, x in enumerate(range(33, 40, 3)):
        px[24][x] = c["dark"]
        px[25][x - 1], px[25][x], px[25][x + 1] = c["shade"], c["hi"], c["shade"]
        px[26][x] = c["dark"]


def keeper_back(px):
    # Worn lighter stripe across the shoulders, a center seam
    c = KEEPER
    for x in range(32, 40):
        px[22][x] = c["hi"]
        px[23][x] = c["light"]
    for y in range(24, 30):
        px[y][35] = c["shade"]


def keeper_patch(px):
    # Darker square patch on the front left (4x3) with lighter stitches on its corners, and on
    # each elbow (outer arm face) a 2x2 patch
    c = KEEPER
    for y in range(26, 29):
        for x in range(20, 23):
            px[y][x] = c["dark"]
    for y, x in ((26, 20), (26, 22), (28, 20), (28, 22)):
        px[y][x] = c["hi"]
    for y in range(24, 26):
        for x in (40, 41):
            px[y][x] = c["dark"]
    # Brass buttons instead of clasps
    for y in (23, 26):
        px[y][23], px[y][24] = KEEPER_BUTTON, KEEPER_BUTTON_HI


def frost_coat():
    return fur_coat(FROST, FROST_FUR, FROST_CLASP, FROST_CLASP_HI, frost_back, None)


def hangyeol_coat():
    return fur_coat(KEEPER, KEEPER_FUR, KEEPER_BUTTON, KEEPER_BUTTON_HI, keeper_back,
                    keeper_patch)


# ---------------------------------------------------------------- Bucket hat (item model)

HAT = {"hi": hexc("#efe2bb"), "light": hexc("#e2d1a0"), "base": hexc("#cdb782"),
       "shade": hexc("#a99063"), "dark": hexc("#7e6a48")}
BAND, BAND_LIGHT = hexc("#2c3e6e"), hexc("#41598f")

HAT_PARTS = [
    # name, from, to
    ("brim", [-1.0, 13.0, -1.0], [17.0, 14.0, 17.0]),
    ("crown", [1.5, 13.5, 1.5], [14.5, 17.5, 14.5]),
    ("top", [3.0, 17.5, 3.0], [13.0, 19.0, 13.0]),
]
FACES = ["north", "east", "south", "west", "up", "down"]


def hat_paint(name, face, u, v, w, h):
    if name == "brim":
        if face == "down":
            ring = min(u, v, w - 1 - u, h - 1 - v)
            return HAT["shade"] if ring > 0 else HAT["dark"]
        if face == "up":
            ring = min(u, v, w - 1 - u, h - 1 - v)
            return HAT["hi"] if ring == 0 else (HAT["light"] if ring == 1 else HAT["base"])
        return HAT["light"]                               # 1px edge of the brim
    if name == "top":
        if face == "up":
            ring = min(u, v, w - 1 - u, h - 1 - v)
            return HAT["shade"] if ring == 3 else (HAT["hi"] if ring == 0 else HAT["light"])
        if face == "down":
            return HAT["shade"]
        return HAT["light"] if v == 0 else HAT["base"]
    # crown
    if face == "up":
        return HAT["base"]
    if face == "down":
        return HAT["shade"]
    # sides: band right above the brim, base above it, stitched top row
    if v >= h - 2:
        return BAND_LIGHT if v == h - 2 else BAND
    if v == 0:
        return HAT["light"]
    return HAT["shade"] if v == 1 and u % 2 == 0 else HAT["base"]


def face_size(f, t, face):
    dx, dy, dz = (t[i] - f[i] for i in range(3))
    import math
    a, b = {"north": (dx, dy), "south": (dx, dy), "east": (dz, dy), "west": (dz, dy),
            "up": (dx, dz), "down": (dx, dz)}[face]
    return max(1, math.ceil(a)), max(1, math.ceil(b))


def hat():
    size = 64
    canvas = [[(0, 0, 0, 0)] * size for _ in range(size)]
    pics = []
    for name, f, t in HAT_PARTS:
        for face in FACES:
            w, h = face_size(f, t, face)
            pics.append((name, face, w, h))
    pics.sort(key=lambda p: (-p[3], -p[2]))
    x = y = shelf = 0
    rects = {}
    for name, face, w, h in pics:
        if x + w > size:
            x, y, shelf = 0, y + shelf, 0
        rects[(name, face)] = (x, y, w, h)
        for j in range(h):
            for i in range(w):
                canvas[y + j][x + i] = hat_paint(name, face, i, j, w, h)
        x += w
        shelf = max(shelf, h)
    assert y + shelf <= size
    elements = []
    for name, f, t in HAT_PARTS:
        faces = {}
        for face in FACES:
            rx, ry, w, h = rects[(name, face)]
            faces[face] = {"uv": [rx * 16 / size, ry * 16 / size, (rx + w) * 16 / size,
                                  (ry + h) * 16 / size], "texture": "#0"}
        elements.append({"name": name, "from": f, "to": t, "faces": faces})
    model = {
        "texture_size": [size, size],
        "textures": {"0": "harbor:item/cosmetic/outfit/starter_hat",
                     "particle": "harbor:item/cosmetic/outfit/starter_hat"},
        "elements": elements,
        "display": {
            "head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]},
            "gui": {"rotation": [30, 225, 0], "translation": [0, -6, 0], "scale": [0.6, 0.6, 0.6]},
            "ground": {"translation": [0, -4, 0], "scale": [0.4, 0.4, 0.4]},
            "fixed": {"translation": [0, -6, 0], "scale": [0.6, 0.6, 0.6]},
            "thirdperson_righthand": {"rotation": [75, 45, 0], "translation": [0, -2, -2],
                                      "scale": [0.375, 0.375, 0.375]},
            "firstperson_righthand": {"rotation": [0, 45, 0], "translation": [0, -2, 0],
                                      "scale": [0.4, 0.4, 0.4]},
        },
    }
    return model, canvas


# Undyed color of the dyeable raincoat layer: the grey ramp times this gives back the yellow
UNDYED = Y["light"]


def lum(c):
    return 0.299 * c[0] + 0.587 * c[1] + 0.114 * c[2]


def split_dyeable(px, keep):
    """Grey dyeable layer (brightness relative to UNDYED) and an overlay of the colors in keep."""
    base = [[(0, 0, 0, 0)] * len(row) for row in px]
    over = [[(0, 0, 0, 0)] * len(row) for row in px]
    for y, row in enumerate(px):
        for x, c in enumerate(row):
            if c[3] == 0:
                continue
            if c in keep:
                over[y][x] = c
                continue
            g = max(0, min(255, round(255 * lum(c) / lum(UNDYED))))
            base[y][x] = (g, g, g, 255)
    return base, over


def write(dest):
    w, h, px = raincoat()
    base, over = split_dyeable(px, {TOGGLE, TOGGLE_HI})
    undyed = (UNDYED[0] << 16) | (UNDYED[1] << 8) | UNDYED[2]
    os.makedirs(os.path.join(dest, "equipment"), exist_ok=True)
    json.dump({"layers": {"humanoid": [
        {"texture": "harbor:raincoat", "dyeable": {"color_when_undyed": undyed}},
        {"texture": "harbor:raincoat_overlay"}]}},
        open(os.path.join(dest, "equipment", "raincoat.json"), "w"), indent=2)
    tdir = os.path.join(dest, "textures", "entity", "equipment", "humanoid")
    os.makedirs(tdir, exist_ok=True)
    png_util.write(os.path.join(tdir, "raincoat.png"), w, h, base)
    png_util.write(os.path.join(tdir, "raincoat_overlay.png"), w, h, over)
    for name, coat in (("frost_coat", frost_coat), ("hangyeol_coat", hangyeol_coat)):
        cw, ch, cpx = coat()
        json.dump({"layers": {"humanoid": [{"texture": "harbor:" + name}]}},
                  open(os.path.join(dest, "equipment", name + ".json"), "w"), indent=2)
        png_util.write(os.path.join(tdir, name + ".png"), cw, ch, cpx)

    model, canvas = hat()
    for sub in ("items/cosmetic/outfit", "models/item/cosmetic/outfit",
                "textures/item/cosmetic/outfit"):
        os.makedirs(os.path.join(dest, sub), exist_ok=True)
    # GUI slots show the flat icon (models-src/cosmetic/cosmeticicons.py), the head the 3D hat
    base = "harbor:item/cosmetic/outfit/starter_hat"
    json.dump({"model": {"type": "minecraft:select", "property": "minecraft:display_context",
                         "cases": [{"when": "gui",
                                    "model": {"type": "minecraft:model", "model": base + "_icon"}}],
                         "fallback": {"type": "minecraft:model", "model": base}}},
              open(os.path.join(dest, "items/cosmetic/outfit/starter_hat.json"), "w"), indent=2)
    json.dump(model, open(os.path.join(dest, "models/item/cosmetic/outfit/starter_hat.json"), "w"),
              indent=1)
    png_util.write(os.path.join(dest, "textures/item/cosmetic/outfit/starter_hat.png"), 64, 64, canvas)


if __name__ == "__main__":
    for d in sys.argv[1:]:
        write(d)
        print("wrote", d)
