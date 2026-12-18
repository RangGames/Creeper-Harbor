"""Read-only story audit. Run with Python 3.10+ and PyYAML, optionally passing a content directory."""
from pathlib import Path
import argparse
import yaml

parser = argparse.ArgumentParser(description=__doc__)
parser.add_argument("content", type=Path, nargs="?", default=Path(__file__).resolve().parents[2] / "content")
root = parser.parse_args().content.resolve()


def read(path):
    return yaml.safe_load((root / path).read_text(encoding="utf8"))


def index(paths):
    result = {}
    for path in paths:
        for row in read(path):
            require(row["id"] not in result, f"Duplicate ID {row['id']}")
            result[row["id"]] = row
    return result


def require(ok, description):
    if not ok:
        raise ValueError(description)


def inside(bounds, x, z):
    # Ray crossing for concave polygons, including points on the perimeter.
    odd = False
    for (a, b), (c, d) in zip(bounds, bounds[1:] + bounds[:1]):
        cross = (c - a) * (z - b) - (d - b) * (x - a)
        if not cross and min(a, c) <= x <= max(a, c) and min(b, d) <= z <= max(b, d):
            return True
        if (b > z) != (d > z) and x < a + (z - b) * (c - a) / (d - b):
            odd = not odd
    return odd


def coordinate(region, pos, description):
    world, x, _, z, *_ = pos.split(",")
    area = regions["region/" + region]
    require(world == area["world"] and inside(area["bounds"], float(x), float(z)),
            f"{description}: {pos} outside {region}")


def message(key):
    if key.startswith("cast."):
        current = messages
        for part in key.split("."):
            current = current[part]
        require(isinstance(current, str) and current.strip(), f"Empty message: {key}")


regions = index(["regions.yml"])
quests = index(sorted((root / "quests").glob("*.yml")))
fish = index(sorted((root / "fish").glob("*.yml")))
dialogs = index(sorted((root / "dialogs").glob("*.yml")))
films = index(sorted((root / "cutscenes").glob("*.yml")))
npcs = index(["npcs.yml", *sorted((root / "npcs").glob("*.yml"))])
messages = read("messages_ko.yml")

# Story locations returning to the harbor are intentional, including the hermit's hut.
points = dict(lighthouse="harbor", hut="harbor", wreck="coral_isles", depot="lava_lake",
              cave="frost_fjord", ruins="ash_trench", throne="ash_trench", heart="void_sea")
chapters = {2: "swamp", 3: "coral_isles", 4: "lava_lake", 5: "frost_fjord", 6: "ash_trench", 7: "void_sea"}
visited = set()
for key, quest in quests.items():
    for field in ("start_npc", "end_npc"):
        if field in quest:
            require(quest[field] in npcs, f"{key}: {field}")
    for obj in quest["objectives"]:
        kind = obj["type"]
        target = obj.get("target", "")
        if kind == "cutscene":
            require(target in films, key)
        if kind == "talk" and target.startswith("npc/"):
            require(target in npcs and obj.get("waypoint", target) == target, key)
        if quest["type"] != "main" or kind != "visit":
            continue
        if target.startswith("point:"):
            point = target.removeprefix("point:")
            coordinate(points[obj["key"]], point, key)
            require(obj["waypoint"] == point.rsplit(",", 1)[0], f"{key}: waypoint")
        else:
            area = chapters[quest["chapter"]]
            require(target == "region:region/" + area, f"{key}: {target}")
            visited.add(area)
            if "waypoint" in obj:
                coordinate(area, obj["waypoint"], key)
            required = regions["region/" + area].get("unlock", {}).get("level", 0)
            # Earlier chapters can impose the level gate through a prerequisite.
            gate = quest
            seen = set()
            while gate.get("requires", {}).get("level", 0) < required:
                require(gate["id"] not in seen, f"{key}: cyclic prerequisite")
                seen.add(gate["id"])
                previous = gate.get("requires", {}).get("quests", [])
                require(previous, f"{key}: missing level {required}")
                gate = quests[previous[0]]
require(visited == set(chapters.values()), "Missing chapter visit")
for area in visited:
    quest = quests[f"quest/region/{area}_journal"]
    require("visited/" + area in quest["requires"]["flags"], quest["id"])
    for obj in quest["objectives"]:
        if obj["type"] == "catch":
            require(fish[obj["target"]]["region"] == "region/" + area, quest["id"])

# Service characters have a greeting but no story memory branches.
services = {"npc/" + key for key in (
    "bay_smith", "moss_smith", "plaza_ian", "plaza_lua", "plaza_mone", "plaza_naru"
)}
actors = {n.split("/")[-1] for n in npcs if n not in services}
require(set(messages["cast"]) - {"film"} == actors, "Missing NPC lines")
for npc in npcs.values():
    dialog = dialogs[npc["dialog"]]
    nodes = dialog["nodes"]
    for entry in dialog["entries"]:
        require(entry["node"] in nodes, npc["id"])
    for name, node in nodes.items():
        for page in node["pages"]:
            message(page)
        for option in node.get("options", []):
            message(option["label"])
            if "goto" in option:
                require(option["goto"] in nodes, name)
            for action in option.get("actions", []):
                if isinstance(action, dict) and action["type"] == "cutscene:play":
                    require(action["id"] in films and action["after_node"] in nodes, name)
    if npc["id"] in services:
        require("greet" in nodes and nodes["greet"]["pages"], npc["id"])
        continue
    who = npc["id"].split("/")[-1]
    for branch in ("a", "b"):
        flag = f"cast/{who}/{branch}"
        require(any(opt.get("goto") == "answer_" + branch and any(
            isinstance(a, dict) and a.get("flag") == flag and a.get("type") == "flag:set"
            for a in opt.get("actions", [])) for opt in nodes["moment"]["options"]), flag)
        for entry in dialog["entries"]:
            if entry["node"] == "first_meet":
                continue
            require(any(opt.get("goto") == "remember_" + branch and
                        {"flag": flag} in opt.get("conditions", [])
                        for opt in nodes[entry["node"]]["options"]), flag)

for key, film in films.items():
    actors = set()
    for actor in film["actors"]:
        require(actor["id"] not in actors, key)
        actors.add(actor["id"])
        if "npc" in actor:
            require(actor["npc"] in npcs, key)
        ticks = [k["t"] for k in actor["path"]]
        require(ticks == sorted(set(ticks)) and 0 <= ticks[0] <= ticks[-1] <= film["duration"], key)
    end = 0
    for line in film["lines"]:
        message(line["text"])
        require("actor" not in line or line["actor"] in actors, key)
        require(end <= line["t"] and line["ticks"] > 0, f"{key}: subtitle overlap")
        end = line["t"] + line["ticks"]
        require(end <= film["duration"], key)
print(f"Checked {len(quests)} quests, {len(visited)} seas, {len(npcs)} NPCs and {len(films)} films")
