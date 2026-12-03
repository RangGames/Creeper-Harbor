"""Convert Blockbench player-shaped models (.bbmodel, or .zip files holding them) into standard
64x64 skin PNGs, so example NPC models can be read pixel by pixel.

    python3 bbmodel_to_skin.py <out dir> <file.bbmodel | file.zip | dir>...

Each box-UV cube of the body (head, body, arms, legs and their *_lay/_layer overlays) is copied
from its uv_offset to the standard skin slot. Parts are placed by geometry, not by name (example
files misname cubes): y >= 24 head, |x| < 4 body, |x| >= 4 arms, y < 12 legs, +x is the right
side. Overlays are the inflated twin of a base cube. Prints the arm width (3 = slim model).
"""
import base64
import io
import json
import os
import sys
import zipfile

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import skin_preview as sp  # noqa: E402

SLOTS = {
    "head": (0, 0), "hat": (32, 0),
    "body": (16, 16), "jacket": (16, 32),
    "rarm": (40, 16), "rsleeve": (40, 32), "larm": (32, 48), "lsleeve": (48, 48),
    "rleg": (0, 16), "rpants": (0, 32), "lleg": (16, 48), "lpants": (0, 48),
}
OVERLAY = {"head": "hat", "body": "jacket", "rarm": "rsleeve", "larm": "lsleeve", "rleg": "rpants", "lleg": "lpants"}


def decode_png(source):
    data = base64.b64decode(source.split(",", 1)[1])
    path = io.BytesIO(data)
    tmp = os.path.join(os.environ.get("TMPDIR", "/tmp"), "_bb_tex.png")
    with open(tmp, "wb") as f:
        f.write(path.getvalue())
    try:
        return sp.read_png(tmp)
    finally:
        os.remove(tmp)


def classify(e):
    (x0, y0, z0), (x1, y1, z1) = e["from"], e["to"]
    w, h, d = round(x1 - x0), round(y1 - y0), round(z1 - z0)
    cx = (x0 + x1) / 2
    if y0 >= 23.5 and (w, h, d) == (8, 8, 8):
        return "head", (w, h, d)
    if y0 >= 11.5 and h == 12 and w == 8:
        return "body", (w, h, d)
    if y0 >= 11.5 and h == 12 and w in (3, 4):
        return ("rarm" if cx > 0 else "larm"), (w, h, d)
    if y0 < 0.5 and h == 12 and w == 4:
        return ("rleg" if cx > 0 else "lleg"), (w, h, d)
    return None, (w, h, d)


def convert(model, name, out_dir):
    tex_index = {}
    parts = []
    for e in model.get("elements", []):
        if not e.get("box_uv", model.get("meta", {}).get("box_uv")):
            continue
        part, size = classify(e)
        if not part:
            continue
        overlay = bool(e.get("inflate")) or e["name"].lower().endswith(("_lay", "_layer", "layer"))
        tex = (e.get("faces", {}).get("north", {}) or {}).get("texture", 0) or 0
        tex_index[tex] = tex_index.get(tex, 0) + 1
        parts.append((OVERLAY[part] if overlay else part, size, e.get("uv_offset") or [0, 0], tex))
    if not parts:
        print(f"{name}: no player-shaped box-UV cubes, skipped")
        return
    tex_id = max(tex_index, key=tex_index.get)
    t = model["textures"][tex_id]
    px = decode_png(t["source"])
    scale = len(px[0]) / (t.get("uv_width") or model.get("resolution", {}).get("width") or len(px[0]))
    skin = [[(0, 0, 0, 0)] * 64 for _ in range(64)]
    arm_w = 4
    for slot, (w, h, d), (u, v), tex in parts:
        if tex != tex_id:
            continue
        if slot in ("rarm", "larm"):
            arm_w = w
        sx, sy = SLOTS[slot]
        for j in range(d + h):
            for i in range(2 * d + 2 * w):
                tx, ty = int((u + i) * scale), int((v + j) * scale)
                if ty < len(px) and tx < len(px[0]) and sy + j < 64 and sx + i < 64:
                    skin[sy + j][sx + i] = px[ty][tx]
    os.makedirs(out_dir, exist_ok=True)
    out = os.path.join(out_dir, name + ".png")
    sp.write_png(out, skin)
    print(f"{name}: {out} (arms {arm_w} px{', slim' if arm_w == 3 else ''})")


def models_in(path):
    if path.endswith(".zip"):
        with zipfile.ZipFile(path) as z:
            for n in z.namelist():
                if n.endswith(".bbmodel"):
                    yield os.path.splitext(os.path.basename(n))[0], json.loads(z.read(n))
    elif os.path.isdir(path):
        for root, _, files in os.walk(path):
            for f in files:
                if f.endswith((".bbmodel", ".zip")):
                    yield from models_in(os.path.join(root, f))
    elif path.endswith(".bbmodel"):
        with open(path, encoding="utf-8") as f:
            yield os.path.splitext(os.path.basename(path))[0], json.load(f)


if __name__ == "__main__":
    for src in sys.argv[2:]:
        for name, model in models_in(src):
            convert(model, name, sys.argv[1])
