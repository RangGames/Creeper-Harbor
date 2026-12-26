"""Rebuild the shared native advancement catalog from the gameplay server's content.

Usage: python harbor-tools/scripts/achievement_catalog.py --gameplay <content> --lobby <content> [--check]
The optional gameplay quests are intentionally absent from the lobby's quest loader.
Only public names and completion IDs belong in the shared achievement list.
"""

import argparse
import json
import re
from collections import Counter, defaultdict
from pathlib import Path

import yaml
from achievement_activities import append_activities, plain, read

ROOT = Path(__file__).resolve().parents[2]
BEGIN_TABS = "  # --- Generated tabs"
BEGIN_STEPS = "  # --- Generated achievements"
REGIONS = {
    "harbor": ("잔잔한 만", "oak_boat", "sandstone"),
    "swamp": ("이끼 강과 늪지", "lily_pad", "moss_block"),
    "coral_isles": ("산호 군도", "brain_coral", "prismarine"),
    "lava_lake": ("용암 호수", "magma_cream", "nether_bricks"),
    "frost_fjord": ("서리 협만", "snowball", "packed_ice"),
    "ash_trench": ("잿빛 해구", "echo_shard", "deepslate_tiles"),
    "void_sea": ("공허의 바다", "ender_pearl", "purpur_block"),
}
TABS = {
    "requests": ("게시판 의뢰", "일일·주간 의뢰와 수집 의뢰를 한 번씩 완료한 기록", "writable_book", "birch_planks"),
    "errands": ("주민 심부름", "부둣가의 부탁부터 항해 수첩까지, 주민에게 보고한 일", "leather", "spruce_planks"),
    "lessons": ("항구 실습", "각 장에서 배운 기술을 직접 써 본 기록", "brush", "stripped_oak_log"),
    "kitchen": ("여관의 주방", "직접 만든 요리와 여관 주문 기록", "cooked_salmon", "bricks"),
    "workshop": ("제작과 제련", "낚시 장비와 통발, 미끼를 제작하고 연장을 다듬은 기록", "anvil", "stone_bricks"),
    "skills": ("어부의 기술", "공통 기술과 직업별 기술에 물비늘을 투자한 기록", "enchanted_book", "bookshelf"),
    "people": ("항구의 인연", "직접 만난 주민과 선물, 친해진 정도를 기록한다", "poppy", "oak_planks"),
    "community": ("부두와 교류", "부두를 꾸미고 다른 어부들과 함께한 일", "bell", "dark_oak_planks"),
    "chronicle": ("항구 연대기", "각 장의 조각과 항구에서 얻은 칭호", "clock", "chiseled_stone_bricks"),
}
for code, (name, icon, bg) in REGIONS.items():
    TABS["sea_" + code] = (name, name + "의 물고기를 도감에 등록하고 주민들의 연작을 완성한다", icon, bg)


def grouped(folder):
    return {p.stem: read(p) for p in sorted(folder.glob("*.yml"))}


def line(item):
    return "  - " + json.dumps(item, ensure_ascii=False) + "\n"


def build(game, lobby, original):
    source = original.split(BEGIN_STEPS)[0].rstrip() + "\n"
    header, base = source.split("\nachievements:\n")
    header = header.split(BEGIN_TABS)[0].rstrip()
    core = yaml.load("achievements:\n" + base, Loader=yaml.CSafeLoader)["achievements"]
    items = {a["id"]: a for part in grouped(game / "items").values() for a in part}
    data = []
    chains = {}
    groups = defaultdict(list)
    ids = {a["id"] for a in core}
    current = {a["objective"].get("target"): a["id"] for a in core if a["objective"].get("type") == "quest"}

    def add(
        key,
        tab,
        name,
        description,
        icon,
        typ,
        target="any",
        count=1,
        *,
        chain=None,
        parent=None,
        model=None,
        frame="task",
        hidden=False,
        **conditions,
    ):
        if key in ids or not re.fullmatch("[a-z0-9_]{1,40}", key):
            raise ValueError("Duplicate or invalid achievement: " + key)
        ids.add(key)
        if chain:
            parent = chains.get((tab, chain), parent)
            chains[tab, chain] = key
        obj = dict(type=typ, target=target, **conditions)
        if count != 1:
            obj["count"] = count
        if typ == "practice":
            obj["text"] = description
        row = {
            "id": key,
            "tab": tab,
            "title": plain(name),
            "description": plain(description),
            "icon": icon if ":" in icon else "minecraft:" + icon,
            "objective": obj,
        }
        if model:
            row["model"] = model
        if parent:
            row["parent"] = parent
        if frame != "task":
            row["frame"] = frame
        if hidden:
            row["hidden"] = True
        data.append(row)
        return key

    def milestones(tab, prefix, kind, target, icon, template, steps, parent=None, **conditions):
        for i, (count, name) in enumerate(steps):
            add(
                f"{prefix}_{count}",
                tab,
                name,
                template.format(n=f"{count:,}"),
                icon,
                kind,
                target,
                count,
                chain=prefix,
                parent=parent,
                frame="goal" if i > 0 and i == len(steps) - 1 else "task",
                **conditions,
            )

    def flag(tab, key, name, description, icon, **kwargs):
        return add("log_" + key.replace("/", "_"), tab, name, description, icon, "flag", key, **kwargs)

    def finish(tab, group, name, text, icon, parent=None, frame="goal"):
        count = len(groups[group])
        if not count:
            raise ValueError("Empty group " + group)
        add(
            "all_" + group,
            tab,
            name,
            text.format(n=count),
            icon,
            "set",
            "set/" + group,
            count,
            frame=frame,
            parent=parent,
        )

    # Every quest gets one stable entry, including the previously shipped chapter finales.
    quests = grouped(game / "quests")
    core_titles = {plain(row["title"]) for row in core if row["tab"] == "story"}
    for filename, rows in quests.items():
        for i, q in enumerate(rows):
            target = q["id"]
            kind = q["type"]
            if target in current:
                continue
            key = "q_" + target.removeprefix("quest/").replace("/", "_")
            short = target.rsplit("/", 1)[1]
            title = plain(q["name"])
            desc = f"「{title}」 퀘스트를 완료한다"
            frame = "task"
            parent = None
            typ = "quest" if filename in ("commissions", "job", "main", "main_late", "region") else "network_quest"
            if short.startswith("tale_"):
                region, _ = short[5:].rsplit("_", 1)
                label = q["description"][0]
                series, position = label.split(" · ")[-1].rsplit(" ", 1)
                part, length = map(int, position.split("/"))
                if region == "cinder":
                    region = "lava_lake"
                tab, chain, icon = "sea_" + region, "tale" + series, "feather"
                desc = f"「{series}」 {part}/{length}화 · {title} 완료"
                if part == length:
                    frame, icon = "goal", "written_book"
                groups["tales_" + region].append(key)
            elif kind == "main":
                tab, chain, icon = "story", str(q["chapter"]), "lantern"
                if q["chapter"] > 0:
                    parent = "story_ch" + str(q["chapter"] - 1)
                desc = f"메인 {q['chapter']}장 · {title} 완료"
                if title in core_titles:
                    title = f"{q['chapter']}장 · {title}"
            elif kind in ("daily", "weekly", "collect"):
                tab, chain, icon = (
                    "requests",
                    kind + str(i // 7),
                    {"daily": "paper", "weekly": "clock", "collect": "item_frame"}[kind],
                )
                desc = "게시판에서 「" + title + "」 의뢰를 완료한다"
                groups[kind].append(key)
            elif kind == "job":
                tab, chain, icon = "growth", "job", "experience_bottle"
            elif short.startswith("lesson_"):
                tab, chain, icon = "lessons", short.split("_")[1], "brush"
                desc = "실습 · " + desc
            else:
                tab, chain, icon = "errands", filename + str(i // 7), "map"
            add(key, tab, title, desc, icon, typ, target, chain=chain, parent=parent, frame=frame)
            current[target] = key
    # The plaza and departure tutorial live only on the lobby.
    for file, rows in grouped(lobby / "quests").items():
        for q in rows:
            target = q["id"]
            if target in current:
                continue
            if not q.get("lobby"):
                raise ValueError("Unexpected lobby-only quest: " + target)
            key = "q_" + target.removeprefix("quest/").replace("/", "_")
            name = plain(q["name"])
            add(
                key,
                "lessons",
                name,
                f"로비 광장 · 「{name}」 퀘스트 완료",
                "paper",
                "lobby_quest",
                target,
                chain="plaza" if file == "plaza_lessons" else "reo",
            )
            current[target] = key
    for code, (name, _, _) in REGIONS.items():
        finish(
            "sea_" + code,
            "tales_" + code,
            name + "의 이야기꾼",
            name + " 연작 {n}화를 모두 완료한다",
            "writable_book",
            frame="challenge",
        )
    for k, name in [("daily", "오늘 할 일"), ("weekly", "일주일의 약속"), ("collect", "전시실의 빈칸")]:
        finish(
            "requests",
            k,
            name,
            {"daily": "일일", "weekly": "주간", "collect": "수집"}[k] + " 의뢰 {n}종을 모두 한 번 이상 완료한다",
            "gold_ingot",
        )

    # The runtime filters unreleased fish from this complete manifest before registration.
    fish = sorted((f for v in grouped(game / "fish").values() for f in v), key=lambda f: f[False])
    grades = {
        "common": "일반",
        "uncommon": "고급",
        "rare": "희귀",
        "epic": "영웅",
        "legendary": "전설",
        "mythic": "신화",
    }
    for f in fish:
        region = f["region"].split("/")[1]
        no = f[False]  # YAML 1.1 reads the unquoted 'no' key as False.
        tab = "sea_" + region
        name = f["name"]
        label = grades[f["grade"]]
        desc = f"{REGIONS[region][0]} · {label} 어종을 누적 도감에 등록한다"
        if f.get("release_only"):
            desc = f"{label} · 방류 전용 어종을 누적 도감에 등록한다"
        add(
            "fish_" + f["id"].split("/")[1],
            tab,
            f"#{no:03} {name}",
            desc,
            "cod",
            "species",
            f["id"],
            model=f["model"],
            chain="fish" + f["grade"] + str(no // 10),
            frame="goal" if f["grade"] in ("legendary", "mythic") else "task",
            hidden=f["grade"] == "mythic",
        )

    recipes = read(game / "recipes.yml")
    seen = {
        "item/food/clam_soup": "life_soup",
        "item/food/herb_octopus": "mudflat_kitchen",
        "item/material/glow_ink_sac": "life_ink",
    }
    for i, r in enumerate(recipes):
        target = r["result"]
        food = r["station"] == "cooking"
        group = "menu" if food else "tools"
        if target in seen:
            groups[group].append(seen[target])
            continue
        item = items[target]
        name = plain(item["name"])
        place = {"cooking": "여관 주방", "workshop": "작업대", "shipyard": "조선소"}[r["station"]]
        key = add(
            "make_" + r["id"].split("/")[1],
            "kitchen" if food else "workshop",
            name,
            f"{place}에서 「{name}」 제작",
            item["base_item"],
            "cook" if food else "craft",
            target,
            model=item.get("model"),
            chain=r["category"] + str(i // 7),
        )
        groups[group].append(key)
    finish("kitchen", "menu", "메뉴판의 마지막 줄", "주방 요리 {n}종을 한 번씩 만든다", "cake", frame="challenge")
    finish(
        "workshop",
        "tools",
        "주문 제작 받습니다",
        "작업대와 조선소에서 제작품 {n}종을 모두 만든다",
        "smithing_table",
        frame="challenge",
    )
    for node in read(game / "skill_tree.yml"):
        key = node["id"].replace("/", "_")
        name = plain(node["name"])
        branch = node["tree"]
        label = {
            "common": "공통",
            "explore": "탐험",
            "collect": "수집",
            "produce": "생산",
            "economy": "경제",
            "capstone": "궁극기",
        }[branch.split("_")[0]]
        add(
            key,
            "skills",
            name,
            f"{label} 기술 「{name}」에 물비늘을 투자한다",
            "enchanted_book" if branch == "capstone" else "prismarine_crystals",
            "skill",
            node["id"],
            chain=branch,
            frame="goal" if branch == "capstone" else "task",
        )
    for p in read(game / "chronicle.yml")["pieces"]:
        key = flag(
            "chronicle",
            "chronicle/" + p["id"],
            p["name"],
            f"{p['chapter']}장 연대기 조각 「{p['name']}」 획득",
            p["icon"],
            chain="pieces",
        )
        groups["pieces"].append(key)
    finish(
        "chronicle",
        "pieces",
        "일곱 조각의 진실",
        "연대기 조각 {n}개를 모두 모은다",
        "writable_book",
        frame="challenge",
    )

    people = read(game / "npcs.yml") + [p for v in grouped(game / "npcs").values() for p in v]
    known_people = {p["id"] for p in people}
    for person in read(lobby / "npcs.yml") + [p for v in grouped(lobby / "npcs").values() for p in v]:
        if person["id"] not in known_people:
            people.append(person)
    for i, person in enumerate(people):
        short = person["id"].split("/")[1]
        title = plain(person["name"])
        place = "" if person["id"] in known_people else "로비 광장에서 "
        label = title if not place else "광장 · " + title
        add(
            "meet_" + short,
            "people",
            label,
            f"{place}「{title}」에게 직접 말을 건다",
            "name_tag",
            "activity",
            "meet/" + short,
            chain="people" + str(i // 6),
        )
        if person.get("gifts") and person["id"] in known_people:
            add(
                "bond_" + short,
                "people",
                title + "의 단골",
                f"「{title}」 호감도 2단계 달성",
                "poppy",
                "affinity",
                person["id"],
                2,
                parent="meet_" + short,
            )
    append_activities(game, items, REGIONS, add, milestones, flag)

    tabs = header + "\n\n" + BEGIN_TABS + "\n"
    for key, (name, desc, icon, bg) in TABS.items():
        tabs += line(
            {
                "id": key,
                "title": name,
                "description": desc,
                "icon": "minecraft:" + icon,
                "background": "minecraft:block/" + bg,
            }
        )
    by_name = Counter((row["tab"], plain(row["title"])) for row in core + data)
    repeated = [key for key, count in by_name.items() if count > 1]
    if repeated:
        raise ValueError("Duplicate titles within a tab: " + str(repeated))
    out = tabs + "\nachievements:\n" + base + "\n" + BEGIN_STEPS + "\n"
    for row in data:
        if row["tab"] not in TABS and row["tab"] not in {a["tab"] for a in core}:
            raise ValueError(row["tab"])
        out += line(row)
    for key, members in groups.items():
        if len(members) != len(set(members)):
            raise ValueError(key)
    print("Manifest:", len(ids), dict(Counter(a["tab"] for a in core + data)))
    return out


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    parser.add_argument("--gameplay", type=Path, required=True)
    parser.add_argument("--lobby", type=Path, required=True)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    path = ROOT / "content/achievements.yml"
    old = path.read_text(encoding="utf-8")
    new = build(args.gameplay, args.lobby, old)
    if args.check:
        if new != old:
            raise SystemExit("Catalog out of date")
    else:
        path.write_text(new, encoding="utf-8", newline="\n")
