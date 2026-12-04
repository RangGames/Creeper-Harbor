package wiki.creeper.harbor.boss.content;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.DungeonDef.Affix;
import wiki.creeper.harbor.boss.content.DungeonDef.Elite;
import wiki.creeper.harbor.boss.content.DungeonDef.Entry;
import wiki.creeper.harbor.boss.content.DungeonDef.FishDrop;
import wiki.creeper.harbor.boss.content.DungeonDef.Loot;
import wiki.creeper.harbor.boss.content.DungeonDef.Objective;
import wiki.creeper.harbor.boss.content.DungeonDef.Room;
import wiki.creeper.harbor.boss.content.DungeonDef.Step;
import wiki.creeper.harbor.boss.content.DungeonDef.StepKind;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Parses one dungeons/*.yml entry into a {@link DungeonDef}. */
final class DungeonDefParser {

    private DungeonDefParser() {}

    private static final HarborId PLACEHOLDER = HarborId.parse("dungeon/invalid");
    private static final Set<String> FIELDS =
            Set.of(
                    "id",
                    "name",
                    "region",
                    "world",
                    "entry",
                    "party",
                    "daily",
                    "time_limit",
                    "lives",
                    "requires",
                    "rooms",
                    "loot",
                    "layout",
                    "affixes",
                    "affixes_per_day");

    /** Structure path under content/structures/ (no extension). */
    static final String STRUCTURE_PATTERN = "[a-z0-9_]+(/[a-z0-9_]+)*";

    static DungeonDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(FIELDS);
        HarborId id =
                node.require("id").flatMap(n -> n.asId(DungeonDef.PREFIX)).orElse(PLACEHOLDER);
        RegionId region = new RegionId(HarborId.parse("region/harbor"));
        Optional<YamlNode> regionNode = node.require("region");
        if (regionNode.isPresent()) {
            Optional<HarborId> r = regionNode.get().asId(RegionId.PREFIX);
            if (r.isPresent()) {
                region = new RegionId(r.get());
                ctx.ref("region", r.get(), regionNode.get().pos());
            }
        }
        Entry entry = node.get("entry").map(DungeonDefParser::entry).orElse(null);
        int min = 1;
        int max = 4;
        Optional<YamlNode> party = node.get("party");
        if (party.isPresent()) {
            party.get().allowOnly(Set.of("min", "max"));
            min = party.get().integer("min", 1, 1, 10);
            max = party.get().integer("max", Math.max(min, 4), 1, 10);
            if (min > max) {
                party.get().error("party.min이 max보다 큽니다");
            }
        }
        List<ItemId> items = new ArrayList<>();
        List<String> flags = new ArrayList<>();
        Optional<YamlNode> requires = node.get("requires");
        if (requires.isPresent()) {
            YamlNode r = requires.get();
            r.allowOnly(Set.of("items", "flags"));
            for (YamlNode i : r.list("items")) {
                Optional<HarborId> item = i.asId(ItemId.PREFIX);
                if (item.isPresent()) {
                    items.add(new ItemId(item.get()));
                    ctx.ref("item", item.get(), i.pos());
                }
            }
            for (YamlNode f : r.list("flags")) {
                String flag = f.asString();
                if (!flag.matches("[a-z0-9_]+(/[a-z0-9_]+)*")) {
                    f.error("플래그 이름 형식이 틀렸습니다: " + flag);
                }
                flags.add(flag);
            }
        }
        List<Step> layout = layout(node);
        List<Room> rooms = rooms(node, !layout.isEmpty(), ctx);
        checkLayout(node, layout, rooms);
        List<Affix> affixes = affixes(node);
        return new DungeonDef(
                id,
                node.string("name"),
                region,
                node.string("world", "harbor_dungeon"),
                entry,
                min,
                max,
                node.integer("daily", 2, 1, 100),
                node.integer("time_limit", 1500, 60, 7200),
                node.integer("lives", 3, 1, 50),
                items,
                flags,
                rooms,
                loot(node, ctx),
                layout,
                affixes,
                node.integer("affixes_per_day", affixes.isEmpty() ? 0 : 2, 0, 5));
    }

    private static List<Step> layout(YamlNode node) {
        List<Step> out = new ArrayList<>();
        for (YamlNode s : node.list("layout")) {
            s.allowOnly(Set.of("pick", "shuffle", "branch"));
            List<String> keys = new ArrayList<>();
            StepKind kind = null;
            for (StepKind k : StepKind.values()) {
                if (s.has(k.key())) {
                    if (kind != null) {
                        s.error("layout 한 단계에는 pick·shuffle·branch 중 하나만 씁니다");
                    }
                    kind = k;
                    YamlNode v = s.get(k.key()).orElseThrow();
                    if (v.isList()) {
                        v.asList().forEach(g -> keys.add(g.asString()));
                    } else {
                        keys.add(v.asString());
                    }
                }
            }
            if (kind == null) {
                s.error("layout 단계에 pick·shuffle·branch가 필요합니다");
                continue;
            }
            if (kind == StepKind.PICK && keys.size() != 1) {
                s.error("pick은 그룹 하나만 받습니다");
            }
            if (kind == StepKind.BRANCH && keys.size() != 2) {
                s.error("branch는 그룹 두 개를 받습니다 (갈림길 두 갈래)");
            }
            out.add(new Step(kind, keys));
        }
        return out;
    }

    /**
     * Every layout group has rooms, rooms are not reused within one run, the last step ends with a
     * chest.
     */
    private static void checkLayout(YamlNode node, List<Step> layout, List<Room> rooms) {
        if (layout.isEmpty()) {
            return;
        }
        java.util.Map<String, Integer> need = new java.util.HashMap<>();
        for (Step s : layout) {
            for (String g : s.groups()) {
                need.merge(g, 1, Integer::sum);
            }
        }
        need.forEach(
                (group, count) -> {
                    long have = rooms.stream().filter(r -> r.group().equals(group)).count();
                    if (have < count) {
                        node.error(
                                "layout이 그룹 '"
                                        + group
                                        + "' 방을 "
                                        + count
                                        + "개 쓰는데 "
                                        + have
                                        + "개뿐입니다");
                    }
                });
        if (layout.getFirst().kind() == StepKind.BRANCH) {
            node.error("layout의 첫 단계는 갈림길(branch)일 수 없습니다 (입장할 방이 정해져 있어야 함)");
        }
        Step last = layout.getLast();
        if (last.kind() != StepKind.PICK) {
            node.error("layout의 마지막 단계는 pick이어야 합니다 (보물 상자가 있는 마지막 방)");
        } else {
            for (Room r : rooms) {
                if (r.group().equals(last.groups().getFirst()) && !r.objective().canEnd()) {
                    node.error("마지막 그룹의 방 " + r.id() + "은 elite·treasure·boss여야 합니다");
                }
            }
        }
    }

    private static @Nullable HarborId boss(YamlNode r, Objective objective, ParseContext ctx) {
        Optional<YamlNode> b = r.get("boss");
        if (objective != Objective.BOSS) {
            b.ifPresent(n -> n.error("boss는 objective: boss에서만 씁니다"));
            return null;
        }
        if (b.isEmpty()) {
            r.error("objective: boss에는 boss가 필요합니다");
            return null;
        }
        Optional<HarborId> id = b.get().asId("boss/");
        id.ifPresent(i -> ctx.ref("boss", i, b.get().pos()));
        return id.orElse(null);
    }

    private static List<Affix> affixes(YamlNode node) {
        List<Affix> out = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (YamlNode a : node.list("affixes")) {
            a.allowOnly(Set.of("id", "name", "tip", "reward"));
            String id = a.string("id");
            if (!DungeonDef.AFFIX_IDS.contains(id)) {
                a.error("모르는 변수입니다: " + id + " (" + String.join(", ", DungeonDef.AFFIX_IDS) + ")");
            }
            if (!ids.add(id)) {
                a.error("변수가 겹칩니다: " + id);
            }
            double reward = a.number("reward", 0.15);
            if (reward < 0 || reward > 2) {
                a.error("reward는 0~2여야 합니다");
            }
            out.add(new Affix(id, a.string("name"), a.string("tip", ""), reward));
        }
        return out;
    }

    private static Entry entry(YamlNode e) {
        e.allowOnly(Set.of("world", "x", "y", "z", "radius"));
        double radius = e.number("radius", 16);
        if (radius <= 0 || radius > 256) {
            e.error("entry.radius는 0~256이어야 합니다");
        }
        return new Entry(
                e.string("world", "harbor_main"),
                new Vec3(e.number("x"), e.number("y"), e.number("z")),
                radius);
    }

    private static List<Room> rooms(YamlNode node, boolean layout, ParseContext ctx) {
        List<Room> rooms = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        List<YamlNode> list = node.list("rooms");
        for (int i = 0; i < list.size(); i++) {
            YamlNode r = list.get(i);
            r.allowOnly(
                    Set.of(
                            "id",
                            "name",
                            "structure",
                            "objective",
                            "seconds",
                            "waves",
                            "elite",
                            "group",
                            "tip",
                            "bonus",
                            "icon",
                            "boss"));
            String id = r.string("id");
            if (!ids.add(id)) {
                r.error("방 ID가 겹칩니다: " + id);
            }
            String structure = r.string("structure");
            if (!structure.matches(STRUCTURE_PATTERN)) {
                r.error("structure는 content/structures/ 아래 경로(확장자 없이)여야 합니다: " + structure);
            }
            Objective objective =
                    r.enumValue("objective", Objective.class).orElse(Objective.EXPLORE);
            boolean last = i == list.size() - 1;
            // With a layout, chest rooms may also be bonus rooms in the middle (checkLayout)
            if (!layout && (last ? !objective.canEnd() : objective.endsWithChest())) {
                r.error(
                        last
                                ? "마지막 방의 objective는 elite·treasure·boss여야 합니다 (보물 상자)"
                                : "elite·treasure는 마지막 방에서만 쓸 수 있습니다");
            }
            @Nullable Elite elite = null;
            Optional<YamlNode> e = r.get("elite");
            if (objective == Objective.ELITE) {
                if (e.isEmpty()) {
                    r.error("objective: elite에는 elite가 필요합니다");
                } else {
                    YamlNode en = e.get();
                    en.allowOnly(Set.of("hp", "per_player", "add_interval", "max_adds"));
                    double hp = en.number("hp", 100);
                    if (hp <= 0 || hp > 2048) {
                        en.error("elite.hp는 0~2048이어야 합니다");
                    }
                    elite =
                            new Elite(
                                    hp,
                                    en.number("per_player", 0.5),
                                    en.integer("add_interval", 20, 0, 600),
                                    en.integer("max_adds", 3, 0, 16));
                }
            } else if (e.isPresent()) {
                e.get().error("elite는 objective: elite에서만 씁니다");
            }
            rooms.add(
                    new Room(
                            id,
                            r.string("name"),
                            structure,
                            objective,
                            r.integer("seconds", 45, 5, 600),
                            r.integer("waves", 2, 1, 10),
                            elite,
                            r.string("group", ""),
                            r.string("tip", ""),
                            r.number("bonus", 0),
                            r.string("icon", ""),
                            boss(r, objective, ctx)));
        }
        if (rooms.isEmpty()) {
            node.error("rooms가 하나 이상 있어야 합니다");
        }
        return rooms;
    }

    private static Loot loot(YamlNode node, ParseContext ctx) {
        Optional<YamlNode> l = node.get("loot");
        if (l.isEmpty()) {
            return new Loot(0, 0, List.of(), List.of());
        }
        YamlNode loot = l.get();
        loot.allowOnly(Set.of("gold", "drops", "fish"));
        long goldMin = 0;
        long goldMax = 0;
        Optional<YamlNode> g = loot.get("gold");
        if (g.isPresent()) {
            g.get().allowOnly(Set.of("min", "max"));
            goldMin = g.get().longValue("min", 0);
            goldMax = g.get().longValue("max", goldMin);
            if (goldMin < 0 || goldMax < goldMin) {
                g.get().error("gold는 0 ≤ min ≤ max여야 합니다");
                goldMax = Math.max(goldMin, 0);
            }
        }
        List<BossDef.Drop> drops = new ArrayList<>();
        for (YamlNode d : loot.list("drops")) {
            drops.add(drop(d, ctx));
        }
        List<FishDrop> fish = new ArrayList<>();
        for (YamlNode f : loot.list("fish")) {
            f.allowOnly(Set.of("fish", "chance"));
            Optional<YamlNode> fishNode = f.require("fish");
            Optional<HarborId> fid = fishNode.flatMap(n -> n.asId(FishId.PREFIX));
            double chance = f.number("chance", 1.0);
            if (chance <= 0 || chance > 1) {
                f.error("chance는 0~1 사이여야 합니다");
            }
            if (fid.isPresent() && fishNode.isPresent()) {
                ctx.ref("fish", fid.get(), fishNode.get().pos());
                fish.add(new FishDrop(new FishId(fid.get()), chance));
            }
        }
        return new Loot(goldMin, goldMax, drops, fish);
    }

    private static BossDef.Drop drop(YamlNode d, ParseContext ctx) {
        d.allowOnly(Set.of("item", "chance", "count"));
        ItemId item = new ItemId(HarborId.parse("item/invalid"));
        Optional<YamlNode> itemNode = d.require("item");
        if (itemNode.isPresent()) {
            Optional<HarborId> id = itemNode.get().asId(ItemId.PREFIX);
            if (id.isPresent()) {
                item = new ItemId(id.get());
                ctx.ref("item", id.get(), itemNode.get().pos());
            }
        }
        double chance = d.number("chance", 1.0);
        if (chance <= 0 || chance > 1) {
            d.error("chance는 0~1 사이여야 합니다");
        }
        int cmin = 1;
        int cmax = 1;
        Optional<YamlNode> count = d.get("count");
        if (count.isPresent()) {
            if (count.get().isList() && count.get().asList().size() == 2) {
                cmin = count.get().asList().get(0).asInt();
                cmax = count.get().asList().get(1).asInt();
            } else {
                cmin = count.get().asInt();
                cmax = cmin;
            }
        }
        if (cmin < 1 || cmax < cmin || cmax > 64) {
            d.error("count는 1 ≤ 최소 ≤ 최대 ≤ 64여야 합니다");
            cmin = 1;
            cmax = 1;
        }
        return new BossDef.Drop(item, chance, cmin, cmax, false);
    }
}
