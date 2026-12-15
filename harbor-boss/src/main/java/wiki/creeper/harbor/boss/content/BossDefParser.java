package wiki.creeper.harbor.boss.content;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.content.BossDef.Arena;
import wiki.creeper.harbor.boss.content.BossDef.ArenaMode;
import wiki.creeper.harbor.boss.content.BossDef.ArenaStructure;
import wiki.creeper.harbor.boss.content.BossDef.Deck;
import wiki.creeper.harbor.boss.content.BossDef.Drop;
import wiki.creeper.harbor.boss.content.BossDef.Goal;
import wiki.creeper.harbor.boss.content.BossDef.Hp;
import wiki.creeper.harbor.boss.content.BossDef.Hull;
import wiki.creeper.harbor.boss.content.BossDef.Loot;
import wiki.creeper.harbor.boss.content.BossDef.Part;
import wiki.creeper.harbor.boss.content.BossDef.PartyRule;
import wiki.creeper.harbor.boss.content.BossDef.PatternDef;
import wiki.creeper.harbor.boss.content.BossDef.PhaseDef;
import wiki.creeper.harbor.boss.content.BossDef.Presentation;
import wiki.creeper.harbor.boss.content.BossDef.Slot;
import wiki.creeper.harbor.boss.content.BossDef.Summon;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.BossId;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.rig.Vec3;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Parses one bosses/*.yml entry into a {@link BossDef} (docs 20 10.3). */
final class BossDefParser {

    private BossDefParser() {}

    private static final HarborId PLACEHOLDER = HarborId.parse("boss/invalid");
    private static final Set<String> FIELDS =
            Set.of(
                    "id",
                    "name",
                    "type",
                    "goal",
                    "region",
                    "story",
                    "arena",
                    "party",
                    "hp",
                    "time_limit",
                    "rig",
                    "rig_scale",
                    "parts",
                    "hull",
                    "phases",
                    "patterns",
                    "fish",
                    "loot",
                    "summon",
                    "presentation",
                    "fx",
                    "mechanic");

    static BossDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(FIELDS);
        HarborId rawId = node.require("id").flatMap(n -> n.asId(BossId.PREFIX)).orElse(PLACEHOLDER);
        BossType type = node.enumValue("type", BossType.class).orElse(BossType.INTRO);
        Goal goal = node.get("goal").flatMap(n -> n.asEnum(Goal.class)).orElse(Goal.CAPTURE);
        RegionId region = new RegionId(HarborId.parse("region/harbor"));
        Optional<YamlNode> regionNode = node.require("region");
        if (regionNode.isPresent()) {
            Optional<HarborId> r = regionNode.get().asId(RegionId.PREFIX);
            if (r.isPresent()) {
                region = new RegionId(r.get());
                ctx.ref("region", r.get(), regionNode.get().pos());
            }
        }
        Arena arena = parseArena(node, type);
        PartyRule party = parseParty(node, type);
        Hp hp = parseHp(node);
        int timeLimit = node.integer("time_limit", 0, 0, 7200);
        RigId rig = new RigId(HarborId.parse("rig/invalid"));
        Optional<YamlNode> rigNode = node.require("rig");
        if (rigNode.isPresent()) {
            Optional<HarborId> r = rigNode.get().asId(RigId.PREFIX);
            if (r.isPresent()) {
                rig = new RigId(r.get());
                ctx.ref("rig", r.get(), rigNode.get().pos());
            }
        }
        double rigScale = node.number("rig_scale", 1.0);
        if (rigScale <= 0) {
            node.error("rig_scale은 0보다 커야 합니다");
            rigScale = 1.0;
        }
        List<Part> parts = parseParts(node);
        Hull hull = parseHull(node);
        List<PatternDef> patterns = BossPatternParser.parsePatterns(node);
        BossDef.FxTheme fx = parseTheme(node);
        List<PhaseDef> phases = BossPhaseParser.parsePhases(node, patterns, fx);
        FishId fish = null;
        Optional<YamlNode> fishNode = node.get("fish");
        if (fishNode.isPresent()) {
            Optional<HarborId> f = fishNode.get().asId(FishId.PREFIX);
            if (f.isPresent()) {
                fish = new FishId(f.get());
                ctx.ref("fish", f.get(), fishNode.get().pos());
            }
        }
        boolean story = node.bool("story", false);
        Loot loot = parseLoot(node, ctx);
        Summon summon = parseSummon(node, ctx);
        Presentation presentation = parsePresentation(node, ctx);
        BossMechanic mechanic =
                node.get("mechanic").map(m -> BossMechanic.parse(m, patterns)).orElse(null);
        if (mechanic != null
                && (mechanic.kind() == BossMechanic.Kind.TILT
                        || mechanic.kind() == BossMechanic.Kind.SPIN)
                && !arena.moving()) {
            node.error("mechanic " + mechanic.kind().key() + "는 arena.moving: true 경기장에만 씁니다");
        }
        if (arena.mode() == ArenaMode.WORLD && type != BossType.WORLD) {
            node.error("arena.mode: world는 type: world 보스만 쓸 수 있습니다");
        }
        if (type == BossType.WORLD && arena.mode() != ArenaMode.WORLD) {
            node.error("월드 보스는 arena.mode: world여야 합니다");
        }
        return new BossDef(
                new BossId(rawId),
                node.string("name"),
                type,
                goal,
                region,
                story,
                arena,
                party,
                hp,
                timeLimit,
                rig,
                rigScale,
                parts,
                hull,
                phases,
                patterns,
                fish,
                loot,
                summon,
                presentation,
                fx,
                mechanic);
    }

    /** Boss shader theme ({@code fx:}, proposed). */
    private static BossDef.FxTheme parseTheme(YamlNode node) {
        return node.get("fx")
                .map(f -> theme(f, BossDef.FxTheme.DEFAULT))
                .orElse(BossDef.FxTheme.DEFAULT);
    }

    /** A theme block; unset fields keep {@code d} (also a counter stage's {@code fx:}). */
    static BossDef.FxTheme theme(YamlNode fn, BossDef.FxTheme d) {
        fn.allowOnly(Set.of("primary", "secondary", "warning", "mist", "aura", "grade"));
        double grade = fn.number("grade", d.grade());
        if (grade < 0 || grade > 1) {
            fn.error("grade는 0~1이어야 합니다");
            grade = d.grade();
        }
        return new BossDef.FxTheme(
                color(fn, "primary", d.primary()),
                color(fn, "secondary", d.secondary()),
                color(fn, "warning", d.warning()),
                fn.bool("mist", d.mist()),
                fn.bool("aura", d.aura()),
                grade);
    }

    /** "#rrggbb" color field, or the default when absent. */
    static int color(YamlNode node, String field, int def) {
        Optional<String> raw = node.optString(field);
        if (raw.isEmpty()) {
            return def;
        }
        String s = raw.get();
        if (!s.matches("#[0-9a-fA-F]{6}")) {
            node.error(field + "는 \"#rrggbb\" 색이어야 합니다: '" + s + "'");
            return def;
        }
        return Integer.parseInt(s.substring(1), 16);
    }

    private static Arena parseArena(YamlNode node, BossType type) {
        Optional<YamlNode> a = node.require("arena");
        if (a.isEmpty()) {
            return new Arena(
                    ArenaMode.FIELD,
                    "harbor_main",
                    List.of(new Slot(Vec3.ZERO, 16)),
                    new Deck(Vec3.ZERO, Vec3.ZERO, null, List.of(), List.of()),
                    null,
                    false);
        }
        YamlNode arena = a.get();
        arena.allowOnly(Set.of("mode", "world", "slots", "deck", "radius", "structure", "moving"));
        ArenaMode mode = arena.enumValue("mode", ArenaMode.class).orElse(ArenaMode.FIELD);
        List<Slot> slots = new ArrayList<>();
        for (YamlNode s : arena.list("slots")) {
            s.allowOnly(Set.of("center", "radius"));
            double radius = s.number("radius", 16);
            if (radius < 4 || radius > 256) {
                s.error("radius는 4~256이어야 합니다: " + radius);
            }
            slots.add(
                    new Slot(
                            s.get("center").map(BossDefParser::vec).orElseGet(() -> required(s)),
                            radius));
        }
        if (slots.isEmpty() && mode == ArenaMode.DUNGEON) {
            // The dungeon room gives the place; one nominal slot keeps slot lookups valid
            slots.add(new Slot(Vec3.ZERO, arena.number("radius", 24)));
        } else if (slots.isEmpty()) {
            arena.error("slots가 하나 이상 있어야 합니다");
            slots.add(new Slot(Vec3.ZERO, 16));
        }
        if (mode == ArenaMode.WORLD && slots.size() != 1) {
            arena.error("월드 경기장은 슬롯이 하나여야 합니다");
        }
        Deck deck = new Deck(new Vec3(0, 1, 0), new Vec3(0, 0, -12), null, List.of(), List.of());
        Optional<YamlNode> d = arena.get("deck");
        if (d.isPresent()) {
            YamlNode dn = d.get();
            dn.allowOnly(Set.of("spawn", "boss", "wheel", "repair", "gun"));
            List<Vec3> repair = new ArrayList<>();
            for (YamlNode r : dn.list("repair")) {
                repair.add(vec(r));
            }
            List<Vec3> gun = new ArrayList<>();
            for (YamlNode g : dn.list("gun")) {
                gun.add(vec(g));
            }
            deck =
                    new Deck(
                            dn.get("spawn").map(BossDefParser::vec).orElse(new Vec3(0, 1, 0)),
                            dn.get("boss").map(BossDefParser::vec).orElse(new Vec3(0, 0, -12)),
                            dn.get("wheel").map(BossDefParser::vec).orElse(null),
                            List.copyOf(repair),
                            List.copyOf(gun));
        }
        if (type == BossType.WORLD && mode != ArenaMode.WORLD) {
            arena.error("월드 보스 경기장은 mode: world");
        }
        ArenaStructure structure = null;
        Optional<YamlNode> st = arena.get("structure");
        if (st.isPresent()) {
            YamlNode sn = st.get();
            sn.allowOnly(Set.of("file", "origin"));
            String file = sn.string("file", "");
            if (!file.matches("[a-z0-9_]+(/[a-z0-9_]+)*")) {
                sn.error("file은 content/structures/ 아래 경로여야 합니다 (확장자 없이): '" + file + "'");
            } else if (mode == ArenaMode.WORLD || mode == ArenaMode.DUNGEON) {
                sn.error("structure는 field·instance 경기장에만 씁니다");
            } else {
                structure =
                        new ArenaStructure(
                                file, sn.get("origin").map(BossDefParser::vec).orElse(Vec3.ZERO));
            }
        }
        boolean moving = arena.bool("moving", false);
        if (moving && structure == null) {
            arena.error("moving은 structure가 있는 경기장에만 씁니다");
            moving = false;
        }
        return new Arena(
                mode,
                arena.string("world", "harbor_main"),
                List.copyOf(slots),
                deck,
                structure,
                moving);
    }

    private static PartyRule parseParty(YamlNode node, BossType type) {
        Optional<YamlNode> p = node.get("party");
        if (p.isEmpty()) {
            return type == BossType.WORLD ? new PartyRule(1, 1000, 10) : new PartyRule(1, 10, 1);
        }
        YamlNode party = p.get();
        party.allowOnly(Set.of("min", "max", "base"));
        int limit = type == BossType.WORLD ? 1000 : 10;
        int min = party.integer("min", 1, 1, limit);
        int max = party.integer("max", min, 1, limit);
        int base = party.integer("base", min, 1, limit);
        if (min > max) {
            party.error("party.min이 max보다 큽니다");
        }
        if (base < min || base > max) {
            party.error("party.base는 min~max 사이여야 합니다");
        }
        return new PartyRule(min, max, base);
    }

    private static Hp parseHp(YamlNode node) {
        Optional<YamlNode> h = node.require("hp");
        if (h.isEmpty()) {
            return new Hp(1, -1);
        }
        YamlNode hp = h.get();
        hp.allowOnly(Set.of("base", "per_player_rate"));
        double base = hp.number("base");
        if (base <= 0) {
            hp.error("hp.base는 0보다 커야 합니다");
            base = 1;
        }
        double rate = hp.number("per_player_rate", -1);
        if (rate > 5) {
            hp.error("per_player_rate가 너무 큽니다: " + rate);
        }
        return new Hp(base, rate);
    }

    private static List<Part> parseParts(YamlNode node) {
        List<Part> parts = new ArrayList<>();
        Set<String> ids = new HashSet<>();
        for (YamlNode p : node.list("parts")) {
            p.allowOnly(Set.of("id", "bone", "weakpoint", "armor"));
            String id = p.string("id");
            if (!ids.add(id)) {
                p.error("부위 ID가 겹칩니다: " + id);
            }
            boolean weak = p.bool("weakpoint", false);
            boolean armor = p.bool("armor", false);
            if (weak && armor) {
                p.error("weakpoint와 armor를 같이 쓸 수 없습니다");
            }
            parts.add(new Part(id, p.string("bone", id), weak, armor));
        }
        if (parts.isEmpty()) {
            node.error("parts(판정 부위)가 하나 이상 있어야 합니다");
        }
        if (parts.size() > BossDef.MAX_HIT_PARTS) {
            node.error("판정 부위는 " + BossDef.MAX_HIT_PARTS + "개 이하여야 합니다: " + parts.size());
        }
        return List.copyOf(parts);
    }

    private static Hull parseHull(YamlNode node) {
        Optional<YamlNode> h = node.get("hull");
        if (h.isEmpty()) {
            return new Hull(100, 10);
        }
        YamlNode hull = h.get();
        hull.allowOnly(Set.of("max", "repair_per_action"));
        return new Hull(
                hull.integer("max", 100, 1, 100_000),
                hull.integer("repair_per_action", 10, 1, 100_000));
    }

    private static Loot parseLoot(YamlNode node, ParseContext ctx) {
        Optional<YamlNode> l = node.get("loot");
        if (l.isEmpty()) {
            return new Loot(List.of(), 0, 0, List.of(), 0, null, null, List.of());
        }
        YamlNode loot = l.get();
        loot.allowOnly(
                Set.of(
                        "drops",
                        "gold",
                        "top_bonus",
                        "pity_after",
                        "participation",
                        "title",
                        "cosmetics"));
        List<Drop> drops = new ArrayList<>();
        for (YamlNode d : loot.list("drops")) {
            drops.add(parseDrop(d, ctx));
        }
        List<Drop> top = new ArrayList<>();
        for (YamlNode d : loot.list("top_bonus")) {
            top.add(parseDrop(d, ctx));
        }
        long goldMin = -1;
        long goldMax = -1;
        Optional<YamlNode> g = loot.get("gold");
        if (g.isPresent()) {
            g.get().allowOnly(Set.of("min", "max"));
            goldMin = g.get().longValue("min", 0);
            goldMax = g.get().longValue("max", goldMin);
            if (goldMin < 0 || goldMax < goldMin) {
                g.get().error("gold는 0 ≤ min ≤ max여야 합니다");
            }
        }
        Drop participation = loot.get("participation").map(d -> parseDrop(d, ctx)).orElse(null);
        HarborId title = null;
        Optional<YamlNode> t = loot.get("title");
        if (t.isPresent()) {
            Optional<HarborId> id = t.get().asId("title/");
            if (id.isPresent()) {
                title = id.get();
                ctx.ref("title", id.get(), t.get().pos());
            }
        }
        int pityAfter = loot.integer("pity_after", 0, 0, 1000);
        if (pityAfter > 0 && drops.stream().noneMatch(Drop::pity)) {
            loot.error("pity_after가 있으면 pity: true인 드롭이 하나 이상 있어야 합니다");
        }
        return new Loot(
                List.copyOf(drops),
                goldMin,
                goldMax,
                List.copyOf(top),
                pityAfter,
                participation,
                title,
                parseCosmetics(loot, ctx));
    }

    private static List<BossDef.CosmeticDrop> parseCosmetics(YamlNode loot, ParseContext ctx) {
        List<BossDef.CosmeticDrop> out = new ArrayList<>();
        for (YamlNode c : loot.list("cosmetics")) {
            c.allowOnly(Set.of("cosmetic", "chance"));
            double chance = c.number("chance", 1.0);
            if (chance <= 0 || chance > 1) {
                c.error("chance는 0~1 사이여야 합니다");
            }
            c.require("cosmetic")
                    .ifPresent(
                            n ->
                                    n.asId("cosmetic/")
                                            .ifPresent(
                                                    id -> {
                                                        ctx.ref("cosmetic", id, n.pos());
                                                        out.add(
                                                                new BossDef.CosmeticDrop(
                                                                        id, chance));
                                                    }));
        }
        return List.copyOf(out);
    }

    private static Drop parseDrop(YamlNode d, ParseContext ctx) {
        d.allowOnly(Set.of("item", "chance", "count", "pity"));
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
        int min = 1;
        int max = 1;
        Optional<YamlNode> count = d.get("count");
        if (count.isPresent()) {
            if (count.get().isList()) {
                List<YamlNode> range = count.get().asList();
                if (range.size() != 2) {
                    count.get().error("count는 숫자 또는 [최소, 최대]");
                } else {
                    min = range.get(0).asInt();
                    max = range.get(1).asInt();
                }
            } else {
                min = count.get().asInt();
                max = min;
            }
        }
        if (min < 1 || max < min || max > 64) {
            d.error("count는 1 ≤ 최소 ≤ 최대 ≤ 64여야 합니다");
            min = 1;
            max = Math.max(1, Math.min(64, max));
        }
        return new Drop(item, chance, min, max, d.bool("pity", false));
    }

    private static @Nullable Summon parseSummon(YamlNode node, ParseContext ctx) {
        Optional<YamlNode> s = node.get("summon");
        if (s.isEmpty()) {
            return null;
        }
        YamlNode summon = s.get();
        summon.allowOnly(Set.of("item", "cooldown"));
        Optional<YamlNode> itemNode = summon.require("item");
        if (itemNode.isEmpty()) {
            return null;
        }
        Optional<HarborId> id = itemNode.get().asId(ItemId.PREFIX);
        if (id.isEmpty()) {
            return null;
        }
        ctx.ref("item", id.get(), itemNode.get().pos());
        return new Summon(new ItemId(id.get()), summon.integer("cooldown", 600, 0, 86_400));
    }

    private static Presentation parsePresentation(YamlNode node, ParseContext ctx) {
        Optional<YamlNode> p = node.get("presentation");
        if (p.isEmpty()) {
            return new Presentation(null, null, null, null, true);
        }
        YamlNode pres = p.get();
        pres.allowOnly(Set.of("intro", "outro", "music", "roar", "announce"));
        HarborId outro = null;
        Optional<YamlNode> o = pres.get("outro");
        if (o.isPresent()) {
            Optional<HarborId> id = o.get().asId("cutscene/");
            if (id.isPresent()) {
                outro = id.get();
                ctx.ref("cutscene", id.get(), o.get().pos());
            }
        }
        return new Presentation(
                pres.optString("intro").orElse(null),
                outro,
                pres.optString("music").orElse(null),
                pres.optString("roar").orElse(null),
                pres.bool("announce", true));
    }

    private static Vec3 vec(YamlNode node) {
        List<YamlNode> xyz = node.asList();
        if (xyz.size() != 3) {
            node.error("[x, y, z] 세 값이어야 합니다");
            return Vec3.ZERO;
        }
        return new Vec3(xyz.get(0).asDouble(), xyz.get(1).asDouble(), xyz.get(2).asDouble());
    }

    private static Vec3 required(YamlNode node) {
        node.error("필수 필드 'center'가 없습니다");
        return Vec3.ZERO;
    }
}
