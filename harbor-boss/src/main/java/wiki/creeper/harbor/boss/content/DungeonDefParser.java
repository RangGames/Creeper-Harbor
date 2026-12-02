package wiki.creeper.harbor.boss.content;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.DungeonDef.Elite;
import wiki.creeper.harbor.boss.content.DungeonDef.Entry;
import wiki.creeper.harbor.boss.content.DungeonDef.FishDrop;
import wiki.creeper.harbor.boss.content.DungeonDef.Loot;
import wiki.creeper.harbor.boss.content.DungeonDef.Objective;
import wiki.creeper.harbor.boss.content.DungeonDef.Room;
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
                    "loot");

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
        List<Room> rooms = rooms(node);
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
                loot(node, ctx));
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

    private static List<Room> rooms(YamlNode node) {
        List<Room> rooms = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        List<YamlNode> list = node.list("rooms");
        for (int i = 0; i < list.size(); i++) {
            YamlNode r = list.get(i);
            r.allowOnly(
                    Set.of("id", "name", "structure", "objective", "seconds", "waves", "elite"));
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
            if (objective.endsWithChest() != last) {
                r.error(
                        last
                                ? "마지막 방의 objective는 elite 또는 treasure여야 합니다 (보물 상자)"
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
                            elite));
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
