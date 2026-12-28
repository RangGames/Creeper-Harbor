package wiki.creeper.harbor.shop.content;

import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.ContentType;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.donor.DonorTier;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.common.yaml.YamlNode;

/**
 * Shop numbers and feature switches (shop/shop.yml, proposed). Documented numbers as-is;
 * undocumented ones are marked as proposed values in the file. Applied immediately on reload.
 *
 * @param features feature switches (post-season-2 features stay off, docs 20 12.1)
 * @param topup top-up validation (currency KRW, free amount in 10 KRW steps, minimum 1,000 KRW)
 * @param adminConfirmOver admin pearl grants above this need confirmation from another admin
 *     (proposed value 5,000)
 * @param petLife pet idle calls and catch reactions (pet.voice, pet.catch_reaction)
 * @param collectionRewards Collection CollectionMilestoneEvent key (total_25, region name) →
 *     cosmetic granted ('17-2' 4.4)
 * @param flagRewards player flag → cosmetic granted once the flag is on (story rewards such as
 *     story/hangyeol_coat, proposed)
 */
public record ShopSettings(
        Features features,
        Topup topup,
        int adminConfirmOver,
        Returns returns,
        Gift gift,
        NameChange nameChange,
        Map<DonorTier, DonorPerk> donor,
        int donorGraceDays,
        Map<String, HarborId> donorMonthlyCosmetics,
        Inbox inbox,
        int reconcileHour,
        int reconcileWindowHours,
        Pet pet,
        Map<Grade, FxStrength> catchFx,
        Map<String, HarborId> collectionRewards,
        Emote emote,
        Accessory accessory,
        Wardrobe wardrobe,
        PetLife petLife,
        Dye dye,
        NameTag nameTag,
        Map<String, HarborId> flagRewards) {

    /** Feature switches. */
    public record Features(
            boolean chest,
            boolean festival,
            boolean creatorCodes,
            boolean gifting,
            boolean nameChange) {}

    /** Top-up validation rules (docs 20 12.4 step 6). */
    public record Topup(String currency, long minKrw, long unitKrw) {}

    public record Returns(int days, boolean cosmetics, boolean bundles) {}

    /** Gifting limits (proposed value, to prevent real-money trade workarounds). */
    public record Gift(int dailyLimit, int minPlaytimeHours) {}

    /** Display name change ticket (500 pearls, '6. BM plan' 3.6). */
    public record NameChange(int price, int minLength, int maxLength) {}

    /**
     * Status perks per donor tier (only during the subscription, '6. BM plan' 3.2).
     *
     * @param nameColor name color MiniMessage opening tag (e.g. {@code <aqua>})
     * @param chatIcon chat icon glyph (read by the Proxy chat format)
     * @param title donor title (Season, revoked when the subscription ends)
     * @param cosmetics cosmetics granted (owned, kept after cancellation) while the tier is active,
     *     e.g. the fleet ship flag ('6. BM plan' 3.2, proposed field)
     */
    public record DonorPerk(
            long monthlyPearls,
            String nameColor,
            String chatIcon,
            @Nullable String title,
            List<HarborId> cosmetics) {

        public DonorPerk {
            cosmetics = List.copyOf(cosmetics);
        }
    }

    /** Webhook inbox retries (docs 20 12.4: 1 min, 5 min, 30 min; admin alert after 5 failures). */
    public record Inbox(List<Integer> retryMinutes, int maxAttempts, int pollSeconds) {

        /**
         * Minutes until the next attempt after the n-th failure. The last value if failures exceed
         * the list.
         */
        public int retryAfterMinutes(int attempts) {
            if (retryMinutes.isEmpty()) {
                return 30;
            }
            return retryMinutes.get(Math.min(Math.max(attempts, 1), retryMinutes.size()) - 1);
        }
    }

    /**
     * Pet display (docs 20 12.6: skip updates beyond 32 blocks, at most 20 display parts per
     * player). The movement and interaction values are proposed values (MCPets-style follow AI).
     *
     * @param teleportDistance farther than this from the owner, the pet jumps next to them
     * @param moveSpeed walking speed in blocks per tick (sped up when far behind)
     * @param hoverHeight height above the ground (0 = standing on it)
     * @param perchForward while the owner rides a boat, how far toward the bow the pet sits
     * @param perchHeight height of that seat above the boat
     * @param petCooldownTicks how often one pet can be petted
     * @param petSound sound key played when petted
     * @param nameMaxLength longest pet name (characters)
     * @param stepUp highest ledge a walking pet climbs in one step (blocks)
     * @param stepDown deepest drop a walking pet walks down (blocks)
     * @param stuckTicks a walking pet blocked this long jumps next to the owner
     * @param motions per-rig movement; rigs not listed fly ({@link Motion#movement})
     */
    public record Pet(
            int viewDistance,
            double followDistance,
            int updateTicks,
            int maxParts,
            double teleportDistance,
            double moveSpeed,
            double hoverHeight,
            double perchForward,
            double perchHeight,
            int petCooldownTicks,
            String petSound,
            int nameMaxLength,
            double stepUp,
            double stepDown,
            int stuckTicks,
            Map<RigId, Motion> motions) {

        public Pet {
            motions = Map.copyOf(motions);
        }

        /** How the pet with this rig moves: its entry in {@code pet.rigs}, or flying. */
        public Motion motion(RigId rig) {
            Motion m = motions.get(rig);
            return m != null ? m : new Motion(Movement.FLY, moveSpeed, perchHeight);
        }
    }

    /** How a pet gets around (proposed). */
    public enum Movement implements Keyed {
        /** Hovers {@code hover_height} above the ground and drifts through walls (birds). */
        FLY,
        /** Stands on the ground, climbs and drops single steps and goes around walls. */
        WALK;

        @Override
        public String key() {
            return Keyed.keyOf(this);
        }
    }

    /**
     * One rig's movement (shop.yml {@code pet.rigs}, proposed).
     *
     * @param moveSpeed walking speed in blocks per tick
     * @param perchHeight seat height on a boat (the rig origin: feet for walking pets)
     */
    public record Motion(Movement movement, double moveSpeed, double perchHeight) {

        public boolean walks() {
            return movement == Movement.WALK;
        }
    }

    /**
     * Emotes (proposed values).
     *
     * @param cooldownSeconds seconds between two emotes of one player
     * @param quickKey whether Shift+F (swap hands while sneaking) opens the emote wheel
     * @param fishModel item model lifted by big_catch when the player holds no Harbor fish
     * @param sitMaxSeconds longest sit before the player stands up on their own
     * @param napMaxSeconds longest nap before the player wakes up on their own
     */
    public record Emote(
            int cooldownSeconds,
            boolean quickKey,
            String fishModel,
            int sitMaxSeconds,
            int napMaxSeconds) {}

    /**
     * Back decorations and balloons (proposed values, blocks and degrees).
     *
     * @param backpackBack distance behind the body's center
     * @param backpackHeight height of the backpack's center above the feet (standing)
     * @param backpackYaw extra yaw of the backpack model
     * @param balloonHeight height of the balloon above the feet
     * @param balloonSide distance of the balloon to the player's right
     * @param balloonFollow share of the remaining distance the balloon moves each tick (0..1)
     * @param followTicks teleport smoothing of back decorations and balloons (ticks; 3 matches how
     *     clients smooth other players' movement)
     * @param showOwnBackpack whether the wearer's own client is sent their backpack (hidden for a
     *     moment while they turn fast, so it does not sweep through first-person view)
     * @param showOwnOutfit whether the wearer sees their own outfit, hat and handheld (not in
     *     creative or spectator mode, where the client would send the fake items back)
     */
    public record Accessory(
            double backpackBack,
            double backpackHeight,
            float backpackYaw,
            double balloonHeight,
            double balloonSide,
            double balloonFollow,
            int followTicks,
            boolean showOwnBackpack,
            boolean showOwnOutfit) {}

    /**
     * Wardrobe preview (proposed values): how long the preview mannequin stays, how far in front of
     * the player it stands (blocks), and how many seconds one full turn takes.
     */
    public record Wardrobe(int previewSeconds, double distance, int turnSeconds) {}

    /**
     * Dye menu (proposed): extra colors offered after the 16 dye colors.
     *
     * @param presets 0xRRGGBB colors (at most 9, one menu row)
     */
    public record Dye(List<Integer> presets) {
        public Dye {
            presets = List.copyOf(presets);
        }
    }

    /**
     * Name tag over the head (proposed). The vanilla tag shows only the account name, so a
     * client-only text display riding the player shows the colored display name instead (a player
     * with a passenger has no vanilla tag).
     *
     * @param enabled whether to show it (false leaves the vanilla tag)
     * @param height how far above the top of the hitbox the text's bottom sits (blocks)
     */
    public record NameTag(boolean enabled, double height) {}

    /**
     * Catch effect grade intensity (pillar height 0 means none, fireworks or not). Matches the
     * pillar/firework flags of Fishing's grade presets.
     */
    public record FxStrength(int pillarHeight, boolean firework) {}

    public static final ContentType.Single<ShopSettings> TYPE =
            new ContentType.Single<>("shop_settings", "shop/shop.yml", false, ShopSettings::parse);

    public DonorPerk perk(DonorTier tier) {
        DonorPerk perk = donor.get(tier);
        return perk != null ? perk : new DonorPerk(0, "", "", null, List.of());
    }

    public FxStrength fx(Grade grade) {
        FxStrength strength = catchFx.get(grade);
        return strength != null ? strength : new FxStrength(0, false);
    }

    /** Fleet-sponsor-only cosmetic for this month (YYYY-MM). */
    public Optional<HarborId> monthlyCosmetic(String yearMonth) {
        return Optional.ofNullable(donorMonthlyCosmetics.get(yearMonth));
    }

    /** {@code pet.rigs}: rig ID → movement, speed and boat seat height (proposed). */
    private static Map<RigId, Motion> motions(YamlNode pet, ParseContext ctx) {
        double speed = pet.number("move_speed", 0.22);
        double perch = pet.number("perch_height", 0.55);
        Map<RigId, Motion> out = new LinkedHashMap<>();
        pet.get("rigs")
                .ifPresent(
                        rigs ->
                                rigs.entries()
                                        .forEach(
                                                (key, v) -> {
                                                    v.allowOnly(
                                                            Set.of(
                                                                    "movement",
                                                                    "move_speed",
                                                                    "perch_height"));
                                                    Optional<HarborId> id =
                                                            HarborId.tryParse(key)
                                                                    .filter(
                                                                            i ->
                                                                                    i.path()
                                                                                            .startsWith(
                                                                                                    RigId
                                                                                                            .PREFIX));
                                                    if (id.isEmpty()) {
                                                        v.error("리그 ID가 아닙니다: " + key);
                                                        return;
                                                    }
                                                    ctx.ref("rig", id.get(), v.pos());
                                                    out.put(
                                                            new RigId(id.get()),
                                                            new Motion(
                                                                    v.enumValue(
                                                                                    "movement",
                                                                                    Movement.class)
                                                                            .orElse(Movement.FLY),
                                                                    v.number("move_speed", speed),
                                                                    v.number(
                                                                            "perch_height",
                                                                            perch)));
                                                }));
        return out;
    }

    static ShopSettings parse(YamlNode node, ParseContext ctx) {
        node.allowOnly(
                Set.of(
                        "features",
                        "topup",
                        "returns",
                        "admin",
                        "gift",
                        "name_change",
                        "donor",
                        "inbox",
                        "reconcile",
                        "pet",
                        "catch_fx",
                        "collection_rewards",
                        "emote",
                        "accessory",
                        "wardrobe",
                        "dye",
                        "name_tag",
                        "flag_rewards"));
        YamlNode f = node.get("features").orElse(node);
        Features features =
                new Features(
                        f.bool("chest", false),
                        f.bool("festival", false),
                        f.bool("creator_codes", false),
                        f.bool("gifting", true),
                        f.bool("name_change", true));
        YamlNode t = node.get("topup").orElse(node);
        Topup topup =
                new Topup(
                        t.string("currency", "KRW"),
                        t.longValue("min_krw", 1000),
                        Math.max(1, t.longValue("unit_krw", 10)));
        YamlNode admin = node.get("admin").orElse(node);
        YamlNode refund = node.get("returns").orElse(node);
        YamlNode g = node.get("gift").orElse(node);
        YamlNode n = node.get("name_change").orElse(node);
        YamlNode d = node.get("donor").orElse(node);
        Map<DonorTier, DonorPerk> perks = new EnumMap<>(DonorTier.class);
        for (DonorTier tier : List.of(DonorTier.HARBOR, DonorTier.FLEET)) {
            YamlNode p = d.get(tier.name().toLowerCase(Locale.ROOT)).orElse(null);
            if (p == null) {
                continue;
            }
            p.allowOnly(Set.of("monthly_pearls", "name_color", "chat_icon", "title", "cosmetics"));
            List<HarborId> cosmetics = new java.util.ArrayList<>();
            for (YamlNode v : p.list("cosmetics")) {
                v.asId(CosmeticDef.PREFIX)
                        .ifPresent(
                                c -> {
                                    cosmetics.add(c);
                                    ctx.ref(CosmeticDef.TYPE.name(), c, v.pos());
                                });
            }
            String title = p.optString("title").orElse(null);
            if (title != null) {
                TitleRefs.ref(ctx, title, p);
            }
            perks.put(
                    tier,
                    new DonorPerk(
                            p.longValue("monthly_pearls", 0),
                            p.string("name_color", ""),
                            p.string("chat_icon", ""),
                            title,
                            cosmetics));
        }
        Map<String, HarborId> monthly = new LinkedHashMap<>();
        d.get("monthly_cosmetics")
                .ifPresent(
                        m ->
                                m.entries()
                                        .forEach(
                                                (month, v) -> {
                                                    if (!month.matches("\\d{4}-\\d{2}")) {
                                                        v.error("월은 YYYY-MM 형식입니다: " + month);
                                                    }
                                                    v.asId(CosmeticDef.PREFIX)
                                                            .ifPresent(
                                                                    c -> {
                                                                        monthly.put(month, c);
                                                                        ctx.ref(
                                                                                CosmeticDef.TYPE
                                                                                        .name(),
                                                                                c,
                                                                                v.pos());
                                                                    });
                                                }));
        YamlNode i = node.get("inbox").orElse(node);
        List<Integer> retry = i.list("retry_minutes").stream().map(YamlNode::asInt).toList();
        YamlNode r = node.get("reconcile").orElse(node);
        YamlNode pet = node.get("pet").orElse(node);
        YamlNode emote = node.get("emote").orElse(node);
        YamlNode acc = node.get("accessory").orElse(node);
        YamlNode wr = node.get("wardrobe").orElse(node);
        YamlNode dyeNode = node.get("dye").orElse(node);
        YamlNode tag = node.get("name_tag").orElse(node);
        List<Integer> presets = new java.util.ArrayList<>();
        for (YamlNode color : dyeNode.list("presets")) {
            String hex = color.asString();
            if (hex.matches("#[0-9a-fA-F]{6}")) {
                presets.add(Integer.parseInt(hex.substring(1), 16));
            } else {
                color.error("dye.presets는 #rrggbb 형식이어야 합니다: " + hex);
            }
        }
        if (presets.size() > 9) {
            dyeNode.error("dye.presets는 9개까지입니다 (메뉴 한 줄)");
        }
        Map<Grade, FxStrength> fx = new EnumMap<>(Grade.class);
        node.get("catch_fx")
                .ifPresent(
                        c ->
                                c.entries()
                                        .forEach(
                                                (k, v) ->
                                                        Keyed.fromKey(Grade.class, k)
                                                                .ifPresentOrElse(
                                                                        grade ->
                                                                                fx.put(
                                                                                        grade,
                                                                                        new FxStrength(
                                                                                                v
                                                                                                        .integer(
                                                                                                                "pillar",
                                                                                                                0,
                                                                                                                0,
                                                                                                                64),
                                                                                                v
                                                                                                        .bool(
                                                                                                                "firework",
                                                                                                                false))),
                                                                        () ->
                                                                                v.error(
                                                                                        "알 수 없는 등급: "
                                                                                                + k))));
        Map<String, HarborId> collection = cosmeticMap(node, "collection_rewards", ctx);
        Map<String, HarborId> flagRewards = cosmeticMap(node, "flag_rewards", ctx);
        flagRewards.keySet().stream()
                .filter(k -> !FLAG_NAME.matcher(k).matches())
                .forEach(k -> node.error("flag_rewards의 플래그 이름이 틀렸습니다: " + k));
        return new ShopSettings(
                features,
                topup,
                admin.integer("pearl_confirm_over", 5000, 0, 10_000_000),
                new Returns(
                        refund.integer("days", 7, 1, 365),
                        refund.bool("cosmetics", true),
                        refund.bool("bundles", true)),
                new Gift(
                        g.integer("daily_limit", 5, 0, 100),
                        g.integer("min_playtime_hours", 5, 0, 1000)),
                new NameChange(
                        n.integer("price", 500, 1, 100_000),
                        n.integer("min_length", 2, 1, 16),
                        n.integer("max_length", 12, 1, 16)),
                Map.copyOf(perks),
                d.integer("grace_days", 3, 0, 60),
                Map.copyOf(monthly),
                new Inbox(
                        retry.isEmpty() ? List.of(1, 5, 30) : retry,
                        i.integer("max_attempts", 5, 1, 100),
                        i.integer("poll_seconds", 5, 1, 600)),
                r.integer("hour", 5, 0, 23),
                r.integer("window_hours", 48, 1, 24 * 14),
                new Pet(
                        pet.integer("view_distance", 32, 4, 128),
                        pet.number("follow_distance", 1.6),
                        pet.integer("update_ticks", 4, 1, 40),
                        pet.integer("max_parts", 20, 1, 300),
                        pet.number("teleport_distance", 16.0),
                        pet.number("move_speed", 0.22),
                        pet.number("hover_height", 0.4),
                        pet.number("perch_forward", 0.9),
                        pet.number("perch_height", 0.55),
                        pet.integer("pet_cooldown_ticks", 20, 0, 200),
                        pet.string("pet_sound", "minecraft:entity.allay.item_given"),
                        pet.integer("name_max_length", 12, 1, 32),
                        pet.number("step_up", 1.25),
                        pet.number("step_down", 3.0),
                        pet.integer("stuck_ticks", 40, 1, 400),
                        motions(pet, ctx)),
                Map.copyOf(fx),
                Map.copyOf(collection),
                new Emote(
                        emote.integer("cooldown_seconds", 5, 0, 600),
                        emote.bool("quick_key", true),
                        emote.string("fish_model", "harbor:fish/harbor_mackerel"),
                        emote.integer("sit_max_seconds", 300, 5, 3600),
                        emote.integer("nap_max_seconds", 15, 3, 120)),
                new Accessory(
                        acc.number("backpack_back", 0.28),
                        acc.number("backpack_height", 1.05),
                        (float) acc.number("backpack_yaw", 0),
                        acc.number("balloon_height", 2.6),
                        acc.number("balloon_side", 0.6),
                        Math.min(1, Math.max(0.01, acc.number("balloon_follow", 0.2))),
                        acc.integer("follow_ticks", 3, 1, 20),
                        acc.bool("show_own_backpack", true),
                        acc.bool("show_own_outfit", true)),
                new Wardrobe(
                        wr.integer("preview_seconds", 15, 3, 120),
                        Math.min(6, Math.max(1.5, wr.number("distance", 2.5))),
                        wr.integer("turn_seconds", 8, 2, 60)),
                PetLife.parse(pet),
                new Dye(presets.size() > 9 ? presets.subList(0, 9) : presets),
                new NameTag(
                        tag.bool("enabled", true),
                        Math.min(2, Math.max(0, tag.number("height", 0.28)))),
                Map.copyOf(flagRewards));
    }

    /** Player flag names (same rule as Core FlagService). */
    private static final java.util.regex.Pattern FLAG_NAME =
            java.util.regex.Pattern.compile("[a-z0-9_]+(/[a-z0-9_]+)*");

    /** A {@code key: cosmetic/<name>} map whose values are checked as cosmetic references. */
    private static Map<String, HarborId> cosmeticMap(YamlNode node, String key, ParseContext ctx) {
        Map<String, HarborId> out = new LinkedHashMap<>();
        node.get(key)
                .ifPresent(
                        c ->
                                c.entries()
                                        .forEach(
                                                (k, v) ->
                                                        v.asId(CosmeticDef.PREFIX)
                                                                .ifPresent(
                                                                        id -> {
                                                                            out.put(k, id);
                                                                            ctx.ref(
                                                                                    CosmeticDef.TYPE
                                                                                            .name(),
                                                                                    id,
                                                                                    v.pos());
                                                                        })));
        return out;
    }
}
