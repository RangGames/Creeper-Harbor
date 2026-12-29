package wiki.creeper.harbor.shop.content;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Season pass "Voyage Log" (shop/pass_s&lt;n&gt;.yml, docs 20 12.4, '6. BM plan' 3.1). 50 levels,
 * free · premium (990) · premium+ (1,990, 10 levels instantly). Exp only rises through normal play;
 * buying levels with pearls only advances reward cosmetics.
 *
 * @param expSources experience per completed daily or weekly mission, plus configured extensions
 */
public record PassDef(
        HarborId id,
        int season,
        String name,
        int levels,
        int expPerLevel,
        Prices prices,
        int premiumPlusLevels,
        Map<String, Integer> expSources,
        List<Reward> rewards) {

    /**
     * Prices (pearls).
     *
     * @param upgrade extra price for premium → premium+ (proposed value: the difference)
     * @param level price of buying one level (proposed value 100)
     */
    public record Prices(int premium, int premiumPlus, int upgrade, int level, int plusStep) {
        public Prices(int premium, int premiumPlus, int upgrade, int level) {
            this(premium, premiumPlus, upgrade, level, 0);
        }
    }

    /** Reward track. premium_plus is premium+ only (season-limited title frame, etc.). */
    public enum Track implements Keyed {
        FREE,
        PREMIUM,
        PREMIUM_PLUS;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }

        /**
         * Whether this track is available at this premium tier (0 free · 1 premium · 2 premium+).
         */
        public boolean openAt(int premium) {
            return switch (this) {
                case FREE -> true;
                case PREMIUM -> premium >= 1;
                case PREMIUM_PLUS -> premium >= 2;
            };
        }
    }

    /**
     * A single level reward. Exactly one of cosmetic · pearls · title.
     *
     * @param pearls free-bucket pearls (PASS_REWARD)
     */
    public record Reward(
            int level,
            Track track,
            int slot,
            @Nullable HarborId cosmetic,
            int pearls,
            @Nullable String title) {

        /**
         * Name used for season_pass_claim's track column and reference ID. A sequence number is
         * appended when a level and track have more than one reward.
         */
        public String claimKey() {
            return slot == 0 ? track.key() : track.key() + "_" + slot;
        }
    }

    public static final String PREFIX = "pass/";

    public static final ContentType.Entries<PassDef> TYPE =
            new ContentType.Entries<>(
                    "season_pass",
                    List.of("shop/pass_s*.yml"),
                    PREFIX,
                    PassDef::parse,
                    PassDef::id);

    /** Amount for an exp source. 0 if absent. */
    public int exp(String source) {
        return expSources.getOrDefault(source, 0);
    }

    /** Rewards for this level. */
    public List<Reward> rewardsAt(int level) {
        return rewards.stream().filter(r -> r.level() == level).toList();
    }

    static PassDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(
                Set.of(
                        "id",
                        "season",
                        "name",
                        "levels",
                        "exp_per_level",
                        "prices",
                        "premium_plus_levels",
                        "exp_sources",
                        "rewards"));
        HarborId id =
                node.require("id")
                        .flatMap(n -> n.asId(PREFIX))
                        .orElse(HarborId.parse("pass/invalid"));
        int levels = node.integer("levels", 50, 1, 200);
        int expPerLevel = node.integer("exp_per_level", 1000, 1, 1_000_000);
        YamlNode p = node.require("prices").orElse(node);
        p.allowOnly(Set.of("premium", "premium_plus", "upgrade", "level", "plus_step"));
        int premium = p.integer("premium", 990, 1, 100_000);
        int premiumPlus = p.integer("premium_plus", 1990, 1, 100_000);
        Prices prices =
                new Prices(
                        premium,
                        premiumPlus,
                        p.integer("upgrade", Math.max(1, premiumPlus - premium), 1, 100_000),
                        p.integer("level", 100, 1, 100_000),
                        p.integer("plus_step", 0, 0, 100_000));
        int bonusLevels = node.integer("premium_plus_levels", 10, 0, levels);
        if (prices.plusStep() > 0
                && (premium + prices.upgrade() != premiumPlus
                        || prices.plusStep() * bonusLevels > prices.upgrade()))
            p.error("프리미엄+ 가격과 단계 할인 설정을 확인하세요");
        Map<String, Integer> sources = new LinkedHashMap<>();
        node.get("exp_sources").ifPresent(s -> flatten("", s, sources));
        List<Reward> rewards = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Map<String, Integer> slots = new HashMap<>();
        for (YamlNode r : node.list("rewards")) {
            r.allowOnly(Set.of("level", "track", "cosmetic", "pearls", "title"));
            int level = r.integer("level", 1, 1, levels);
            Track track = r.enumValue("track", Track.class).orElse(Track.FREE);
            HarborId cosmetic = null;
            if (r.has("cosmetic")) {
                YamlNode c = r.get("cosmetic").orElseThrow();
                cosmetic = c.asId(CosmeticDef.PREFIX).orElse(null);
                if (cosmetic != null) {
                    ctx.ref(CosmeticDef.TYPE.name(), cosmetic, c.pos());
                }
            }
            int pearls = r.integer("pearls", 0, 0, 100_000);
            String title = r.optString("title").orElse(null);
            if (title != null) {
                TitleRefs.ref(ctx, title, r);
            }
            int kinds = (cosmetic != null ? 1 : 0) + (pearls > 0 ? 1 : 0) + (title != null ? 1 : 0);
            if (kinds != 1) {
                r.error("보상은 cosmetic · pearls · title 중 하나만 적습니다");
            }
            if (!seen.add(
                    level + ":" + track.key() + ":" + cosmetic + ":" + pearls + ":" + title)) {
                r.error("같은 단계·트랙에 같은 보상이 두 번 있습니다");
            }
            int slot = slots.merge(level + ":" + track.key(), 1, Integer::sum) - 1;
            rewards.add(new Reward(level, track, slot, cosmetic, pearls, title));
        }
        rewards.sort(Comparator.comparingInt(Reward::level).thenComparing(Reward::track));
        return new PassDef(
                id,
                node.integer("season", 1, 1, 1000),
                node.string("name"),
                levels,
                expPerLevel,
                prices,
                bonusLevels,
                Map.copyOf(sources),
                List.copyOf(rewards));
    }

    private static void flatten(String prefix, YamlNode node, Map<String, Integer> out) {
        if (node.isMap()) {
            node.entries()
                    .forEach((k, v) -> flatten(prefix.isEmpty() ? k : prefix + "." + k, v, out));
        } else {
            int value = node.asInt();
            if (value < 0) {
                node.error("경험치는 0 이상이어야 합니다");
            }
            out.put(prefix, value);
        }
    }
}
