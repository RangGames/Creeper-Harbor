"""Check every talk objective in assembled Play and Lobby content."""

import sys
from collections import Counter
from pathlib import Path

from verify_lessons import index, read


def verify(play, lobby):
    counts = Counter()
    ids = set()
    for root in (play, lobby):
        messages = read(root / "messages_ko.yml")
        npcs = index(root, "npcs")
        dialogs = index(root, "dialogs")

        def lookup(path):
            value = messages
            for key in path.split("."):
                value = value[key]
            assert isinstance(value, str) and value.strip(), path

        for qid, q in index(root, "quests").items():
            if bool(q.get("lobby")) != (root == lobby):
                continue
            assert qid not in ids, qid
            ids.add(qid)
            for obj in q["objectives"]:
                if obj.get("type") != "talk":
                    continue
                npc, key = obj["target"], obj["key"]
                assert npc in npcs, (qid, npc)
                if root == lobby:
                    # ReoIntro handles the greeting. PlazaLessons confirms opened counters.
                    counters = {"naru": "furniture", "lua": "pearl", "mone": "wardrobe", "ian": "pass"}
                    handlers = {("quest/region/plaza_" + name, "npc/plaza_" + name, action)
                                for name, action in counters.items()}
                    handlers.update({("quest/region/reo_meet", "npc/reo", "greet"),
                                     ("quest/region/reo_tools", "npc/reo", "tools")})
                    assert (qid, npc, key) in handlers, (qid, npc, key)
                    counts["lobby"] += 1
                    continue
                if node := obj.get("node"):
                    dialog = dialogs[npcs[npc]["dialog"]]
                    nodes = dialog["nodes"]
                    assert any(choice.get("goto") == node and qid in str(choice)
                               for branch in nodes.values() for choice in branch.get("options", [])), qid
                    options = nodes[node]["options"]
                    assert any("quest:talk" in x.get("actions", []) for x in options), qid
                    for option in options:
                        lookup(option["label"])
                    for branch in [node, *(x["goto"] for x in options if "goto" in x)]:
                        for page in nodes[branch]["pages"]:
                            lookup(page)
                    counts["puzzle"] += 1
                    continue
                lesson = qid.startswith("quest/region/lesson_")
                if lesson:
                    scene = messages["quest_lesson"][qid[20:]][key]
                else:
                    _, group, name = qid.split("/")
                    scene = messages["quest_scene"]["quest"].get(group, {}).get(name, {}).get(key)
                    if scene is None:
                        # A last conversation at the recipient already triggers the ending.
                        assert q["type"] == "main" and obj == q["objectives"][-1], (qid, key)
                        assert npc == q["end_npc"] and not q.get("cutscene"), qid
                        lookup("quest_exchange." + qid.replace("/", ".") + ".ending")
                        counts["closing"] += 1
                        continue
                for part in ("line", "a", "b"):
                    assert scene[part].strip(), (qid, key, part)
                for side in "ab":
                    reply = scene.get("reply_" + side, "").strip()
                    retry = scene.get("retry_" + side, "").strip()
                    assert bool(reply) != bool(retry), (qid, key, side)
                    assert not retry or (lesson and key == "home"), (qid, key)
                assert any(scene.get("reply_" + side) for side in "ab"), (qid, key)
                counts["scene"] += 1
    print(len(ids), "quests", sum(counts.values()), "talk objectives", dict(counts))


if __name__ == "__main__":
    verify(*map(Path, sys.argv[1:]))
