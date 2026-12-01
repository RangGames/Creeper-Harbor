"""Assembles every part of each ship into one preview (rig space, 16 units per block) for
checking in Blockbench: python3 shippreview.py <pack assets/harbor dir> <out json>."""
import json, sys, os, base64
sys.path.insert(0, os.path.dirname(__file__))
import shipgen

def main(pack, out):
    res = {}
    for make in shipgen.SHIPS:
        s = make()
        tex = open(os.path.join(pack, f"textures/item/rig/ship/{s.name}.png"), "rb").read()
        cubes = []
        for name, part in s.parts.items():
            model = json.load(open(os.path.join(pack, f"models/item/rig/ship/{s.name}/{name}.json")))
            W, H = model["texture_size"]
            k = part.scale  # model unit -> 1/16 block
            ox, oy, of = part.origin
            def conv(v):
                return [ox * 16 + (v[0] - 8) * k, oy * 16 + (v[1] - 8) * k, -of * 16 + (v[2] - 8) * k]
            for e in model["elements"]:
                c = {"name": f"{name}/{e['name']}", "from": conv(e["from"]), "to": conv(e["to"]),
                     "faces": {f: [u * W / 16 if i % 2 == 0 else u * H / 16 for i, u in enumerate(d["uv"])]
                               for f, d in e["faces"].items()}}
                if "rotation" in e:
                    r = e["rotation"]
                    c["rotation"] = {"axis": r["axis"], "angle": r["angle"], "origin": conv(r["origin"])}
                cubes.append(c)
        res[s.name] = {"w": W, "h": H, "png": "data:image/png;base64," + base64.b64encode(tex).decode(),
                       "cubes": cubes}
    json.dump(res, open(out, "w"))

main(sys.argv[1], sys.argv[2])
