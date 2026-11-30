"""Export every rig (rigs/fish, rigs/boss) as a Blockbench project with its animations.

Each bone becomes a group (pivot = pivot_px, rotation = rest_rotation) holding the cubes of the
bone's part model. The part models are centred on the bone pivot at (8, 8, 8), so a cube lands at
part coordinate - 8 + pivot_px, the same place the item display draws it in game. Animations are
the rig's raw keyframes (degrees / model px, added on top of the rest pose, as in Blockbench);
events go on the effects timeline.

Usage: python3 rig2bbmodel.py <pack assets/harbor dir> <out dir>   (here: models-src/anim)
"""
import base64
import json
import os
import sys
import uuid

FACES = ("north", "south", "east", "west", "up", "down")


def uid(*parts):
    return str(uuid.uuid5(uuid.NAMESPACE_URL, "/".join(parts)))


def resolve_model(root, item_model):
    ns, path = item_model.split(":")
    item = json.load(open(os.path.join(root, "items", path + ".json")))
    _, mpath = item["model"]["model"].split(":")
    return json.load(open(os.path.join(root, "models", mpath + ".json")))


def png_size(data):
    return int.from_bytes(data[16:20], "big"), int.from_bytes(data[20:24], "big")


def export(root, rig_path, out_path):
    rig = json.load(open(rig_path))
    rid = rig["id"]
    textures, tex_index = [], {}
    elements, groups = [], {}
    resolution = None

    def texture(ref):
        if ref not in tex_index:
            ns, path = ref.split(":")
            data = open(os.path.join(root, "textures", path + ".png"), "rb").read()
            w, h = png_size(data)
            tex_index[ref] = len(textures)
            textures.append({"name": path.split("/")[-1] + ".png", "id": str(len(textures)),
                             "uuid": uid(rid, "tex", ref), "width": w, "height": h,
                             "uv_width": w, "uv_height": h, "particle": False,
                             "render_mode": "default", "render_sides": "auto", "visible": True,
                             "saved": True, "source": "data:image/png;base64," + base64.b64encode(data).decode()})
        return tex_index[ref]

    for bone in rig["bones"]:
        name = bone["name"]
        piv = bone["pivot_px"]
        g = {"name": name, "origin": piv, "rotation": bone["rest_rotation"], "uuid": uid(rid, "bone", name),
             "export": True, "isOpen": False, "visibility": True, "autouv": 0, "children": []}
        groups[name] = g
        if not bone.get("item_model"):
            continue
        model = resolve_model(root, bone["item_model"])
        tsize = model.get("texture_size", [16, 16])
        resolution = resolution or tsize
        refs = {k: v for k, v in model.get("textures", {}).items()}
        for i, e in enumerate(model.get("elements", [])):
            shift = [piv[k] - 8 for k in range(3)]
            cube = {"name": e.get("name", "cube"), "type": "cube", "box_uv": False, "rescale": False,
                    "from": [e["from"][k] + shift[k] for k in range(3)],
                    "to": [e["to"][k] + shift[k] for k in range(3)],
                    "origin": list(piv), "rotation": [0, 0, 0], "autouv": 0, "color": 0,
                    "uuid": uid(rid, name, str(i)), "faces": {}}
            r = e.get("rotation")
            if r:
                cube["origin"] = [r["origin"][k] + shift[k] for k in range(3)]
                cube["rotation"]["xyz".index(r["axis"])] = r["angle"]
                if r.get("rescale"):
                    cube["rescale"] = True
            for face in FACES:
                f = e["faces"].get(face)
                if not f:
                    continue
                ref = f["texture"].lstrip("#")
                while ref in refs and refs[ref].startswith("#"):
                    ref = refs[ref].lstrip("#")
                sx, sy = tsize[0] / 16, tsize[1] / 16
                bf = {"uv": [f["uv"][0] * sx, f["uv"][1] * sy, f["uv"][2] * sx, f["uv"][3] * sy],
                      "texture": texture(refs[ref])}
                if f.get("rotation"):
                    bf["rotation"] = f["rotation"]
                cube["faces"][face] = bf
            for face in FACES:
                cube["faces"].setdefault(face, {"uv": [0, 0, 0, 0], "texture": None})
            elements.append(cube)
            g["children"].append(cube["uuid"])

    outliner = []
    for bone in rig["bones"]:
        g = groups[bone["name"]]
        parent = bone.get("parent")
        (groups[parent]["children"] if parent else outliner).append(g)

    animations = []
    for aname, a in rig["animations"].items():
        animators = {}
        for bname, channels in a.get("keyframes", {}).items():
            if bname not in groups:
                continue
            kfs = []
            for channel, keys in channels.items():
                for j, k in enumerate(keys):
                    v = k["v"]
                    kfs.append({"channel": channel, "time": k["t"], "color": -1,
                                "interpolation": k.get("interp", "linear"),
                                "uuid": uid(rid, aname, bname, channel, str(j)),
                                "data_points": [{"x": v[0], "y": v[1], "z": v[2]}]})
            animators[groups[bname]["uuid"]] = {"name": bname, "type": "bone", "keyframes": kfs}
        events = a.get("events", [])
        if events:
            animators["effects"] = {"name": "Effects", "type": "effect", "keyframes": [
                {"channel": "timeline", "time": ev["t"], "color": -1, "uuid": uid(rid, aname, "ev", str(j)),
                 "data_points": [{"script": ev.get("name") or ev.get("id") or json.dumps(ev)}]}
                for j, ev in enumerate(events)]}
        animations.append({"uuid": uid(rid, "anim", aname), "name": aname,
                           "loop": "loop" if a.get("loop") == "loop" else "once",
                           "override": False, "length": a["length"], "snapping": 20, "selected": False,
                           "anim_time_update": "", "blend_weight": "", "start_delay": "", "loop_delay": "",
                           "animators": animators})

    res = resolution or [16, 16]
    project = {"meta": {"format_version": "4.5", "model_format": "free", "box_uv": False},
               "name": rid.split("/")[-1], "model_identifier": "", "visible_box": [1, 1, 0],
               "variable_placeholders": "", "variable_placeholder_buttons": [],
               "timeline_setups": [], "unhandled_root_fields": {},
               "resolution": {"width": res[0], "height": res[1]},
               "elements": elements, "outliner": outliner, "textures": textures, "animations": animations}
    os.makedirs(os.path.dirname(out_path), exist_ok=True)
    json.dump(project, open(out_path, "w"), separators=(",", ":"))
    return len(elements), len(animations)


if __name__ == "__main__":
    root, out = sys.argv[1], sys.argv[2]
    for cat in sorted(os.listdir(os.path.join(root, "rigs"))):
        d = os.path.join(root, "rigs", cat)
        if not os.path.isdir(d):
            continue
        for f in sorted(os.listdir(d)):
            if f.endswith(".json"):
                n = export(root, os.path.join(d, f), os.path.join(out, cat, f[:-5] + ".bbmodel"))
                print(cat, f[:-5], n, flush=True)
