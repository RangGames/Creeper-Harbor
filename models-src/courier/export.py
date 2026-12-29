"""Export the approved Blockbench courier to the Harbor rig and Java item models."""
from bisect import bisect_right
import base64
import json
from pathlib import Path

here = Path(__file__).resolve().parent
pack = here.parent / "pack/assets/harbor"
model = json.loads((here / "Harbor_Gull_Courier.bbmodel").read_text(encoding="utf8"))
names = "body tail left_foot right_foot left_wing right_wing head crown bill flight bottle".split()
bones = dict(zip((g["uuid"] for g in model["groups"]), names, strict=True))
groups = {g["uuid"]: g for g in model["groups"]}
elements = {e["uuid"]: e for e in model["elements"]}
folder = "rig/social/courier"
rig = ["- id: " + folder, "  forward: +z", "  bones:"]


def write(path, data):
    path.parent.mkdir(parents=True, exist_ok=True)
    path.write_bytes(data)


def asset(path, obj):
    write(pack / path, (json.dumps(obj, indent=1) + "\n").encode())


for t, name in zip(model["textures"], ["gull", "bottle"], strict=True):
    write(pack / f"textures/item/{folder}/{name}.png", base64.b64decode(t["source"].split(",")[1]))


def cube(e, origin):
    def local(p):
        return [round(x - o + 8, 5) for x, o in zip(p, origin)]

    lo, hi = e["from"], e["to"]
    angle, y, z = e.get("rotation", [0, 0, 0])
    assert y == z == 0
    obj = {"shade": False, "faces": {}}
    # Bake the thin horizontal toes into axis-aligned boxes.
    if angle == 90:
        _, oy, oz = e["origin"]
        lo, hi = [lo[0], oy+oz-hi[2], oz+lo[1]-oy], [hi[0], oy+oz-lo[2], oz+hi[1]-oy]
    elif angle:
        assert abs(angle) <= 45
        obj["rotation"] = {"origin": local(e["origin"]), "angle": angle, "axis": "x"}
    obj.update({"from": local(lo), "to": local(hi)})
    for side, face in e["faces"].items():
        if angle == 90:
            side = dict(south="down", north="up", up="south", down="north").get(side, side)
        idx = face["texture"]
        unit = 16 / model["textures"][idx]["uv_width"]
        obj["faces"][side] = {"uv": [u*unit for u in face["uv"]], "texture": "#layer"}
    return obj


def emit(node, parent=None):
    uid = node["uuid"]
    name = bones[uid]
    origin = groups[uid]["origin"]
    base = groups[parent]["origin"] if parent else [0, 0, 0]
    pivot = [round((x-y)/16, 7) for x, y in zip(origin, base)]
    rig.append("    - name: " + name)
    if parent:
        rig.append("      parent: " + bones[parent])
    rig.append("      pivot: " + str(pivot))
    parts = [cube(elements[k], origin) for k in node["children"] if isinstance(k, str)]
    if parts:
        key = f"{folder}/{name}"
        tex = f"harbor:item/{folder}/" + ("bottle" if name == "bottle" else "gull")
        asset(f"items/{key}.json", {"model": {"type": "minecraft:model", "model": "harbor:item/" + key}})
        asset(f"models/item/{key}.json", {"textures": {"layer": tex, "particle": tex}, "elements": parts})
        rig.append('      part: {item_model: "harbor:' + key + '"}')
    for sub in node["children"]:
        if isinstance(sub, dict):
            emit(sub, uid)


for node in model["outliner"]:
    emit(node)
rig.append("  animations:")
for a in model["animations"]:
    if a["name"] not in ("send", "receive"):
        continue
    length = round(a["length"] * 20)
    rig.extend(["    " + a["name"] + ":", f"      length: {length}", "      mode: hold", "      bones:"])
    for uid, animator in a["animators"].items():
        rig.append("        " + bones[uid] + ":")
        rows = {}
        for k in animator["keyframes"]:
            channel = k["channel"]
            assert k["interpolation"] == "linear"
            rows.setdefault(channel, []).append(k)
        for channel, keys in rows.items():
            times = [k["time"] for k in keys]
            assert times == sorted(times) and times[0] == 0 and times[-1] == a["length"]
            unit = 16 if channel == "position" else 1
            values = []
            for tick in range(length + 1):
                # Round the approach to a whole tick, keeping the handoff and return exact.
                t = tick * 2.88 / 58 if tick < 58 else 2.88 + (tick - 58) / 20
                i = min(len(keys)-2, bisect_right(times, t)-1)
                f = min(1, (t-times[i]) / (times[i+1]-times[i]))
                left, right = (k["data_points"][0] for k in keys[i:i+2])
                values.extend(round((left[x]*(1-f)+right[x]*f)/unit, 6) for x in "xyz")
            assert len(values) == (length + 1)*3
            rig.append(f"          {channel}: {{step: 1, v: {values}}}")
write(here.parents[1] / "content/rigs/social_courier.yml", ("\n".join(rig)+"\n").encode())
