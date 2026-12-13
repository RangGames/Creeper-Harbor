package wiki.creeper.harbor.shop.content;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Cosmetic definition (cosmetics.yml, '11. Data design' 2.8, docs 20 12.3). Purchases with pearls
 * are not items but account ownership records (cosmetics_owned), so they cannot move through trades
 * or auctions. Hence tradeable must be absent or false ('6. BM plan' ch. 1, economy separation).
 *
 * @param price pearl price (0 means not sold in the shop: pass, chest, sponsorship or free grant
 *     only)
 * @param season season of a season-limited item (0 means permanent). With availability = season,
 *     sold only during that season
 * @param requiresFish purchase condition: must have caught this species personally (legendary
 *     species commemorative skin, Collection codex_total)
 * @param model item model (item_model of a rod skin, shop icon)
 * @param preset catch effect preset (catch_fx, shop/catch_fx.yml)
 * @param rig pet / boat decoration rig (Core RigService)
 * @param color name color (name_color, MiniMessage tag e.g. {@code <gradient:#55ffff:#5555ff>})
 * @param glyph chat icon / title frame glyph (resource pack font character; text is shown if empty)
 * @param particle bobber / fishing line effect particle (line_fx, vanilla particle key)
 * @param particleColor particle color (#rrggbb, dust types only)
 * @param skin shader skin: bobber landing skin of a line_fx (Common FxShared CT_*) or number skin
 *     of a card_fx (CD_*), -1 = none (proposed)
 * @param emote emote motion (emote, one of {@link #EMOTES}, proposed)
 * @param wear body slot an outfit is shown on (outfit, proposed)
 * @param equipment equipment asset of an outfit (assets/&lt;ns&gt;/equipment/&lt;path&gt;.json,
 *     drawn as armor layers; e.g. {@code harbor:raincoat}, proposed). A head outfit may use only
 *     {@code model} instead (the item model is drawn on the head)
 * @param dyeable whether players may dye it in the wardrobe (proposed; the HMCCosmetics dye menu).
 *     The chosen color is sent as the item's {@code minecraft:dyed_color}, which tints the
 *     equipment layers marked {@code dyeable} and the item model faces with a {@code minecraft:dye}
 *     tint source, so the asset must be made for it
 */
public record CosmeticDef(
        HarborId id,
        String name,
        List<String> lore,
        Category category,
        Grade grade,
        int price,
        Availability availability,
        int season,
        @Nullable FishId requiresFish,
        @Nullable String model,
        @Nullable HarborId preset,
        @Nullable RigId rig,
        @Nullable String color,
        @Nullable String glyph,
        @Nullable String particle,
        @Nullable String particleColor,
        boolean giftable,
        int skin,
        @Nullable String emote,
        @Nullable Wear wear,
        @Nullable String equipment,
        boolean dyeable) {

    /** Categories whose looks can be dyed (worn item models and equipment layers, proposed). */
    public static final Set<Category> DYEABLE =
            Set.of(
                    Category.OUTFIT,
                    Category.HAT,
                    Category.HANDHELD,
                    Category.BACKPACK,
                    Category.BALLOON);

    /** Emote motions played by Shop's EmoteManager (proposed). */
    public static final Set<String> EMOTES =
            Set.of(
                    "wave",
                    "big_catch",
                    "cheer",
                    "clap",
                    "dance",
                    "heart",
                    "think",
                    "shiver",
                    "sit",
                    "nap",
                    "fart",
                    "angry",
                    "taunt",
                    "salute",
                    "bow",
                    "jacks",
                    "flex",
                    "shrug",
                    "facepalm",
                    "laugh",
                    "spin",
                    "robot",
                    "cry",
                    "point",
                    "disco",
                    "hooray",
                    "cancan");

    /** Body slot an outfit is shown on (proposed). */
    public enum Wear implements Keyed {
        HEAD,
        CHEST,
        LEGS,
        FEET,
        OFF_HAND;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** Category ('11. Data design' 2.8). The equip slot equals the category (one per category). */
    public enum Category implements Keyed {
        ROD_SKIN,
        LINE_FX,
        CATCH_FX,
        /** Catch card number skin (proposed). */
        CARD_FX,
        BOAT_SKIN,
        PET,
        TITLE_FRAME,
        NAME_COLOR,
        CHAT_ICON,
        EMOTE,
        OUTFIT,
        AQUARIUM_THEME,
        HOUSING_DECO,
        /** Head outfit, worn together with an {@link #OUTFIT} (proposed). */
        HAT,
        /** Back decoration following the player (proposed). */
        BACKPACK,
        /** Balloon floating over the player on a string (proposed). */
        BALLOON,
        /** Item shown in the off hand while the real off hand is empty (proposed). */
        HANDHELD;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /** How it is obtained. Only permanent, rotation and season are listed in the shop. */
    public enum Availability implements Keyed {
        PERMANENT,
        ROTATION,
        SEASON,
        PASS,
        CHEST,
        DONOR,
        FREE;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }

        /** Whether this route is sold in the pearl shop. */
        public boolean sold() {
            return this == PERMANENT || this == ROTATION || this == SEASON;
        }
    }

    public static final String PREFIX = "cosmetic/";

    public static final ContentType.Entries<CosmeticDef> TYPE =
            new ContentType.Entries<>(
                    "cosmetic",
                    List.of("cosmetics.yml", "cosmetics/*.yml"),
                    PREFIX,
                    CosmeticDef::parse,
                    CosmeticDef::id);

    private static final Set<String> FIELDS =
            Set.of(
                    "id",
                    "name",
                    "lore",
                    "category",
                    "grade",
                    "price",
                    "availability",
                    "season",
                    "requires",
                    "model",
                    "preset",
                    "rig",
                    "color",
                    "glyph",
                    "particle",
                    "particle_color",
                    "shader",
                    "giftable",
                    "tradeable",
                    "emote",
                    "slot",
                    "equipment",
                    "dyeable");

    /**
     * Whether it can be sold in the pearl shop now (season-limited only in that season). Rotation
     * is checked separately by {@link RotationPlan}.
     */
    public boolean sellableIn(int currentSeason) {
        if (price <= 0 || !availability.sold()) {
            return false;
        }
        return availability != Availability.SEASON || season == currentSeason;
    }

    public Optional<FishId> fishRequirement() {
        return Optional.ofNullable(requiresFish);
    }

    static CosmeticDef parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(FIELDS);
        HarborId id =
                node.require("id")
                        .flatMap(n -> n.asId(PREFIX))
                        .orElse(HarborId.parse("cosmetic/invalid"));
        Category category = node.enumValue("category", Category.class).orElse(Category.EMOTE);
        Grade grade = node.enumValue("grade", Grade.class).orElse(Grade.COMMON);
        Availability availability =
                node.enumValue("availability", Availability.class).orElse(Availability.FREE);
        int price = node.integer("price", 0, 0, 100_000);
        int season = node.integer("season", 0, 0, 1000);
        if (availability.sold() && price <= 0) {
            node.error("상점 판매(" + availability.key() + ") 코스메틱은 price가 있어야 합니다");
        }
        if (availability == Availability.SEASON && season == 0) {
            node.error("availability: season이면 season 번호가 있어야 합니다");
        }
        // Economy separation ('6. BM plan' ch. 1): cosmetics cannot be traded
        node.get("tradeable")
                .ifPresent(
                        t -> {
                            if (t.asBoolean()) {
                                t.error("코스메틱은 거래할 수 없습니다 (tradeable은 없거나 false)");
                            }
                        });
        FishId fish = null;
        if (node.has("requires")) {
            YamlNode r = node.get("requires").orElseThrow();
            r.allowOnly(Set.of("fish_caught"));
            HarborId fishId = r.get("fish_caught").flatMap(n -> n.asId(FishId.PREFIX)).orElse(null);
            if (fishId != null) {
                fish = new FishId(fishId);
                ctx.ref("fish", fishId, r.get("fish_caught").orElseThrow().pos());
            }
        }
        HarborId preset = null;
        if (node.has("preset")) {
            YamlNode p = node.get("preset").orElseThrow();
            preset = p.asId(CatchFxPreset.PREFIX).orElse(null);
            if (preset != null) {
                ctx.ref(CatchFxPreset.TYPE.name(), preset, p.pos());
            }
        }
        RigId rig = null;
        if (node.has("rig")) {
            YamlNode r = node.get("rig").orElseThrow();
            HarborId rigId = r.asId(RigId.PREFIX).orElse(null);
            if (rigId != null) {
                rig = new RigId(rigId);
                ctx.ref("rig", rigId, r.pos());
            }
        }
        String model = node.optString("model").orElse(null);
        String color = node.optString("color").orElse(null);
        String particle =
                node.optString("particle").map(s -> s.toLowerCase(Locale.ROOT)).orElse(null);
        String particleColor = node.optString("particle_color").orElse(null);
        if (particleColor != null && !particleColor.matches("#[0-9a-fA-F]{6}")) {
            node.error("particle_color는 #rrggbb 형식이어야 합니다: " + particleColor);
        }
        String glyph = node.optString("glyph").orElse(null);
        String emote = node.optString("emote").map(s -> s.toLowerCase(Locale.ROOT)).orElse(null);
        Wear wear = node.has("slot") ? node.enumValue("slot", Wear.class).orElse(null) : null;
        String equipment = node.optString("equipment").orElse(null);
        if (equipment != null && !equipment.matches("[a-z0-9_.-]+:[a-z0-9_./-]+")) {
            node.error("equipment는 네임스페이스:경로 형식이어야 합니다: " + equipment);
        }
        if (category != Category.EMOTE && emote != null) {
            node.error("emote는 이모트에만 씁니다");
        }
        if (category != Category.OUTFIT
                && category != Category.HAT
                && (wear != null || equipment != null)) {
            node.error("slot·equipment는 옷·모자에만 씁니다");
        }
        if (category == Category.OUTFIT && wear == Wear.OFF_HAND) {
            node.error("옷의 slot은 head·chest·legs·feet 중 하나입니다 (손에 드는 것은 handheld)");
        }
        if (category == Category.HAT) {
            wear = Wear.HEAD;
        } else if (category == Category.HANDHELD) {
            wear = Wear.OFF_HAND;
        }
        boolean dyeable = node.bool("dyeable", false);
        if (dyeable && !DYEABLE.contains(category)) {
            node.error("dyeable은 옷·모자·손 치장·등 장식·풍선에만 씁니다");
        }
        String shader = node.string("shader", "").toLowerCase(Locale.ROOT);
        int skin = -1;
        if (!shader.isEmpty()) {
            if (category == Category.LINE_FX) {
                skin = FxShared.castSkin(shader);
                if (skin < 0) {
                    node.error(
                            "line_fx의 shader는 " + FxShared.CAST_SKINS + " 중 하나여야 합니다: " + shader);
                }
            } else if (category == Category.CARD_FX) {
                skin = FxShared.cardSkin(shader);
                if (skin < 0) {
                    node.error(
                            "card_fx의 shader는 " + FxShared.CARD_SKINS + " 중 하나여야 합니다: " + shader);
                }
            } else {
                node.error("shader는 line_fx·card_fx에만 씁니다");
            }
        }
        switch (category) {
            case ROD_SKIN -> require(node, model, "낚싯대 스킨은 model(item_model)이 있어야 합니다");
            case CATCH_FX -> require(node, preset, "포획 연출은 preset이 있어야 합니다");
            case PET, BOAT_SKIN -> require(node, rig, "펫·선박 스킨은 rig가 있어야 합니다");
            case NAME_COLOR -> require(node, color, "이름 색은 color가 있어야 합니다");
            case CHAT_ICON -> require(node, glyph, "채팅 아이콘은 glyph가 있어야 합니다");
            case TITLE_FRAME -> require(node, glyph, "칭호 테두리는 glyph가 있어야 합니다");
            case EMOTE -> {
                if (emote == null || !EMOTES.contains(emote)) {
                    node.error("이모트는 emote가 " + EMOTES + " 중 하나여야 합니다: " + emote);
                }
            }
            case HAT -> {
                if (wear != null && wear != Wear.HEAD) {
                    node.error("모자는 slot이 head여야 합니다 (생략 가능)");
                }
                if (model == null && equipment == null) {
                    node.error("모자는 model이나 equipment가 있어야 합니다");
                }
            }
            case BACKPACK, BALLOON, HANDHELD ->
                    require(node, model, "등 장식·풍선·손 치장은 model(item_model)이 있어야 합니다");
            case OUTFIT -> {
                if (wear == null) {
                    node.error("옷은 slot(head·chest·legs·feet)이 있어야 합니다");
                } else if (equipment == null && (wear != Wear.HEAD || model == null)) {
                    node.error("옷은 equipment가 있어야 합니다 (머리 옷은 model만으로도 됩니다)");
                }
            }
            case LINE_FX -> {
                if (particle == null && skin < 0) {
                    node.error("찌·낚싯줄 효과는 particle이나 shader가 있어야 합니다");
                }
            }
            case CARD_FX -> {
                if (skin < 0) {
                    node.error("숫자 스킨(card_fx)은 shader가 있어야 합니다");
                }
            }
            default -> {}
        }
        return new CosmeticDef(
                id,
                node.string("name"),
                node.get("lore").map(YamlNode::asStringOrList).orElse(List.of()),
                category,
                grade,
                price,
                availability,
                season,
                fish,
                model,
                preset,
                rig,
                color,
                glyph,
                particle,
                particleColor,
                node.bool("giftable", price > 0),
                skin,
                emote,
                wear,
                equipment,
                dyeable);
    }

    private static void require(YamlNode node, @Nullable Object value, String message) {
        if (value == null) {
            node.error(message);
        }
    }
}
