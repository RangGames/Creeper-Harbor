"""Milestones tied to in-game events, flags and durable records."""

import re

import yaml


def read(file):
    return yaml.load(file.read_text(encoding="utf-8"), Loader=yaml.CSafeLoader)


def plain(s):
    return re.sub(r"<[^>]*>", "", s).strip()


def append_activities(game, items, regions, add, milestones, flag):
    # Permanent records use committed events. The amount describes actions unless noted.
    milestones(
        "fishing",
        "casts",
        "activity",
        "activity/cast",
        "fishing_rod",
        "찌를 물에 {n}회 띄운다",
        [(10, "물결 열 번"), (500, "손에 밴 캐스팅"), (5000, "지지 않는 찌")],
    )
    milestones(
        "fishing",
        "rod_more",
        "catch",
        "any",
        "cod_bucket",
        "낚싯대로 물고기 {n}마리 낚기",
        [
            (10, "첫 바구니"),
            (50, "한나절의 손맛"),
            (250, "단골 낚시터"),
            (500, "묵직해진 어망"),
            (2500, "매일의 물때"),
            (10000, "만 번의 손맛"),
        ],
        parent="first_catch",
    )
    milestones(
        "fishing",
        "rarity",
        "catch",
        "grade:uncommon+",
        "tropical_fish",
        "고급 이상 물고기 {n}마리 낚기",
        [(1, "낯선 비늘"), (100, "고급 어종 감별사")],
        parent="first_catch",
    )
    milestones(
        "fishing",
        "rare_more",
        "catch",
        "grade:rare+",
        "prismarine_shard",
        "희귀 이상 물고기 {n}마리 낚기",
        [(10, "희귀한 조우"), (100, "희귀 어종 연구가")],
        parent="first_rare",
    )
    milestones(
        "fishing",
        "epic_more",
        "catch",
        "grade:epic+",
        "heart_of_the_sea",
        "영웅 이상 물고기 {n}마리 낚기",
        [(10, "바다의 귀빈"), (50, "별빛이 담긴 그물")],
        parent="first_epic",
    )
    milestones(
        "fishing",
        "size",
        "catch",
        "any",
        "spyglass",
        "길이 100cm 이상인 물고기를 {n}마리 낚는다",
        [(1, "줄자가 모자라"), (20, "미터 단위의 손맛")],
        size_min=100,
    )
    milestones(
        "fishing",
        "stars",
        "catch",
        "any",
        "golden_apple",
        "품질 ★5 물고기를 {n}마리 낚는다",
        [(10, "수협의 눈도장"), (100, "별 다섯의 기준")],
        parent="quality_5",
        quality_min=5,
    )
    milestones(
        "fishing",
        "freedom",
        "release",
        "any",
        "water_bucket",
        "물고기 {n}마리를 방류한다",
        [(10, "다음 물때에 만나"), (100, "더 넓은 수조"), (500, "바다의 보호자")],
        parent="release_first",
    )
    milestones(
        "codex",
        "patron",
        "donate",
        "any",
        "axolotl_bucket",
        "수족관에 물고기 {n}마리를 기증한다",
        [(10, "유리 너머의 이웃"), (100, "전시실 명예회원"), (500, "해양 재단")],
        parent="donate_first",
    )
    milestones(
        "codex",
        "personal_best",
        "activity",
        "activity/record",
        "name_tag",
        "기존 개인 기록보다 큰 물고기로 {n}회 경신",
        [(1, "어제의 나를 넘어"), (20, "기록지의 덧글"), (100, "계속 자라는 눈금")],
    )
    milestones(
        "codex",
        "server_best",
        "activity",
        "activity/server_record",
        "golden_helmet",
        "서버 기록을 {n}회 세운다",
        [(1, "오늘의 최대어"), (10, "명예의 전당 단골")],
    )
    for count in (25, 50, 75, 100):
        add(
            "season_book_" + str(count),
            "codex",
            f"계절의 표본첩 · {count}%",
            "한 시즌의 도감 달성률 " + str(count) + "% 도달",
            "book",
            "collection",
            "any",
            count,
            scope="season",
            chain="season",
            frame="goal" if count == 100 else "task",
        )
    for code, (name, icon, _) in regions.items():
        tab = "sea_" + code
        if code == "harbor":
            add(
                "visit_harbor",
                "voyage",
                "닻을 올리기 전",
                "크리퍼 항구 해역에 들어간다",
                "oak_boat",
                "visit",
                "region/harbor",
            )
        milestones(
            tab,
            "local_" + code,
            "catch",
            "region/" + code,
            icon,
            name + "에서 낚싯대로 물고기 {n}마리 낚기",
            [(1, name + "의 첫 입질"), (50, name + "의 단골"), (300, name + "의 베테랑")],
        )
        milestones(
            tab,
            "coast_" + code,
            "chart_percent",
            "region/" + code,
            "filled_map",
            name + " 해도 {n}% 이상 밝히기",
            [(25, "해안선 따라"), (75, "먼바다의 눈금"), (95, "해도의 끝")],
        )
        milestones(
            tab,
            "exhibit_" + code,
            "donate",
            "region/" + code,
            "glass",
            name + " 출신 물고기를 수족관에 {n}마리 기증하기",
            [(1, "이 바다의 표본"), (25, "고향을 닮은 수조")],
        )
    for s in read(game / "world/ships.yml"):
        ship = s["id"].split("/")[1]
        name = plain(s["name"])
        add(
            "launch_" + ship,
            "voyage",
            name + " 진수",
            f"「{name}」 선박을 직접 소환한다",
            "oak_boat",
            "activity",
            s["id"],
            chain="ships",
        )
    for ident, label, desc, icon in [
        ("journey/flight", "구름 아래 항구", "비행선에 탑승해 목적지로 출발한다", "feather"),
        ("journey/map", "병 속의 단서", "낚시로 보물 지도를 얻는다", "map"),
        ("journey/survey", "측량사의 자", "해도 탐사 안내를 따라 미탐사 구역을 밝힌다", "spyglass"),
        ("journey/school", "물결을 따라", "이동 어장에서 찌를 띄운다", "tropical_fish"),
        ("journey/hidden", "남들이 모르는 자리", "숨은 어장에서 찌를 띄운다", "ender_eye"),
        ("journey/placed", "부표를 띄우고", "통발을 바다에 설치한다", "barrel"),
        ("journey/baited", "먹이를 기다리는 통발", "설치한 통발에 미끼를 넣는다", "leather"),
        ("journey/quench", "차가운 물 한 통", "제련 연습에서 담금질을 마친다", "water_bucket"),
        ("journey/crew", "동행을 찾아서", "동행 게시판이나 선단 목록·깃발을 확인한다", "cyan_banner"),
        ("journey/plot", "나의 작은 선착장", "본인 또는 이웃의 부두 구역에 들어간다", "oak_door"),
        ("journey/title", "내 이름 앞에", "칭호를 장착한다", "name_tag"),
    ]:
        tab = (
            "community"
            if ident.endswith(("crew", "plot"))
            else "chronicle"
            if ident.endswith("title")
            else "workshop"
            if ident.endswith("quench")
            else "voyage"
        )
        flag(tab, ident, label, desc, icon, chain="training")
    stops = read(game / "messages_ko.yml")["world"]["ocean"]
    for stop in ("west_cove", "river_bend", "palm_island", "lonely_isle", "seal_rock", "smoke_isle"):
        name = plain(stops[stop])
        flag("voyage", "voyage/paid/" + stop, "기항지 · " + name, name + " 교역 보상 받기", "chest", chain="trade")
    milestones(
        "voyage",
        "sail",
        "practice",
        "ship",
        "oak_boat",
        "선박을 {n}회 소환한다",
        [(1, "밧줄을 풀고"), (25, "다시 출항"), (100, "닻 내릴 새 없이")],
    )
    milestones(
        "voyage",
        "dig",
        "practice",
        "treasure",
        "brush",
        "보물 지도를 따라 보물 {n}회 발굴하기",
        [(1, "모래에 묻힌 비밀"), (10, "낡은 지도의 주인"), (50, "보물 사냥꾼")],
    )
    milestones(
        "voyage",
        "flotsam",
        "activity",
        "activity/flotsam",
        "barrel",
        "해상 부유물에서 보물 {n}회 회수",
        [(1, "파도 위의 소포"), (30, "떠다니는 창고")],
    )
    milestones(
        "harbor_life",
        "trap",
        "practice",
        "trap",
        "barrel",
        "물고기가 든 통발을 {n}회 수확한다",
        [(1, "부표가 흔들린다"), (10, "아침마다 한 바퀴"), (100, "통발 어장주")],
    )
    milestones(
        "harbor_life",
        "crab",
        "red_crab",
        "any",
        "shears",
        "뜰채로 빨간 꽃게 {n}마리 잡기",
        [(1, "옆걸음 대결"), (10, "집게를 조심해"), (100, "갯벌의 명수")],
    )
    milestones(
        "harbor_life",
        "gathered",
        "gather",
        "any",
        "iron_hoe",
        "채집을 {n}회 완료한다",
        [(25, "갈퀴 자국"), (100, "재료 꾸러미"), (500, "갯벌과 숲 사이")],
        parent="life_gather",
    )
    for i, key in enumerate(
        ("herb", "berry", "seaweed", "abalone", "urchin", "potato", "brown_mushroom", "onion", "cabbage", "tomato")
    ):
        vanilla = key in ("potato", "brown_mushroom")
        target = ("minecraft:" if vanilla else "item/material/") + key
        item = items.get(target, {})
        name = plain(item.get("name", "감자" if key == "potato" else "갈색 버섯"))
        extra = key in ("onion", "cabbage", "tomato")
        add(
            "harvest_" + key,
            "harbor_life",
            "채집 · " + name,
            "채집으로 「" + name + "」 획득",
            item.get("base_item", target),
            "activity" if extra else "gather",
            "vegetable/" + key if extra else target,
            model=item.get("model"),
            chain="forage" + str(i // 5),
        )
    for i, key in enumerate(
        [
            "coconut",
            "fiber",
            "coral",
            "shell",
            "cap",
            "spore",
            "key",
            "coin",
            "moonstone",
            "herb",
            "basalt",
            "ember",
            "tablet",
            "relic",
            "star",
            "dust",
        ]
    ):
        item = items["item/islet/" + key]
        name = plain(item["name"])
        add(
            "islet_" + key,
            "voyage",
            "무인도 · " + name,
            "무인도에서 「" + name + "」 채집",
            item["base_item"],
            "activity",
            "islet/" + key,
            model=item.get("model"),
            chain="islet" + str(i // 4),
        )
    titles = {row["id"]: row for row in read(game / "titles.yml")}
    for k, icon in [
        ("islet_scout", "compass"),
        ("islet_atlas", "map"),
        ("islet_angler", "fishing_rod"),
        ("chronicle_keeper", "book"),
        ("swamp_master", "lily_pad"),
        ("promise_witness", "feather"),
        ("lighthouse_keeper", "lantern"),
        ("inn_regular", "bowl"),
        ("fortune_teller", "nautilus_shell"),
    ]:
        entry = titles["title/" + k]
        label = plain(entry["name"])
        add(
            "badge_" + k,
            "chronicle",
            "칭호 · " + label,
            plain(entry["source_hint"]) + " · 「" + label + "」 칭호 획득",
            icon,
            "title",
            entry["id"],
            chain="honors_" + str(int(k.startswith("islet_"))),
        )
    for key, tab, objective, subject, item, text, stages in [
        (
            "craftwork",
            "workshop",
            "craft",
            "any",
            "crafting_table",
            "요리를 제외한 제작품을 {n}개 만든다",
            [(10, "만드는 즐거움"), (100, "단골 장인")],
        ),
        (
            "meal",
            "kitchen",
            "eat",
            "any",
            "bowl",
            "항구 요리를 {n}개 먹는다",
            [(10, "빈 그릇이 열 개"), (100, "항구 미식가")],
        ),
        (
            "serve",
            "kitchen",
            "inn_order",
            "any",
            "cooked_cod",
            "여관에 요리를 {n}회 납품한다",
            [(10, "여관의 점심시간"), (50, "소문난 주방장"), (200, "한 상 더!")],
        ),
        (
            "market",
            "harbor_life",
            "sell",
            "any",
            "emerald",
            "물고기를 어시장에 {n}회 판매한다",
            [(10, "새벽 시장"), (100, "시장이 열리면"), (500, "경매인의 장부")],
        ),
        (
            "auction",
            "harbor_life",
            "auction_buy",
            "any",
            "gold_nugget",
            "경매장에서 물품을 {n}회 구매한다",
            [(10, "눈썰미 좋은 손님"), (50, "마지막 입찰")],
        ),
        (
            "listing",
            "harbor_life",
            "activity",
            "activity/list",
            "paper",
            "경매장에 물품을 {n}회 등록한다",
            [(1, "판매자 데뷔"), (25, "매대가 모자라")],
        ),
        (
            "present",
            "people",
            "practice",
            "gift",
            "poppy",
            "주민에게 선물을 {n}회 건넨다",
            [(1, "작은 마음"), (20, "취향을 묻다"), (100, "마을의 이웃")],
        ),
        (
            "purchase",
            "harbor_life",
            "practice",
            "purchase",
            "gold_ingot",
            "상점에서 물품을 {n}회 구매한다",
            [(1, "첫 영수증"), (50, "시장 나들이")],
        ),
        (
            "like",
            "community",
            "activity",
            "activity/like",
            "pink_dye",
            "다른 부두에 좋아요를 {n}회 남긴다",
            [(1, "좋은 이웃"), (10, "부두 감상가")],
        ),
        (
            "build",
            "community",
            "activity",
            "activity/furnish",
            "oak_stairs",
            "가구를 {n}회 설치한다",
            [(1, "첫 가구"), (25, "가구 배치의 달인")],
        ),
        (
            "friend",
            "community",
            "activity",
            "activity/friend",
            "cookie",
            "친구 목록에 친구가 한 명 이상 있다",
            [(1, "친구가 생겼어요")],
        ),
        (
            "fleet",
            "community",
            "activity",
            "activity/fleet",
            "cyan_banner",
            "선단원으로 선단 메뉴를 {n}회 연다",
            [(1, "한 깃발 아래")],
        ),
        (
            "party",
            "community",
            "activity",
            "activity/party",
            "lead",
            "두 명 이상의 파티에서 물고기 {n}마리 낚기",
            [(1, "친구와 나란히"), (50, "한배를 탄 낚시꾼")],
        ),
        (
            "boss_total",
            "bosses",
            "boss",
            "any",
            "trident",
            "보스를 {n}회 토벌한다",
            [(5, "발밑이 흔들려도"), (10, "열 번의 귀환"), (50, "바다의 파수꾼"), (100, "백전의 선장")],
        ),
        (
            "capstone",
            "skills",
            "activity",
            "activity/capstone",
            "nether_star",
            "직업 궁극기를 {n}회 사용한다",
            [(1, "결정적인 한 수"), (30, "손에 익은 비기")],
        ),
        (
            "quests",
            "story",
            "quest",
            "any",
            "writable_book",
            "의뢰를 포함한 퀘스트를 {n}회 완료한다",
            [(10, "열 번째 부탁"), (50, "항구 해결사"), (200, "두꺼운 일지"), (500, "오백 번의 대답")],
        ),
    ]:
        milestones(tab, key, objective, subject, item, text, stages)
    for n in [5, 15, 20, 25, 35, 40, 45, 55, 60, 65]:
        add(
            "level_" + str(n),
            "growth",
            f"성장 일지 · Lv.{n}",
            f"어부 레벨 {n} 달성",
            "experience_bottle",
            "job_level",
            count=n,
            chain="level",
        )
    for key, name, desc, icon, tab in [
        ("repair", "흠집 하나 없이", "수리 비용을 지불한다", "anvil", "workshop"),
        ("forge", "가열 중", "제련에 비용을 사용한다", "blast_furnace", "workshop"),
        ("rod_enchant", "공방의 불빛", "낚싯대 인챈트 비용을 지불한다", "amethyst_shard", "workshop"),
        ("trap_slot_expand", "넓어진 어장", "통발 설치 한도를 확장한다", "barrel", "workshop"),
        ("housing_decor", "첫 인테리어", "부두 상점에서 장식 자재를 구매한다", "oak_planks", "community"),
        ("housing_expand", "넓어진 부두", "부두 확장 비용을 지불한다", "oak_fence", "community"),
        ("ship_purchase", "선주가 되다", "선박 구입 비용을 지불한다", "oak_boat", "voyage"),
        ("ship_upgrade", "맞춤 개조", "선박 개조 비용을 지불한다", "iron_ingot", "voyage"),
        ("sea_trade", "바닷길 상인", "해상 교역 대금을 받는다", "gold_ingot", "voyage"),
        ("tournament_reward", "대회 시상대", "대회 보상금을 받는다", "golden_helmet", "fishing"),
        ("dungeon_reward", "왕궁의 전리품", "던전 보상금을 받는다", "golden_sword", "bosses"),
    ]:
        add("receipt_" + key, tab, name, desc, icon, "activity", "receipt/" + key, chain="receipts")

    for tool, name, item in [("rod", "낚싯대", "fishing_rod"), ("net", "뜰채", "shears")]:
        for rank in range(1, 11):
            key = f"forge_{tool}_{rank}"
            add(
                key,
                "workshop",
                f"{name} 강화 +{rank}",
                f"모루에서 {name}를 +{rank}단계로 직접 강화한다",
                item,
                "activity",
                "forge/" + tool + "_" + str(rank),
                chain="forge_" + tool,
                frame="challenge" if rank == 10 else "goal" if rank == 5 else "task",
            )
    for flag_id, name, description, icon, tab in [
        ("calendar", "항구 소식통", "이벤트 달력을 열어 일정을 확인한다", "clock", "harbor_life"),
        ("cargo", "짐을 싣고", "선박의 화물칸을 연다", "chest", "voyage"),
        ("yard", "선박 도면", "조선소에서 선박 메뉴를 연다", "oak_boat", "voyage"),
        ("gallery", "내 어획 전시실", "어획 전시를 둘러본다", "painting", "codex"),
        ("sample", "섬의 표본", "무인도에서 채집하거나 낚시 표본을 얻는다", "nautilus_shell", "voyage"),
    ]:
        flag(tab, "journey/" + flag_id, name, description, icon, chain="journey")
