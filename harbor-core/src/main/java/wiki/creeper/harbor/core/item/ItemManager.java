package wiki.creeper.harbor.core.item;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.CustomModelData;
import io.papermc.paper.datacomponent.item.ItemLore;
import io.papermc.paper.persistence.PersistentDataContainerView;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Material;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.ClickHints;
import wiki.creeper.harbor.core.api.FishHours;
import wiki.creeper.harbor.core.api.GatheringDrops;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemGuide;
import wiki.creeper.harbor.core.api.ItemModels;
import wiki.creeper.harbor.core.api.ItemService;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.api.StarterTools;
import wiki.creeper.harbor.core.gui.MenuLore;

/**
 * Item definition (YAML) → ItemStack. Attaches item_model, item_name, lore and tooltip_style via
 * the Paper Data Component API, plus the definition's per-type components (consumable, food,
 * use_remainder, use_cooldown, equippable, max_stack; {@link ItemComponentApplier}), and stores
 * Harbor data in custom_data (PersistentDataContainer).
 */
public final class ItemManager implements ItemService {

    /**
     * custom_data format version. Bump it when the format changes and add a conversion to {@link
     * #upgrade}.
     */
    public static final int CURRENT_VERSION = 1;

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy.MM.dd");

    /** Lore lines wrap at about this many GUI pixels. */
    private static final int WRAP_WIDTH = 170;

    private static final int SPACE_WIDTH = 4;

    private final Supplier<ContentSnapshot> content;
    private final MessageService messages;
    private final Database db;
    private final SeasonId season;
    private final ZoneId zone;
    private final Logger log;

    public ItemManager(
            Supplier<ContentSnapshot> content,
            MessageService messages,
            Database db,
            SeasonId season,
            ZoneId zone,
            Logger log) {
        this.content = content;
        this.messages = messages;
        this.db = db;
        this.season = season;
        this.zone = zone;
        this.log = log;
    }

    @Override
    public ItemStack create(ItemDef def, int amount) {
        ItemStack stack = ItemStack.of(material(def.baseItem()), amount);
        decorate(stack, def.name(), def.grade(), def.model(), itemLines(def, lore(def.lore())));
        ItemComponentApplier.apply(stack, def, content.get());
        StarterTools.prepare(stack, def.id());
        UsageTags.apply(stack, def.id());
        stack.editPersistentDataContainer(
                pdc -> {
                    pdc.set(ItemKeys.ID, PersistentDataType.STRING, def.id().toString());
                    pdc.set(ItemKeys.VERSION, PersistentDataType.INTEGER, CURRENT_VERSION);
                });
        return stack;
    }

    @Override
    public ItemStack createFish(
            FishDef def, double sizeCm, Quality quality, PlayerRef catcher, Instant caughtAt) {
        return fishStack(def, sizeCm, quality, catcher, caughtAt, false);
    }

    @Override
    public ItemStack createYoonseul(
            FishDef def, double sizeCm, Quality quality, PlayerRef catcher, Instant caughtAt) {
        return fishStack(def, sizeCm, quality, catcher, caughtAt, true);
    }

    private ItemStack fishStack(
            FishDef def,
            double sizeCm,
            Quality quality,
            PlayerRef catcher,
            Instant caughtAt,
            boolean rare) {
        double size = Math.round(sizeCm * 10) / 10.0;
        boolean unique = rare || quality.isMax() || def.grade().isAtLeast(Grade.LEGENDARY);
        @Nullable UUID uid = unique ? UUID.randomUUID() : null;
        Balance balance = content.get().single(Balance.TYPE);

        ItemStack stack =
                ItemStack.of(
                        material(balance.string("items.fish_base_item").orElse("minecraft:cod")),
                        1);
        decorate(
                stack,
                def.name(),
                def.grade(),
                def.model(),
                fishLore(def, size, quality, catcher.name(), caughtAt));
        // Item model hook ("4. Fishing presentation" 1.3, proposed): custom_model_data float 0 =
        // size within the species range (0~1), float 1 = quality stars. The resource pack picks or
        // scales the model with range_dispatch so bigger fish look bigger
        double span = def.sizeMax() - def.sizeMin();
        float ratio = span <= 0 ? 0.5f : (float) Math.clamp((size - def.sizeMin()) / span, 0, 1);
        stack.setData(
                DataComponentTypes.CUSTOM_MODEL_DATA,
                CustomModelData.customModelData()
                        .addFloat(ratio)
                        .addFloat(quality.stars())
                        .build());
        if (rare) {
            stack.unsetData(DataComponentTypes.CONSUMABLE);
            stack.unsetData(DataComponentTypes.FOOD);
        }
        if (def.grade().isAtLeast(Grade.LEGENDARY)) {
            stack.setData(DataComponentTypes.ENCHANTMENT_GLINT_OVERRIDE, true);
        }
        stack.editPersistentDataContainer(
                pdc -> {
                    pdc.set(ItemKeys.ID, PersistentDataType.STRING, def.id().toString());
                    pdc.set(ItemKeys.VERSION, PersistentDataType.INTEGER, CURRENT_VERSION);
                    if (rare) pdc.set(ItemKeys.YOONSEUL, PersistentDataType.BYTE, (byte) 1);
                    pdc.set(ItemKeys.SPECIES, PersistentDataType.STRING, def.id().toString());
                    pdc.set(ItemKeys.SIZE, PersistentDataType.DOUBLE, size);
                    pdc.set(ItemKeys.QUALITY, PersistentDataType.INTEGER, quality.stars());
                    pdc.set(ItemKeys.CATCHER, PersistentDataType.STRING, catcher.uuid().toString());
                    pdc.set(ItemKeys.CATCHER_NAME, PersistentDataType.STRING, catcher.name());
                    pdc.set(ItemKeys.SEASON, PersistentDataType.INTEGER, season.value());
                    pdc.set(ItemKeys.CAUGHT_AT, PersistentDataType.LONG, caughtAt.toEpochMilli());
                    if (uid != null) {
                        pdc.set(ItemKeys.UID, PersistentDataType.STRING, uid.toString());
                    }
                });
        if (!rare && uid != null) {
            HarborItem.Fish fish =
                    new HarborItem.Fish(
                            def.id(),
                            size,
                            quality,
                            catcher,
                            season,
                            caughtAt,
                            uid,
                            CURRENT_VERSION);
            var _ =
                    db.asyncVoid(c -> FishLedger.insert(c, uid, fish))
                            .exceptionally(
                                    e -> {
                                        log.error("고유 ID 장부 기록 실패: {} {}", def.id(), uid, e);
                                        return null;
                                    });
        }
        return stack;
    }

    @Override
    public Optional<HarborItem> read(ItemStack stack) {
        if (stack.isEmpty()) {
            return Optional.empty();
        }
        PersistentDataContainerView pdc = stack.getPersistentDataContainer();
        String rawId = pdc.get(ItemKeys.ID, PersistentDataType.STRING);
        if (rawId == null) {
            return Optional.empty();
        }
        Integer storedVersion = pdc.get(ItemKeys.VERSION, PersistentDataType.INTEGER);
        int version = storedVersion == null ? 0 : storedVersion;
        try {
            HarborId id = HarborId.parse(rawId);
            if (!id.hasPrefix(FishId.PREFIX)) {
                return Optional.of(new HarborItem.Plain(new ItemId(id), version));
            }
            Double size = pdc.get(ItemKeys.SIZE, PersistentDataType.DOUBLE);
            Integer quality = pdc.get(ItemKeys.QUALITY, PersistentDataType.INTEGER);
            String catcher = pdc.get(ItemKeys.CATCHER, PersistentDataType.STRING);
            String catcherName = pdc.get(ItemKeys.CATCHER_NAME, PersistentDataType.STRING);
            Integer fishSeason = pdc.get(ItemKeys.SEASON, PersistentDataType.INTEGER);
            Long caughtAt = pdc.get(ItemKeys.CAUGHT_AT, PersistentDataType.LONG);
            String uid = pdc.get(ItemKeys.UID, PersistentDataType.STRING);
            if (size == null
                    || quality == null
                    || catcher == null
                    || fishSeason == null
                    || caughtAt == null) {
                log.warn("어종 아이템 데이터가 빠졌습니다: {}", rawId);
                return Optional.empty();
            }
            return Optional.of(
                    new HarborItem.Fish(
                            new FishId(id),
                            size,
                            Quality.of(quality),
                            new PlayerRef(
                                    UUID.fromString(catcher),
                                    catcherName == null ? "?" : catcherName),
                            new SeasonId(fishSeason),
                            Instant.ofEpochMilli(caughtAt),
                            uid == null ? null : UUID.fromString(uid),
                            version,
                            pdc.has(ItemKeys.YOONSEUL, PersistentDataType.BYTE)));
        } catch (IllegalArgumentException e) {
            log.warn("잘못된 Harbor 아이템 데이터: {} ({})", rawId, e.getMessage());
            return Optional.empty();
        }
    }

    @Override
    public boolean upgrade(ItemStack stack) {
        Optional<HarborItem> item = read(stack);
        if (item.isEmpty() || item.get().version() >= CURRENT_VERSION) {
            return false;
        }
        // v0 → v1: only adds the version key (no format change). Add step-by-step conversions for
        // later versions here.
        stack.editPersistentDataContainer(
                pdc -> pdc.set(ItemKeys.VERSION, PersistentDataType.INTEGER, CURRENT_VERSION));
        return true;
    }

    /**
     * Aligns Harbor item models in an inventory with the current settings ({@link ItemModels}) (on
     * login). Removes an attached harbor: model that cannot be used now (disabled or missing from
     * the resource pack), and attaches the definition's model to items without one if it is usable.
     * Usable models (skins etc.) are left as is. Fish also get their name and lore rewritten when
     * the wording or colors of those lines changed since they were caught.
     *
     * @return number of slots changed
     */
    public int syncModels(Inventory inventory) {
        ContentSnapshot snapshot = content.get();
        int changed = 0;
        for (int slot = 0; slot < inventory.getSize(); slot++) {
            ItemStack stack = inventory.getItem(slot);
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            Optional<HarborItem> item = read(stack);
            if (item.isEmpty()) {
                if (UsageTags.ingredient(stack)) {
                    inventory.setItem(slot, stack);
                    changed++;
                }
                continue;
            }
            boolean fixed = false;
            if (stack.isDataOverridden(DataComponentTypes.ITEM_MODEL)) {
                Key current = stack.getData(DataComponentTypes.ITEM_MODEL);
                if (current != null
                        && current.namespace().equals("harbor")
                        && !ItemModels.available(snapshot, current.asString())) {
                    stack.resetData(DataComponentTypes.ITEM_MODEL);
                    fixed = true;
                }
            } else {
                fixed = ItemModels.apply(stack, modelOf(snapshot, item.get()), snapshot);
            }
            if (item.get() instanceof HarborItem.Fish fish
                    && refreshFishText(stack, fish, snapshot)) {
                fixed = true;
            }
            if (item.get() instanceof HarborItem.Plain plain) {
                if (StarterTools.prepare(stack, plain.id())) fixed = true;
                fixed |= UsageTags.apply(stack, plain.id());
                var def = snapshot.get(ItemDef.TYPE, plain.id().id());
                if (def.isPresent()
                        && (plain.id().id().hasPrefix("item/food/")
                                || sharedIsletModel(
                                        plain.id(),
                                        stack.getData(DataComponentTypes.ITEM_MODEL)))) {
                    var expected = def.get().model();
                    if (ItemModels.available(snapshot, expected)
                            && !Key.key(expected)
                                    .equals(stack.getData(DataComponentTypes.ITEM_MODEL)))
                        fixed |= ItemModels.apply(stack, expected, snapshot);
                }
                if (def.isPresent() && plain.id().equals(GatheringDrops.RAKE)) {
                    ItemDef rake = def.get();
                    ItemStack copy = stack.clone();
                    decorate(
                            copy,
                            rake.name(),
                            rake.grade(),
                            rake.model(),
                            itemLines(rake, lore(rake.lore())));
                    if (!copy.isSimilar(stack)) {
                        stack = copy;
                        fixed = true;
                    }
                } else if (def.isPresent() && def.get().stats().containsKey("rpg_attack")) {
                    fixed |= refreshWeapon(stack);
                } else if (def.isPresent() && refreshBase(stack, def.get())) {
                    fixed = true;
                    UsageTags.apply(stack, plain.id());
                }
            }
            // Upgrade only existing lore text; keep identity, stats and ownership data.
            var previous = stack.getData(DataComponentTypes.LORE);
            if (previous != null) {
                var updated = previous.lines().stream().map(ClickHints::decorate).toList();
                if (!updated.equals(previous.lines())) {
                    stack.setData(DataComponentTypes.LORE, ItemLore.lore(updated));
                    fixed = true;
                }
            }
            if (fixed) {
                inventory.setItem(slot, stack);
                changed++;
            }
        }
        return changed;
    }

    // Only replace a recognizable generated prefix. Preserve chef, ownership and custom suffixes.
    private boolean refreshBase(ItemStack stack, ItemDef def) {
        if (GearStatLines.isGear(def.type())) return false;
        var current = stack.getData(DataComponentTypes.LORE);
        if (current == null) return false;
        var legacy = lore(def.lore());
        if (def.type() == ItemDef.Type.BAIT) baitStats(def, legacy, true);
        int cut = matchingPrefix(current.lines(), legacy);
        if (cut == 0 && def.type() == ItemDef.Type.BAIT) {
            var plain =
                    net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer
                            .plainText();
            var oldBait =
                    legacy.stream()
                            .map(
                                    c ->
                                            (Component)
                                                    Component.text(
                                                            plain.serialize(c)
                                                                    .replace(
                                                                            "희귀 이상 가중치", "희귀 이상 확률")
                                                                    .replace(
                                                                            "영웅 이상 가중치", "영웅 이상 확률")
                                                                    .replace(
                                                                            "왼손에 들거나 /미끼로 선택",
                                                                            "왼손에 들거나 /미끼로 골라서 사용")))
                            .toList();
            cut = matchingPrefix(current.lines(), oldBait);
        }
        if (cut == 0 && ItemHints.key(def.id().id().path(), def.type().key()) != null) {
            // Match the pre-guide layout, including generated stats, before replacing any text.
            cut = matchingPrefix(current.lines(), itemLines(def, lore(def.lore()), 0, false));
        }
        if (cut == 0) return false;
        var updated = new ArrayList<>(itemLines(def, lore(def.lore())));
        updated.addAll(current.lines().subList(cut, current.lines().size()));
        if (updated.size() > 256 || updated.equals(current.lines())) return false;
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(updated));
        return true;
    }

    // Replace only the previous shared icon. A different model may be a deliberate skin.
    static boolean sharedIsletModel(ItemId id, @Nullable Key current) {
        if (current == null) return false;
        String model = current.asString();
        return switch (id.id().path()) {
            case "item/islet/key" -> model.equals("minecraft:tripwire_hook");
            case "item/islet/shell" -> model.equals("harbor:material/clam");
            case "item/islet/coral" -> model.equals("harbor:material/coral_fragment");
            case "item/islet/tablet" -> model.equals("harbor:tool/sea_chart");
            case "item/islet/relic" -> model.equals("harbor:material/boss_scale");
            default -> false;
        };
    }

    static int matchingPrefix(List<Component> current, List<Component> legacy) {
        if (legacy.isEmpty() || current.size() < legacy.size()) return 0;
        var plain =
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText();
        for (int i = 0; i < legacy.size(); i++) {
            if (!plain.serialize(current.get(i)).equals(plain.serialize(legacy.get(i)))) return 0;
        }
        return legacy.size();
    }

    private List<Component> fishLore(
            FishDef def, double size, Quality quality, String catcher, Instant caughtAt) {
        List<Component> lore = new ArrayList<>();
        lore.add(
                line(
                        "item.fish.grade",
                        Placeholder.component(
                                "grade", messages.get("item.grade." + def.grade().key()))));
        lore.add(line("item.fish.quality", Placeholder.component("quality", stars(quality))));

        lore.add(
                line(
                        "item.fish.size",
                        Placeholder.unparsed("size", String.format(Locale.ROOT, "%.1f", size))));
        lore.add(line("item.fish.catcher", Placeholder.unparsed("catcher", catcher)));
        lore.add(
                line(
                        "item.fish.date",
                        Placeholder.unparsed("date", DATE.format(caughtAt.atZone(zone)))));
        lore.add(Component.empty());
        content.get()
                .get(RegionDef.TYPE, def.region().id())
                .ifPresent(
                        region ->
                                lore.add(
                                        line(
                                                "tooltip.habitat",
                                                Placeholder.unparsed("region", region.name()))));
        lore.add(
                line(
                        "tooltip.hours",
                        Placeholder.unparsed("hours", FishHours.display(def.time()))));
        lore.add(Component.empty());
        lore.add(messages.get("tooltip.quick_use.fish"));
        lore.addAll(lore(def.lore()));
        return MenuLore.tidy(lore);
    }

    /** Quality as the pack's star pictures, or as ★☆ text while the pack is off. */
    private Component stars(Quality quality) {
        return QualityStars.of(quality, content.get().single(Balance.TYPE));
    }

    /**
     * Rewrites a caught fish's name and lore in the current wording (colors included) if they
     * differ. Fish of a species that no longer exists are left alone.
     */
    private boolean refreshFishText(
            ItemStack stack, HarborItem.Fish fish, ContentSnapshot snapshot) {
        Optional<FishDef> found = snapshot.get(FishDef.TYPE, fish.species().id());
        if (found.isEmpty()) {
            return false;
        }
        FishDef def =
                fish.yoonseul()
                        ? wiki.creeper.harbor.core.api.Yoonseul.skin(found.get())
                        : found.get();
        Component name =
                messages.get(
                        "item.name." + def.grade().key(), Placeholder.unparsed("name", def.name()));
        List<Component> lore =
                fishLore(
                        def, fish.sizeCm(), fish.quality(), fish.catcher().name(), fish.caughtAt());
        ItemLore current = stack.getData(DataComponentTypes.LORE);
        if (name.equals(stack.getData(DataComponentTypes.ITEM_NAME))
                && current != null
                && lore.equals(current.lines())) {
            return false;
        }
        stack.setData(DataComponentTypes.ITEM_NAME, name);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        return true;
    }

    private static @Nullable String modelOf(ContentSnapshot snapshot, HarborItem item) {
        return switch (item) {
            case HarborItem.Plain plain ->
                    snapshot.get(ItemDef.TYPE, plain.id().id()).map(ItemDef::model).orElse(null);
            case HarborItem.Fish fish ->
                    snapshot.get(FishDef.TYPE, fish.species().id())
                            .map(
                                    d ->
                                            fish.yoonseul()
                                                    ? wiki.creeper.harbor.core.api.Yoonseul.model(d)
                                                    : d.model())
                            .orElse(null);
        };
    }

    // ------------------------------------------------------------------ Internal

    private void decorate(
            ItemStack stack, String name, Grade grade, String model, List<Component> lore) {
        stack.setData(
                DataComponentTypes.ITEM_NAME,
                messages.get("item.name." + grade.key(), Placeholder.unparsed("name", name)));
        ContentSnapshot snapshot = content.get();
        Balance balance = snapshot.single(Balance.TYPE);
        ItemModels.apply(stack, model, snapshot);
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lore));
        // Styles are pack sprites: without the pack the client would draw a missing texture
        if (ItemModels.enabled(balance)) {
            balance.string("items.tooltip_style." + grade.key())
                    .ifPresent(
                            style ->
                                    stack.setData(
                                            DataComponentTypes.TOOLTIP_STYLE, Key.key(style)));
        }
    }

    /**
     * Effect lines of bait items from their stats (messages item.stat.&lt;key&gt;, in key order;
     * keys without a message are not shown) and the usage hint (proposed). Fishing gear gets its
     * stat block instead ({@link GearStatLines}).
     */
    private List<Component> itemLines(ItemDef def, List<Component> lore) {
        return itemLines(def, lore, 0);
    }

    @Override
    public boolean refreshWeapon(ItemStack stack) {
        if (!(read(stack).orElse(null) instanceof HarborItem.Plain item)
                || !RpgWeapon.isNet(item.id())) return false;
        var def = content.get().get(ItemDef.TYPE, item.id().id()).orElse(null);
        if (def == null) return false;
        int level =
                stack.getPersistentDataContainer()
                        .getOrDefault(
                                new org.bukkit.NamespacedKey("harbor", "forge_level"),
                                org.bukkit.persistence.PersistentDataType.INTEGER,
                                0);
        var lines = itemLines(def, lore(def.lore()), level);
        ItemLore old = stack.getData(DataComponentTypes.LORE);
        if (old != null && old.lines().equals(lines)) return false;
        stack.setData(DataComponentTypes.LORE, ItemLore.lore(lines));
        return true;
    }

    private List<Component> itemLines(ItemDef def, List<Component> lore, int level) {
        return itemLines(def, lore, level, true);
    }

    private List<Component> itemLines(
            ItemDef def, List<Component> lore, int level, boolean guides) {
        var weapon = RpgWeapon.from(def, content.get().single(Balance.TYPE));
        boolean rake = def.id().equals(GatheringDrops.RAKE);
        if (rake || weapon.isPresent()) {
            var lines = new ArrayList<Component>();
            lines.add(
                    line(
                            rake ? "gather.equipment" : "rpg.weapon",
                            Placeholder.component(
                                    "grade",
                                    line(
                                            "item.fish.grade",
                                            Placeholder.component(
                                                    "grade",
                                                    messages.get(
                                                            "item.grade." + def.grade().key()))))));
            if (rake && guides && ItemHints.add(messages, def, lines)) {
                // Keep the description and purchase location, replacing only the two old
                // directions.
                lore =
                        lore.stream()
                                .filter(
                                        part -> {
                                            String plain =
                                                    net.kyori.adventure.text.serializer.plain
                                                            .PlainTextComponentSerializer
                                                            .plainText()
                                                            .serialize(part);
                                            return !plain.startsWith("주 손에 들고 반짝임")
                                                    && !plain.startsWith("우클릭한 뒤 게이지");
                                        })
                                .toList();
            }
            if (weapon.isEmpty()) {
                if (!lore.isEmpty()) lines.add(Component.empty());
                lines.addAll(lore);
                return MenuLore.tidy(lines);
            }
            var base = weapon.get();
            var stats = base.forged(level);
            lines.add(Component.empty());
            lines.add(
                    line(
                            "rpg.attack",
                            Placeholder.component(
                                    "amount",
                                    Component.text(
                                            stats.attack(),
                                            ItemService.statColor(
                                                    stats.attack(), base.attack())))));
            lines.add(
                    line(
                            "rpg.interval",
                            Placeholder.component(
                                    "seconds",
                                    Component.text(
                                            stats.seconds(),
                                            ItemService.statColor(
                                                    stats.hitTicks(), base.hitTicks())))));
            if (guides && ItemHints.add(messages, def, lines)) {
                lore =
                        lore.stream()
                                .filter(
                                        part ->
                                                !net.kyori.adventure.text.serializer.plain
                                                        .PlainTextComponentSerializer.plainText()
                                                        .serialize(part)
                                                        .equals("주 손에 들고 몬스터를 좌클릭하세요."))
                                .toList();
            }
            if (!lore.isEmpty()) lines.add(Component.empty());
            lines.addAll(lore);
            return MenuLore.tidy(lines);
        }
        var info = new ArrayList<Component>();
        String kind = "tooltip.kind." + def.type().key();
        info.add(
                messages.get(
                        "tooltip.header",
                        Placeholder.component(
                                "grade", messages.get("item.grade." + def.grade().key())),
                        Placeholder.component("kind", messages.get(kind))));
        if (!def.tradeable()) info.add(messages.get("tooltip.bound"));
        if (GearStatLines.isGear(def.type())) {
            info.addAll(
                    GearStatLines.lines(
                            def,
                            content.get().get(ItemDef.TYPE, def.id().id()).orElse(def).stats(),
                            messages,
                            content.get().single(Balance.TYPE)));
        }
        var food = def.components().food();
        if (food != null)
            info.add(
                    line(
                            "tooltip.nutrition",
                            Placeholder.unparsed("amount", String.valueOf(food.nutrition()))));
        String source = "gather.source." + def.id().id().name();
        if (def.type() == ItemDef.Type.MATERIAL && messages.has(source))
            info.add(messages.get(source));
        for (var service :
                org.bukkit.Bukkit.getServicesManager().getRegistrations(ItemGuide.class)) {
            info.addAll(service.getProvider().describe(def));
        }
        if (def.type() == ItemDef.Type.BAIT) baitStats(def, info, false);
        String help = "tooltip.action." + def.type().key();
        if (!guides || !ItemHints.add(messages, def, info)) {
            if (def.type() == ItemDef.Type.BAIT)
                info.add(line("item.bait.hint", TagResolver.empty()));
            if (messages.has(help)) info.add(messages.get(help));
        }
        if (def.type() == ItemDef.Type.FOOD && def.tradeable() && def.buyPrice().isEmpty())
            info.add(messages.get("tooltip.sale"));
        info.add(Component.empty());
        info.addAll(lore);
        return MenuLore.tidy(info);
    }

    private void baitStats(ItemDef def, List<Component> lore, boolean legacy) {
        for (var e : new java.util.TreeMap<>(def.stats()).entrySet()) {
            String key = "item.stat." + e.getKey();
            if (!messages.has(key)) {
                continue;
            }
            double v = e.getValue();
            String percent = String.format(Locale.ROOT, "%+.0f", v * 100).replace("-", "−");
            String value =
                    v == Math.rint(v)
                            ? String.valueOf((long) v)
                            : String.format(Locale.ROOT, "%.2f", v);
            lore.add(
                    line(
                            key,
                            TagResolver.resolver(
                                    Placeholder.unparsed("percent", percent),
                                    Placeholder.unparsed("value", value))));
        }
        if (legacy) lore.add(line("item.bait.hint", TagResolver.empty()));
    }

    /** Lore text (designers may use MiniMessage formatting). Turns off the default italics. */
    private static List<Component> lore(List<String> lines) {
        List<Component> result = new ArrayList<>();
        for (String raw : wrap(lines)) {
            result.add(
                    MiniMessage.miniMessage()
                            .deserialize(ClickHints.template(raw))
                            // The client's own lore color (dark purple) is unreadable on the
                            // pack's plum tooltip
                            .colorIfAbsent(NamedTextColor.GRAY)
                            .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE));
        }
        return result;
    }

    /**
     * Breaks long plain lines at spaces so a tooltip stays about {@link #WRAP_WIDTH} GUI pixels
     * wide. Lines with MiniMessage tags are left as written (a break could split a tag).
     */
    static List<String> wrap(List<String> lines) {
        List<String> out = new ArrayList<>();
        for (String raw : lines) {
            if (raw.indexOf('<') >= 0) {
                out.add(raw);
                continue;
            }
            StringBuilder current = new StringBuilder();
            int width = 0;
            for (String word : raw.split(" ", -1)) {
                int w = width(word);
                if (current.length() > 0 && width + SPACE_WIDTH + w > WRAP_WIDTH) {
                    out.add(current.toString());
                    current.setLength(0);
                    width = 0;
                }
                if (current.length() > 0) {
                    current.append(' ');
                    width += SPACE_WIDTH;
                }
                current.append(word);
                width += w;
            }
            out.add(current.toString());
        }
        return out;
    }

    /** Rough width in GUI pixels: wide glyphs (Hangul, CJK) 9, everything else 6. */
    private static int width(String text) {
        int w = 0;
        for (int i = 0; i < text.length(); i++) {
            w += text.charAt(i) >= 0x1100 ? 9 : 6;
        }
        return w;
    }

    private Component line(String key, TagResolver resolver) {
        return messages.get(key, resolver)
                .decorationIfAbsent(TextDecoration.ITALIC, TextDecoration.State.FALSE);
    }

    private static Material material(String key) {
        Material material = Material.matchMaterial(key);
        if (material == null) {
            // The content loader validates this beforehand, so reaching here is a code bug
            throw new IllegalStateException("바닐라 아이템이 아닙니다: " + key);
        }
        return material;
    }
}
