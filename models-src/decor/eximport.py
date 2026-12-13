"""Imports the hand-made example furniture (Desktop/model/furniture) as Harbor furniture.

The examples were made for armor-stand-head furniture: their in-world size is 0.625 x the
model's display.head scale (0.5 x display.fixed for the few without a head view), and display.head
may turn them about Y. Harbor furniture is an ItemDisplay at the block's bottom centre, so each
model is shifted to stand on the floor, centred on x/z 8 (kept inside the -16..32 model range), and
the furniture entry carries the scale, the height (offset_y) and the turn (yaw).

Textures are copied to textures/item/decor/ex/ (with their .mcmeta animations); faces whose
texture is missing from the folder are dropped, and uv regions that run past the texture are
shifted back inside it (the game would show the neighbouring atlas sprite). Faces of different elements lying in the same
plane are separated the way decorgen does (0.02 smaller, moved 0.01, per level).

Usage: python3 eximport.py <example folder> <out assets/harbor dir> > entries.json
Prints the furniture.yml numbers per model (id, scale, offset_y, yaw, width, height).
"""
import json
import os
import shutil
import sys

sys.path.insert(0, os.path.dirname(__file__))
import decorgen  # noqa: E402  (shrink_overlaps, display)


def bounds(els):
    lo = [min(e["from"][i] for e in els) for i in range(3)]
    hi = [max(e["to"][i] for e in els) for i in range(3)]
    return lo, hi


def inside(uv):
    """Shifts a face's uv region back into 0..16 on each axis (flips kept)."""
    uv = list(uv)
    for i, j in ((0, 2), (1, 3)):
        lo, hi = min(uv[i], uv[j]), max(uv[i], uv[j])
        shift = 16 - hi if hi > 16 else -lo if lo < 0 else 0
        if hi - lo > 16:
            shift = -lo  # wider than the texture: no shift fits, start at 0
        uv[i] += shift
        uv[j] += shift
    return uv


def main(src, out):
    tex_dir = os.path.join(out, "textures/item/decor/ex")
    os.makedirs(tex_dir, exist_ok=True)
    os.makedirs(os.path.join(out, "models/item/decor"), exist_ok=True)
    os.makedirs(os.path.join(out, "items/decor"), exist_ok=True)
    result = {}
    for f in sorted(os.listdir(src)):
        if not f.endswith(".json"):
            continue
        name = f[:-5]
        short = name[len("furniture_"):] if name.startswith("furniture_") else name
        m = json.load(open(os.path.join(src, f), encoding="utf-8"))
        els = m.get("elements", [])
        if not els:
            continue
        # Textures: copy the ones present, drop faces of missing ones
        texmap = {}
        for key, ref in m.get("textures", {}).items():
            base = ref.split("/")[-1]
            png = os.path.join(src, base + ".png")
            if os.path.isfile(png):
                shutil.copyfile(png, os.path.join(tex_dir, base + ".png"))
                meta = png + ".mcmeta"
                if os.path.isfile(meta):
                    shutil.copyfile(meta, os.path.join(tex_dir, base + ".png.mcmeta"))
                texmap[key] = "harbor:item/decor/ex/" + base
        total_faces = sum(len(e.get("faces", {})) for e in els)
        kept = []
        for e in els:
            faces = {d: fd for d, fd in e.get("faces", {}).items() if fd.get("texture", "#0").lstrip("#") in texmap}
            if faces:
                e = dict(e)
                e["faces"] = faces
                kept.append(e)
        els = kept
        # UVs must stay inside the texture (0..16): outside it the game samples whatever lies
        # next to the sprite in the atlas. Regions that run over are shifted back inside.
        for e in els:
            for fd in e["faces"].values():
                fd["uv"] = inside(fd["uv"])
        # Size and turn from the head view (fixed view for the few without one)
        disp = m.get("display", {})
        head = disp.get("head") or {}
        hs = (head.get("scale") or [0])[0]
        if hs and hs > 0:
            scale = 0.625 * hs
            yaw = (head.get("rotation") or [0, 0, 0])[1]
        else:
            fx = disp.get("fixed") or {}
            scale = 0.5 * (fx.get("scale") or [2])[0]
            yaw = 0
        # Head models face -z (an armour stand wears them looking forward); Harbor furniture
        # shows +z to the placer, so the piece turns half a turn
        yaw = (yaw + 180 + 180) % 360 - 180
        # Stand on the floor, centred, inside the model range
        lo, hi = bounds(els)
        height = hi[1] - lo[1]
        bottom = 0.0 if height <= 32 else 32 - height
        dx = 8 - (lo[0] + hi[0]) / 2
        dy = bottom - lo[1]
        dz = 8 - (lo[2] + hi[2]) / 2
        moved = []
        for e in els:
            e = json.loads(json.dumps(e))
            e["from"] = [e["from"][0] + dx, e["from"][1] + dy, e["from"][2] + dz]
            e["to"] = [e["to"][0] + dx, e["to"][1] + dy, e["to"][2] + dz]
            if "rotation" in e and "origin" in e["rotation"]:
                o = e["rotation"]["origin"]
                e["rotation"]["origin"] = [o[0] + dx, o[1] + dy, o[2] + dz]
            moved.append(e)
        # Separate coplanar faces like decorgen (rot only used as a flag there)
        boxes = [{"from": e["from"], "to": e["to"], "rot": e.get("rotation")} for e in moved]
        decorgen.shrink_overlaps(boxes)
        for e, b in zip(moved, boxes):
            e["from"] = [round(v, 4) for v in b["from"]]
            e["to"] = [round(v, 4) for v in b["to"]]
            for v in e["from"] + e["to"]:
                if v < -16 or v > 32:
                    raise ValueError(f"{name} out of range after the move")
        lo, hi = bounds(moved)
        model = {k: v for k, v in m.items() if k not in ("elements", "display", "textures", "parent", "credit")}
        model["textures"] = dict(texmap)
        if "particle" not in model["textures"] and texmap:
            model["textures"]["particle"] = next(iter(texmap.values()))
        model["elements"] = moved
        model["display"] = decorgen.display(type("M", (), {"boxes": [{"to": e["to"]} for e in moved]})())
        with open(os.path.join(out, f"models/item/decor/{short}.json"), "w", newline="\n") as fh:
            json.dump(model, fh, separators=(",", ":"))
        with open(os.path.join(out, f"items/decor/{short}.json"), "w", newline="\n") as fh:
            json.dump({"model": {"type": "minecraft:model", "model": f"harbor:item/decor/{short}"}}, fh, indent=2)
            fh.write("\n")
        w = max(hi[0] - lo[0], hi[2] - lo[2]) * scale / 16
        h = (hi[1] - lo[1]) * scale / 16
        result[short] = {
            "scale": round(scale, 3),
            "offset_y": round((8 - lo[1]) * scale / 16, 3),
            "yaw": yaw,
            "width": round(min(max(w, 0.3), 4.0), 2),
            "height": round(min(max(h, 0.2), 4.0), 2),
            "dropped_faces": total_faces - sum(len(e["faces"]) for e in moved),
        }
    print(json.dumps(result, indent=1, ensure_ascii=False))


if __name__ == "__main__":
    main(sys.argv[1], sys.argv[2])
