package wiki.creeper.harbor.quest.content;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Rewards ('11. Data Design' 2.6 + proposed title, hints, chronicle, job_advance).
 *
 * @param gold gold. -1 means the board request default (board.yml gold_by_region, based on the
 *     highest unlocked region)
 * @param mulbineul mulbineul. -1 means the board default (1 per daily/weekly request)
 * @param reputation reputation. -1 means the board default (0 for other types)
 * @param title title ID (Season TitleService)
 * @param chronicle piece-of-truth ID (chronicle.yml)
 * @param jobAdvance 2 or 3 means Jobs requestAdvance on the final turn-in (0 means none)
 * @param furniture furniture items (furniture/furniture.yml, Core FurnitureService, proposed)
 */
public record Rewards(
        long gold,
        long exp,
        long mulbineul,
        List<ItemReward> items,
        int reputation,
        List<AffinityReward> affinity,
        List<FlagReward> flags,
        @Nullable String title,
        List<HintReward> hints,
        @Nullable String chronicle,
        int jobAdvance,
        List<FurnitureReward> furniture) {

    public record ItemReward(ItemId item, int amount) {}

    public record AffinityReward(NpcId npc, int value) {}

    /** Furniture items (proposed). */
    public record FurnitureReward(HarborId furniture, int amount) {}

    /** scope: perm · season. server means a server flag (seasonal when scope is season). */
    public record FlagReward(String flag, boolean server, boolean seasonal) {}

    /** Without region, the highest unlocked region (Collection grantRandom). */
    public record HintReward(@Nullable RegionId region, int count) {}

    public static final Rewards NONE =
            new Rewards(
                    0, 0, 0, List.of(), 0, List.of(), List.of(), null, List.of(), null, 0,
                    List.of());

    /**
     * When a board request has no rewards: gold, mulbineul and reputation all use the board.yml
     * defaults.
     */
    public static final Rewards BOARD_DEFAULT =
            new Rewards(
                    -1, 0, -1, List.of(), -1, List.of(), List.of(), null, List.of(), null, 0,
                    List.of());

    private static final Pattern FLAG = Pattern.compile("[a-z0-9_]+(/[a-z0-9_]+)*");

    public Rewards {
        items = List.copyOf(items);
        affinity = List.copyOf(affinity);
        flags = List.copyOf(flags);
        hints = List.copyOf(hints);
        furniture = List.copyOf(furniture);
    }

    static Rewards parse(YamlNode n, ParseContext ctx, boolean board) {
        n.allowOnly(
                Set.of(
                        "gold",
                        "exp",
                        "mulbineul",
                        "items",
                        "reputation",
                        "affinity",
                        "flags",
                        "title",
                        "hints",
                        "chronicle",
                        "job_advance",
                        "furniture"));
        long fallback = board ? -1 : 0;
        List<ItemReward> items = new ArrayList<>();
        for (YamlNode i : n.list("items")) {
            i.allowOnly(Set.of("item", "amount"));
            HarborId id =
                    i.require("item")
                            .flatMap(x -> x.asId(ItemId.PREFIX))
                            .orElse(HarborId.parse("item/invalid"));
            ctx.ref("item", id, i.pos());
            items.add(new ItemReward(new ItemId(id), i.integer("amount", 1, 1, 6400)));
        }
        List<FurnitureReward> furniture = new ArrayList<>();
        for (YamlNode f : n.list("furniture")) {
            f.allowOnly(Set.of("furniture", "amount"));
            HarborId id =
                    f.require("furniture")
                            .flatMap(x -> x.asId("furniture/"))
                            .orElse(HarborId.parse("furniture/invalid"));
            ctx.ref("furniture", id, f.pos());
            furniture.add(new FurnitureReward(id, f.integer("amount", 1, 1, 64)));
        }
        List<AffinityReward> affinity = new ArrayList<>();
        for (YamlNode a : n.list("affinity")) {
            a.allowOnly(Set.of("npc", "value"));
            HarborId id =
                    a.require("npc")
                            .flatMap(x -> x.asId(NpcId.PREFIX))
                            .orElse(HarborId.parse("npc/invalid"));
            ctx.ref("npc", id, a.pos());
            affinity.add(new AffinityReward(new NpcId(id), a.integer("value", 0, -1000, 10_000)));
        }
        List<FlagReward> flags = new ArrayList<>();
        for (YamlNode f : n.list("flags")) {
            if (f.isMap()) {
                f.allowOnly(Set.of("flag", "scope", "server"));
                String flag = f.string("flag");
                checkFlag(f, flag);
                String scope = f.string("scope", "perm");
                if (!scope.equals("perm") && !scope.equals("season")) {
                    f.error("scope는 perm 또는 season이어야 합니다: " + scope);
                }
                flags.add(new FlagReward(flag, f.bool("server", false), scope.equals("season")));
            } else {
                String flag = f.asString().strip();
                checkFlag(f, flag);
                flags.add(new FlagReward(flag, false, false));
            }
        }
        String title =
                n.optString("title")
                        .map(
                                t -> {
                                    HarborId id = HarborId.tryParse(t).orElse(null);
                                    if (id == null) {
                                        n.error("칭호 ID 형식이 틀렸습니다: " + t);
                                        return t;
                                    }
                                    HarborId full =
                                            id.hasPrefix("title/")
                                                    ? id
                                                    : new HarborId(
                                                            id.namespace(), "title/" + id.path());
                                    ctx.ref("title", full, n.pos());
                                    return full.toString();
                                })
                        .orElse(null);
        List<HintReward> hints = new ArrayList<>();
        n.get("hints")
                .ifPresent(
                        h -> {
                            List<YamlNode> list = h.isList() ? h.asList() : List.of(h);
                            for (YamlNode one : list) {
                                one.allowOnly(Set.of("region", "count"));
                                RegionId region =
                                        one.get("region")
                                                .flatMap(r -> r.asId(RegionId.PREFIX))
                                                .map(
                                                        id -> {
                                                            ctx.ref("region", id, one.pos());
                                                            return new RegionId(id);
                                                        })
                                                .orElse(null);
                                hints.add(new HintReward(region, one.integer("count", 1, 1, 20)));
                            }
                        });
        int jobAdvance = n.integer("job_advance", 0, 0, 3);
        if (jobAdvance == 1) {
            n.error("job_advance는 2 또는 3이어야 합니다");
        }
        return new Rewards(
                n.longValue("gold", fallback),
                n.longValue("exp", 0),
                n.longValue("mulbineul", fallback),
                items,
                n.integer("reputation", (int) fallback),
                affinity,
                flags,
                title,
                hints,
                n.optString("chronicle").orElse(null),
                jobAdvance,
                furniture);
    }

    private static void checkFlag(YamlNode n, String flag) {
        if (!FLAG.matcher(flag).matches()) {
            n.error("플래그 이름 형식이 틀렸습니다: " + flag);
        }
    }
}
