"""Check assembled Play and Lobby content: python verify_lessons.py PLAY LOBBY (PyYAML)."""

import math
import sys
from pathlib import Path

import yaml


def read(path):
    return yaml.load(path.read_text(encoding="utf-8-sig"), Loader=getattr(yaml, "CSafeLoader", yaml.SafeLoader))


def index(root, stem):
    files = [root / (stem + ".yml"), *sorted((root / stem).glob("*.yml"))]
    return {row["id"]: row for file in files if file.is_file() for row in read(file)}


def verify(play, lobby):
    quests = index(play, "quests")
    lessons = {k[20:]: v for k, v in quests.items() if k.startswith("quest/region/lesson_")}
    npcs = index(play, "npcs")
    dialogs = index(play, "dialogs")
    questions = read(play / "messages_ko.yml")["quest_lesson"]
    assert set(lessons) == set(questions)
    assert set(npcs) == {v["start_npc"] for v in lessons.values()}
    for npc in npcs.values():
        assert "quest:list" in str(dialogs[npc["dialog"]]), npc["id"]
    for key, row in lessons.items():
        home = row["objectives"][-1]
        assert home["type"] == "talk" and home["key"] == "home"
        assert row["start_npc"] == row["end_npc"] == home["target"]
        assert row["repeat"] == "none" and row["objectives_mode"] == "sequence"
        required = row["requires"]["quests"]
        assert sum(quests[q]["type"] == "main" for q in required) == 1, key
        assert all(quests[q]["type"] == "main" or q.startswith("quest/region/lesson_")
                   for q in required), key
        options = set(questions[key]["home"])
        assert options - {"line", "a", "b"} in ({"reply_a", "retry_b"}, {"reply_b", "retry_a"}), key
        assert {"line", "a", "b"} <= options
        for obj in row["objectives"]:
            if obj["type"] == "talk":
                assert obj["target"] in npcs
    # Daon's intermediate exchange must not fall back to automatic talk progress.
    knots = lessons["1_10_knots"]
    ask, catch, home = knots["objectives"]
    assert ask["type"] == "talk" and ask["target"] == ask["waypoint"] == "npc/post"
    assert catch["type"] == "catch" and catch["count"] == 1 and home["target"] == "npc/bawi"
    scene = questions["1_10_knots"][ask["key"]]
    assert all(scene[k].strip() for k in ("line", "a", "b", "reply_a", "reply_b"))
    assert not {"retry_a", "retry_b"}.intersection(scene)
    # Only a direct narrative handoff should gate another lesson. Other lessons can overlap.
    links = {
        "2_06_soup": "2_05_echo",
        "3_09_frame": "3_08_reef",
        "3_13_dish": "1_05_fire",
        "4_10_fair": "4_05_bid",
    }
    for name, lesson in lessons.items():
        prior = [k[20:] for k in lesson["requires"]["quests"] if k.startswith("quest/region/lesson_")]
        assert prior == ([links[name]] if name in links else []), (name, prior)
    assert set(links) <= lessons.keys()
    assert "quest/region/bawi_gather" in quests["quest/region/shore_intro"]["requires"]["quests"]
    plaza = [q for q in index(lobby, "quests").values() if q["id"].startswith("quest/region/plaza_")]
    assert {n for n in index(lobby, "npcs") if n.startswith("npc/plaza_")} == {q["start_npc"] for q in plaza}
    assert len(plaza) == 4 and all(q["lobby"] for q in plaza)
    print(f"{len(npcs)} Play NPCs, {len(lessons)} lessons, {len(plaza)} plaza counters")
    curve = read(play / "balance.yml")["jobs"]["exp_formula"]

    def need(level):
        step = curve["round"]
        return sum(step * math.floor(curve["coef"] * i ** curve["exp"] / step + 0.5) for i in range(1, level))

    # Count only one-time rewards. Ignore field EXP, job rewards and older regional quests.
    # Skip timed activities, donations, gifts and NPCs with conditional availability.
    skip = {"2_08_token", "2_09_reeds", "3_08_reef", "3_09_frame", "3_11_rumor",
            "3_13_dish", "5_08_vault", "8_01_light"}
    mains = {k: q for k, q in quests.items() if q["type"] == "main"}
    done = set()
    xp = 0
    gates = []
    while mains:
        ready = [k for k, q in mains.items() if set(q.get("requires", {}).get("quests", [])) <= done]
        assert len(ready) == 1, ready
        key = ready[0]
        row = mains.pop(key)
        level = row.get("requires", {}).get("level", 0)
        for obj in row["objectives"]:
            if obj["type"] == "job_level":
                level = max(level, obj["count"])
        if level:
            print(f"{key}: Lv.{level} {xp} / {need(level)}")
            assert xp >= need(level)
            gates.append(level)
            if level in (30, 60):
                xp = need(level)  # Discard even the permitted one-level overflow.
        done.add(key)
        xp += row["rewards"].get("exp", 0)
        # Resolve independent branches in any file order. Never count a reward twice.
        while True:
            ready = [q for name, q in lessons.items()
                     if name not in skip and q["id"] not in done
                     and set(q["requires"]["quests"]) <= done and not q["requires"].get("flags")]
            if not ready:
                break
            for lesson in ready:
                done.add(lesson["id"])
                xp += lesson["rewards"]["exp"]
    assert gates == [5, 12, 20, 30, 40, 50, 60]


if __name__ == "__main__":
    verify(*map(Path, sys.argv[1:]))
