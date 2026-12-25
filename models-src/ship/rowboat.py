"""After boatgen and fleet_flags.py, run rowboat.py <bbmodel> <assets/harbor> [ship_id]."""
import base64
import json
import sys
from pathlib import Path

TRAWLER = "harbor_trawler"
PIVOT = (7.05, 13, 19)


def points(vec, pivot):
    return [round(8 + (x - p) / 2.5, 6) for x, p in zip(vec, pivot)]


def badge(flat=False):
    # Keep both faces readable. Extend each outermost cell by two pixels.
    cells = []
    for y in range(8):
        for x in range(8):
            start = 0 if x == 0 else x + 2
            stop = 12 if x == 7 else x + 3
            faces = {}
            for side in ("west", "east", "up", "down", "north", "south"):
                if side == "up" and y or side == "down" and y != 7:
                    continue
                if side == "north" and x or side == "south" and x != 7:
                    continue
                index = y * 8 + (7 - x if side == "east" else x)
                faces[side] = dict(texture="#cloth", uv=[0, 0, 16, 16], tintindex=index)
            if flat:
                faces = {k: faces[k] for k in ("east", "west")}
            cells.append({"from": points((7.05 if flat else 7, 12-y, 19+start), PIVOT),
                          "to": points((7.05 if flat else 7.1, 13-y, 19+stop), PIVOT), "faces": faces})
    return dict(textures={"cloth": "harbor:item/rig/ship/fleet_badge",
                          "particle": "harbor:item/rig/ship/fleet_badge"}, elements=cells)


LARGE = {
    "starlight": ((-4.95, 38, 18), ["Fishing lamp 1", "Fishing lamp 2", "Fishing lamp 3"],
                  [(-18, 20.5, 3), (-3, 20.5, 3), (18, 20.5, 3)]),
    "icebreaker": ((-7.95, 53, 20), ["Port lantern", "Starboard lantern"],
                   [(-16, 26.5, 7), (16, 26.5, 7)]),
    "ocean_explorer": ((0.05, 55, 27), ["Pendant 1", "Pendant 2"],
                       [(-19, 20.5, 23), (19, 20.5, 23)]),
}


def wheel_rotation(item, angle):
    # Bake quarter turns into geometry and UV orientation, leaving at most 45 degrees.
    turns = round(angle / 90)
    for _ in range(turns % 4):
        x, y, z = item["from"]
        X, Y, Z = item["to"]
        item["from"], item["to"] = [x, round(16-Z, 6), y], [X, round(16-z, 6), Y]
        faces = item["faces"]
        item["faces"] = {}
        for old, new, rot in (("west","west",90),("east","east",-90),
                              ("up","south",0),("south","down",0),
                              ("down","north",180),("north","up",180)):
            if old in faces:
                f = faces[old]
                f["rotation"] = (f.get("rotation", 0) + rot) % 360
                item["faces"][new] = f
    if angle != turns * 90:
        item["rotation"] = dict(origin=[8,8,8], axis="x", angle=angle-turns*90)


def generate(source, out, ship="rowboat"):
    if ship not in ("rowboat", TRAWLER, *LARGE):
        raise ValueError(ship)
    prefix = f"item/rig/ship/{ship}/"
    parts = {"hull": (0, 0, 0), "flag": PIVOT}
    if ship == TRAWLER:
        parts.update(flag=(-5, 34, 20), sail=(-8, 15.5, 3))

    lamps = {}
    if ship in LARGE:
        flag, names, pivots = LARGE[ship]
        parts["flag"] = flag
        lamps = {name: f"lamp{i}" for i, name in enumerate(names)}
        parts.update(zip(lamps.values(), pivots))
        if ship == "ocean_explorer":
            parts.update(sail=(0,35,20.1), left=(-28,-2,10), right=(28,0,10))

    def part_of(e, group):
        if group["name"] in lamps and not e["name"].startswith("chain_top"):
            return lamps[group["name"]]
        if group["name"].endswith("paddle wheel"):
            return group["name"].split()[0].lower()
        if e["name"] == "compass_sail":
            return "sail"
        if e["name"] == "pennant":
            return "flag"
        if ship == TRAWLER and group["name"] == "Canopy lantern":
            # Leave the top link on the beam. The old sail slot now moves the hanging links.
            if not e["name"].startswith("chain_top"):
                return "sail"
        return "hull"

    def write(key, data):
        path = out / key
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(data if isinstance(data, bytes) else (json.dumps(data, separators=(",", ":"))+"\n").encode())

    d = json.loads(source.read_bytes())
    groups = {g["uuid"]: g for g in d["groups"]}
    parents = {}

    def visit(nodes, parent=None):
        for n in nodes:
            if isinstance(n, str):
                parents[n] = parent
            else:
                visit(n["children"], groups[n["uuid"]])

    visit(d["outliner"])
    for part, pivot in parts.items():
        elements, textures = [], {}
        for e in d["elements"]:
            if not e.get("export", True):
                continue
            group = parents[e["uuid"]]
            if part_of(e, group) != part:
                continue
            item = {k: points(e[k], pivot) for k in ("from", "to")}
            item["name"] = e["name"]
            if any(group["rotation"]):
                assert group["rotation"] == [10, 0, 0]
                item["rotation"] = dict(origin=points(group["origin"], pivot), axis="x", angle=10)
            if group["name"] in ("Deck lantern", "Canopy lantern", *lamps):
                item.update(shade=False, light_emission=15)
            faces = item["faces"] = {}
            for side, face in e["faces"].items():
                i = face["texture"]
                if i is None:
                    continue
                tex = d["textures"][i]
                key = prefix + Path(tex["name"]).stem
                if str(i) not in textures:
                    textures[str(i)] = "harbor:" + key
                    write("textures/" + key + ".png", base64.b64decode(tex["source"].split(",")[1]))
                    if tex["height"] > tex["uv_height"]:
                        write("textures/" + key + ".png.mcmeta", dict(animation=dict(
                            frametime=tex["frame_time"], interpolate=tex["frame_interpolate"])))
                uv = [v*16/tex[dim] for v, dim in zip(face["uv"], ["uv_width","uv_height"]*2)]
                faces[side] = dict(texture="#"+str(i), uv=uv)
                if face.get("rotation"):
                    faces[side]["rotation"] = face["rotation"]
            if part in ("left", "right"):
                assert tuple(e["origin"]) == pivot
                wheel_rotation(item, e.get("rotation", [0])[0])
            elements.append(item)
        if ship in LARGE and part != "flag" and not (ship == "ocean_explorer" and part == "sail"):
            write(f"items/rig/ship/{ship}/{part}.json",
                  dict(model=dict(type="minecraft:model", model="harbor:"+prefix+part)))
        textures["particle"] = next(iter(textures.values()))
        write("models/" + prefix + part + ".json", dict(textures=textures, elements=elements))


if __name__ == "__main__":
    generate(Path(sys.argv[1]), Path(sys.argv[2]), *sys.argv[3:])
