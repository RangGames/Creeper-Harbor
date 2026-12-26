"""Verify the assembled Play content and the first four voyages against live definitions."""

import re
import sys
from collections import Counter
from pathlib import Path

from verify_lessons import index, read


def verify(root):
    quests = index(root, "quests")
    npcs = index(root, "npcs")
    dialogs = index(root, "dialogs")
    messages = read(root / "messages_ko.yml")["journey"]
    regions = index(root / "world", "regions")
    recipes = index(root, "recipes")
    activities = {k: q for k, q in quests.items() if k.startswith("quest/region/journey_")}
    assert len(activities) == 25
    assert not any(k in activities for q in quests.values() if q["type"] in ("main", "job")
                   for k in q.get("requires", {}).get("quests", []))
    for key, q in activities.items():
        npc = q["start_npc"]
        assert q["type"] == "region" and q["repeat"] == "none" and npc == q["end_npc"]
        assert "quest:list" in str(dialogs[npcs[npc]["dialog"]]), key
        assert q["rewards"] == {"exp": 30}
        assert q["objectives_mode"] == "all"
        assert len({o["key"] for o in q["objectives"]}) == len(q["objectives"])
        for gate in q["requires"]["quests"]:
            assert re.fullmatch("quest/main/ch[1-4]_[a-z0-9_]+", gate) and gate in quests
        for item in q["objectives"]:
            assert item["type"] == "flag" and item["count"] == 1 and not item.get("server")
            assert item["target"].startswith(("journey/", "jobs/technique/"))
            if "waypoint" not in item:
                continue
            world, x, _, z = item["waypoint"].split(",")
            water = q["requires"]["flags"][0].split("/")[1]
            region = regions["region/" + water]
            assert index(root, "regions")["region/" + water]["world"] == world
            area = next(a for a in region["areas"] if a["id"] == item["target"].split("/")[1])
            (left, top), _, (right, bottom), _ = area["bounds"]
            assert left < int(x) < right and top < int(z) < bottom, item
    assert len(set(re.findall(r"여정 길 ([a-z0-9_]+)", str(messages)))) >= 10
    for target in re.findall(r"여정 길 ([a-z0-9_]+)", str(messages)):
        assert "quest/region/" + target in quests, target
    for kind in ("storm", "ghost_ship", "migration", "tournament", "special"):
        assert "sea_" + kind in messages["hint"]
    for kind in ("harbor", "swamp", "coral_isles", "lava_lake"):
        for fish in read(root / "fish" / (kind + ".yml")):
            for group in ("area", "time", "weather", "moon"):
                assert set(fish.get(group, ())) <= messages["water"].keys(), fish["id"]
    for tale, target in (("harbor_027", "journey/prices"), ("swamp_068", "journey/workshop"),
                         ("coral_isles_012", "journey/carbon"), ("lava_lake_064", "item/bait/gunpowder_paste")):
        q = quests["quest/region/tale_" + tale]
        assert any(item["target"] == target for item in q["objectives"])
    starters = {"moss_pilot_intro": "swamp", "coral_pilot_intro": "coral_isles", "tale_cinder_001": "lava_lake"}
    for name, water in starters.items():
        requires = quests["quest/region/" + name]["requires"]
        assert "visited/" + water in requires["flags"]
        assert "quest/main/" + {"swamp": "ch2_swamp_path", "coral_isles": "ch3_coral_invite",
                                "lava_lake": "ch4_into_the_nether"}[water] not in requires.get("quests", [])
    assert sum(q["rewards"]["gold"] for k, q in quests.items() if re.match("quest/region/lesson_3_0[1-7]_", k)) == 6070
    assert read(root / "balance.yml")["jobs"]["advance_cost"][2] == 15000
    for key, price in {"gunpowder_paste": 50, "coral_carbon_rod": 6000, "heatproof_rod": 8000,
                       "summon_wreck_moray": 5000, "summon_flame_king_carp": 5000}.items():
        assert recipes["recipe/" + key]["gold"] == price
    ship = index(root / "world", "ships")["ship/icebreaker"]
    assert ship["price"] == 25000
    assert ship["craft"] == {"gold":15000,"oak_planks":35,"iron_ingot":12,"coral_fragment":1}
    # Test the complete dependency graph, independent of the order in which YAML was loaded.
    pending = {key:set(q.get("requires", {}).get("quests", [])) for key, q in quests.items()}
    seen = set()
    while pending:
        layer = {key for key, req in pending.items() if req <= seen}
        assert layer, list(pending)[:10]
        seen.update(layer)
        for key in layer:
            pending.pop(key)
    print(len(seen), "quest definitions,", len(activities), "journey practices,", len(npcs), "NPCs")
    print(Counter(item["target"] for q in activities.values() for item in q["objectives"]))


if __name__ == "__main__":
    verify(Path(sys.argv[1]))
