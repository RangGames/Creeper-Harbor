"""Flat GUI icons for the worn cosmetics (shop menus, inventory), drawn from their 3D models.

Every item definition harbor:cosmetic/<item> selects on display_context: "gui" shows
models/item/cosmetic/<item>_icon (parent minecraft:item/generated, a 32x32 icon), every other
context (head, hands, fixed ItemDisplays, ground) keeps the 3D model (cosmeticrigs.select_item).

The icon is the 3D model rasterized in a three-quarter front view (the front -Z face, the
model's right side and the top), orthographic, one face shade per direction like the game's
item lighting, then a one pixel outline in a deep shade of the colour it borders (no black:
black is for eyes only). Raincoat has no 3D item model (it is an equipment layer), so a small
coat is built from boxes here just for its icon; its item uses the icon everywhere.

Run after the model generators (cosmeticitems.py, cosmeticwear.py, ../outfit/outfitgen.py):
Usage: python3 cosmeticicons.py <pack assets/harbor dir>... [--preview <png>]
The first pack dir is read for the 3D models.
"""
import colorsys
import json
import math
import os
import sys

HERE = os.path.dirname(os.path.abspath(__file__))
sys.path.insert(0, HERE)
sys.path.insert(0, os.path.join(HERE, "..", "fish"))
import cosmeticitems as ci  # noqa: E402
import cosmeticrigs as cr  # noqa: E402
import png_util  # noqa: E402
from cosmeticrigs import box, ramp  # noqa: E402

SIZE = 32
YAW, PITCH = 30.0, -28.0
# Per item view (yaw, pitch, roll): backpacks show their outside (+Z) instead of the face that
# rests on the back; the umbrella lies on the icon diagonal like a vanilla tool
VIEWS = {"backpack/tackle": (210.0, -28.0, 0.0), "backpack/turtle_shell": (210.0, -28.0, 0.0),
         "handheld/umbrella": (30.0, -20.0, -40.0)}
CAM = [YAW, PITCH, 0.0]
# Undyed colour of the tinted faces of the item being drawn (cosmeticrigs.DYE_TINTS)
TINT = [None]
SHADE = {"up": 1.0, "north": 0.86, "south": 0.86, "east": 0.7, "west": 0.7, "down": 0.55}

ITEMS = ["hat/captain", "hat/straw", "outfit/starter_hat", "handheld/lantern",
         "handheld/umbrella", "backpack/tackle", "backpack/turtle_shell", "balloon/puffer",
         "balloon/jellyfish"]


# ---------------------------------------------------------------- Raincoat (icon only)

COAT = ramp((242, 184, 46))
TOGGLE = ramp((112, 70, 24))


def coat(e, face, u, v, w, h):
    name = e["name"]
    if face == "up":
        return COAT[3]
    if face == "down":
        return COAT[0]
    if name == "body" and face == "north":
        cu = (w - 1) / 2
        if abs(u - cu) < 0.6 and v in (2, 5, 8):
            return TOGGLE[1]  # toggles down the placket
        if abs(u - cu) < 0.6:
            return COAT[1]
        if v == 8 and (u in (1, 2) or u in (w - 3, w - 2)):
            return COAT[0]  # pocket flaps
    if v == h - 1:
        return COAT[0]  # hem and cuffs
    if name.startswith("arm"):
        return COAT[1 if v == 0 else 0] if face != "north" else COAT[1]  # sleeves a step darker
    return COAT[2 if v == 0 else 1]


def raincoat_parts():
    return [
        box("body", [4, 2, 6], [12, 13, 10], coat),
        box("arm_r", [12, 3, 6.5], [14.5, 13, 9.5], coat),
        box("arm_l", [1.5, 3, 6.5], [4, 13, 9.5], coat),
        box("collar", [5, 13, 6], [11, 14, 10], coat),
        box("hood", [5.5, 14, 7.5], [10.5, 15.5, 10.5], coat),
    ]


# ---------------------------------------------------------------- Rasterizer

def rot_point(p, axis, angle, origin):
    a = math.radians(angle)
    c, s = math.cos(a), math.sin(a)
    x, y, z = (p[i] - origin[i] for i in range(3))
    if axis == "x":
        y, z = y * c - z * s, y * s + z * c
    elif axis == "y":
        x, z = x * c + z * s, -x * s + z * c
    else:
        x, y = x * c - y * s, x * s + y * c
    return [x + origin[0], y + origin[1], z + origin[2]]


def view(p):
    """Model point -> (screen x, screen y down, depth toward the viewer is smaller)."""
    a, b, r = (math.radians(v) for v in CAM)
    x, y, z = p[0] - 8, p[1] - 8, p[2] - 8
    x, z = x * math.cos(a) + z * math.sin(a), -x * math.sin(a) + z * math.cos(a)
    y, z = y * math.cos(b) - z * math.sin(b), y * math.sin(b) + z * math.cos(b)
    x, y = x * math.cos(r) - y * math.sin(r), x * math.sin(r) + y * math.cos(r)
    return x, -y, z


def face_frame(e, face):
    """Corner at (u=0, v=0) and the u and v edge vectors of a face (Java model UV layout)."""
    f, t = e["from"], e["to"]
    x0, y0, z0 = f
    x1, y1, z1 = t
    return {
        "north": ([x1, y1, z0], [x0 - x1, 0, 0], [0, y0 - y1, 0]),
        "south": ([x0, y1, z1], [x1 - x0, 0, 0], [0, y0 - y1, 0]),
        "east": ([x1, y1, z1], [0, 0, z0 - z1], [0, y0 - y1, 0]),
        "west": ([x0, y1, z0], [0, 0, z1 - z0], [0, y0 - y1, 0]),
        "up": ([x0, y1, z0], [x1 - x0, 0, 0], [0, 0, z1 - z0]),
        "down": ([x0, y0, z1], [x1 - x0, 0, 0], [0, 0, z0 - z1]),
    }[face]


def samples(model, tex):
    """Yield (3D point, rgba, face) over every textured face, dense enough for SIZE px."""
    tw, th = model.get("texture_size", [16, 16])
    tex_w, tex_h, px = tex
    for e in model["elements"]:
        r = e.get("rotation")
        for face, fd in e.get("faces", {}).items():
            o, du, dv = face_frame(e, face)
            u0, v0, u1, v1 = (fd["uv"][i] * (tw if i % 2 == 0 else th) / 16 for i in range(4))
            nu = max(1, round(abs(u1 - u0)))
            nv = max(1, round(abs(v1 - v0)))
            ext = max(math.hypot(*du), math.hypot(*dv), 0.5)
            k = max(2, int(ext * 2.5 / max(nu, nv)) + 2)
            for j in range(nv * k):
                for i in range(nu * k):
                    su, sv = (i + 0.5) / (nu * k), (j + 0.5) / (nv * k)
                    tx = int(u0 + (u1 - u0) * su) if u1 >= u0 else int(math.ceil(u0 + (u1 - u0) * su)) - 1
                    ty = int(v0 + (v1 - v0) * sv) if v1 >= v0 else int(math.ceil(v0 + (v1 - v0) * sv)) - 1
                    c = px[max(0, min(tex_h - 1, ty))][max(0, min(tex_w - 1, tx))]
                    if c[3] < 128:
                        continue
                    if "tintindex" in fd and TINT[0] is not None:
                        t = TINT[0]
                        c = (c[0] * ((t >> 16) & 255) // 255, c[1] * ((t >> 8) & 255) // 255,
                             c[2] * (t & 255) // 255, c[3])
                    p = [o[a] + du[a] * su + dv[a] * sv for a in range(3)]
                    if r and r.get("angle"):
                        p = rot_point(p, r["axis"], r["angle"], r["origin"])
                    yield p, c, face


def normal_visible(e, face):
    n = {"north": (0, 0, -1), "south": (0, 0, 1), "east": (1, 0, 0), "west": (-1, 0, 0),
         "up": (0, 1, 0), "down": (0, -1, 0)}[face]
    r = e.get("rotation")
    p0 = [8, 8, 8]
    p1 = [8 + n[0], 8 + n[1], 8 + n[2]]
    if r and r.get("angle"):
        p0 = rot_point(p0, r["axis"], r["angle"], [8, 8, 8])
        p1 = rot_point(p1, r["axis"], r["angle"], [8, 8, 8])
    return view(p1)[2] - view(p0)[2] < 1e-6


def rasterize(model, tex):
    pts = []
    for e in model["elements"]:
        flat = any(abs(e["to"][i] - e["from"][i]) < 1e-9 for i in range(3))
        one = {"elements": [e], "texture_size": model.get("texture_size", [16, 16])}
        for p, c, face in samples(one, tex):
            # Planes show both faces; boxes only the faces turned toward the viewer
            if not flat and not normal_visible(e, face):
                continue
            pts.append((view(p), c, face))
    xs = [q[0][0] for q in pts]
    ys = [q[0][1] for q in pts]
    span = max(max(xs) - min(xs), max(ys) - min(ys))
    scale = (SIZE - 3) / span
    ox = (SIZE - (max(xs) - min(xs)) * scale) / 2 - min(xs) * scale
    oy = (SIZE - (max(ys) - min(ys)) * scale) / 2 - min(ys) * scale
    depth = [[1e9] * SIZE for _ in range(SIZE)]
    img = [[None] * SIZE for _ in range(SIZE)]
    for (x, y, z), c, face in pts:
        i, j = int(x * scale + ox), int(y * scale + oy)
        if 0 <= i < SIZE and 0 <= j < SIZE and z < depth[j][i] - 1e-6:
            depth[j][i] = z
            k = SHADE[face]
            img[j][i] = tuple(min(255, int(c[a] * k)) for a in range(3))
    return img


def deep(c):
    """A deep, saturated shade of c for outlines (never pure black)."""
    h, s, v = colorsys.rgb_to_hsv(*(x / 255 for x in c))
    s = min(1.0, s * 1.15 + 0.1)
    v = max(0.16, v * 0.38)
    return tuple(int(round(x * 255)) for x in colorsys.hsv_to_rgb((h - 0.02) % 1, s, v))


def outline(img):
    out = [row[:] for row in img]
    for j in range(SIZE):
        for i in range(SIZE):
            if img[j][i] is not None:
                continue
            near = [img[b][a] for a, b in ((i - 1, j), (i + 1, j), (i, j - 1), (i, j + 1))
                    if 0 <= a < SIZE and 0 <= b < SIZE and img[b][a] is not None]
            if near:
                avg = tuple(sum(c[k] for c in near) // len(near) for k in range(3))
                out[j][i] = deep(avg)
    return out


def icon_pixels(model, tex):
    img = outline(rasterize(model, tex))
    return [[(c + (255,)) if c else (0, 0, 0, 0) for c in row] for row in img]


# ---------------------------------------------------------------- Output

def write_icon(packs, item, pixels, plain=False):
    icon = "harbor:item/cosmetic/" + item + "_icon"
    for pack in packs:
        cr.put(pack, f"models/item/cosmetic/{item}_icon.json",
               {"parent": "minecraft:item/generated", "textures": {"layer0": icon}})
        path = os.path.join(pack, "textures", "item", "cosmetic", item + "_icon.png")
        os.makedirs(os.path.dirname(path), exist_ok=True)
        with open(path, "wb") as fp:
            fp.write(cr.png_bytes(SIZE, SIZE, pixels))
        definition = ({"model": {"type": "minecraft:model", "model": icon}} if plain
                      else cr.select_item(item))
        cr.put(pack, f"items/cosmetic/{item}.json", definition)


def load(pack, item):
    model = json.load(open(os.path.join(pack, "models", "item", "cosmetic", item + ".json")))
    tex = model["textures"]["0"].split(":", 1)[1]
    return model, png_util.read(os.path.join(pack, "textures", tex + ".png"))


def preview(path, icons):
    """All icons side by side at 4x on a slot-grey background."""
    n, k, pad = len(icons), 4, 4
    w = n * (SIZE * k + pad) + pad
    h = SIZE * k + 2 * pad
    rows = [[(139, 139, 139, 255)] * w for _ in range(h)]
    for idx, (_, px) in enumerate(icons):
        x0 = pad + idx * (SIZE * k + pad)
        for j in range(SIZE * k):
            for i in range(SIZE * k):
                c = px[j // k][i // k]
                if c[3]:
                    rows[pad + j][x0 + i] = c
    with open(path, "wb") as fp:
        fp.write(cr.png_bytes(w, h, rows))


if __name__ == "__main__":
    args = sys.argv[1:]
    out_preview = None
    if "--preview" in args:
        i = args.index("--preview")
        out_preview = args[i + 1]
        del args[i:i + 2]
    packs = args
    icons = []
    for item in ITEMS:
        CAM[:] = VIEWS.get(item, (YAW, PITCH, 0.0))
        model, tex = load(packs[0], item)
        TINT[0] = cr.DYE_TINTS.get(item)
        px = icon_pixels(model, tex)
        write_icon(packs, item, px)
        icons.append((item, px))
    CAM[:] = (YAW, PITCH, 0.0)
    TINT[0] = None
    els, tw, th, canvas = ci.compile_parts("outfit/raincoat", raincoat_parts())
    px = icon_pixels({"elements": els, "texture_size": [tw, th]}, (tw, th, canvas))
    write_icon(packs, "outfit/raincoat", px, plain=True)
    icons.append(("outfit/raincoat", px))
    if out_preview:
        preview(out_preview, icons)
    print("icons:", ", ".join(i for i, _ in icons))
