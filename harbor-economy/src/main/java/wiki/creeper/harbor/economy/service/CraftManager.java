package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import io.papermc.paper.datacomponent.item.ItemLore;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicReference;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.Keyed;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.QualityStars;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.core.item.FishLedger;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.api.CraftService;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.api.event.ItemCraftedEvent;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.content.RecipeDef;
import wiki.creeper.harbor.economy.content.StationDef;
import wiki.creeper.harbor.fishing.api.CbtWaters;
import wiki.creeper.harbor.season.api.WeeklyLimitService;

/**
 * Crafting (docs 20 7.4 crafting, "13. Crafting · Shop prices" ch. 3). Clicking a station shows
 * only that place's recipes. Flow: take materials from the inventory and hold them → in one
 * transaction, Season WeeklyLimitService.tryConsume (key craft:<recipe>, when there is a weekly
 * limit) + take(CRAFT_COST) + ledger DESTROYED for unique fish used as materials → after commit,
 * give the result (mailbox on overflow); on failure, return the materials.
 *
 * <p>Unlocks: job_tier and level (Core player), feature (modifier raised by a skill), flags
 * (visited/<region> set by World, quest/<path> set by Quest — proposed). Material saving: the
 * production line "Artisan's Hand" (craft_material_save) rounds up gear materials (count × (1 −
 * saving)); "Bait Artisan" (bait_craft_bonus) gives +1 bait result per rank. The gold cost is not
 * reduced.
 */
public final class CraftManager implements CraftService {

    private static final StatKey MATERIAL_SAVE = StatKey.of("craft_material_save");
    private static final StatKey BAIT_BONUS = StatKey.of("bait_craft_bonus");

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final MailManager mail;
    final Kitchen kitchen;
    private final TradeGuard guard;
    private final StationManager stations;

    public CraftManager(
            HarborApi api,
            Tasks tasks,
            Logger log,
            MailManager mail,
            TradeGuard guard,
            StationManager stations) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.mail = mail;
        this.guard = guard;
        this.stations = stations;
        this.kitchen = new Kitchen(api, tasks, stations, this, guard, mail);
    }

    EconomyBalance balance() {
        return new EconomyBalance(
                api.content()
                        .snapshot()
                        .single(wiki.creeper.harbor.common.content.type.Balance.TYPE));
    }

    public Kitchen kitchen() {
        return kitchen;
    }

    @Override
    public boolean openStation(Player player, HarborId stationId) {
        Optional<StationDef> station = stations.get(stationId);
        if (station.isEmpty() || station.get().kind().craftStation().isEmpty()) {
            return false;
        }
        open(
                player,
                station.get().kind().craftStation().get(),
                Component.text(station.get().name()));
        return true;
    }

    @Override
    public boolean openKind(Player player, String kind) {
        Optional<RecipeDef.Station> station =
                Keyed.fromKey(RecipeDef.Station.class, kind.toLowerCase(Locale.ROOT));
        if (station.isEmpty()) {
            return false;
        }
        open(
                player,
                station.get(),
                api.messages().get("economy.craft.station." + station.get().key()));
        return true;
    }

    /** /제작: the screen of a nearby station. False if none. */
    public boolean openNearby(Player player) {
        Optional<StationDef> near = stations.nearestCraft(player, balance().craftStationRadius());
        return near.isPresent() && openStation(player, near.get().id());
    }

    void open(Player player, RecipeDef.Station station, Component title) {
        if (station == RecipeDef.Station.COOKING) {
            kitchen.open(player);
            return;
        }
        List<RecipeDef> recipes =
                api.content().snapshot().all(RecipeDef.TYPE).values().stream()
                        .filter(r -> r.station() == station)
                        .sorted(Comparator.comparing(RecipeDef::id))
                        .toList();
        if (recipes.isEmpty()) {
            api.messages().send(player, "economy.craft.none");
            return;
        }
        // One preview snapshot per menu. Confirmation always allocates from live inventory.
        var preview = slots(player);
        PagedMenu<RecipeDef> menu =
                new PagedMenu<>(
                        title,
                        6,
                        recipes,
                        recipe ->
                                new PagedMenu.Entry(
                                        icon(player, recipe, preview), e -> start(player, recipe)),
                        named(Material.ARROW, "economy.craft.previous"),
                        named(Material.ARROW, "economy.craft.next"));
        menu.show(player, 0);
    }

    private ItemStack named(Material material, String key) {
        ItemStack stack = ItemStack.of(material);
        stack.setData(DataComponentTypes.ITEM_NAME, api.messages().get(key));
        return stack;
    }

    Optional<ItemDef> resultDef(RecipeDef recipe) {
        return api.content().snapshot().get(ItemDef.TYPE, recipe.result().id());
    }

    private ItemStack icon(Player player, RecipeDef recipe, List<CraftMath.Slot> slots) {
        Optional<ItemDef> def = resultDef(recipe);
        if (def.isEmpty()) {
            return ItemStack.of(Material.BARRIER);
        }
        UUID uuid = player.getUniqueId();
        int amount = resultAmount(uuid, recipe);
        ItemStack stack = api.items().create(def.get(), Math.min(amount, 64));
        List<Component> lore =
                new ArrayList<>(
                        Optional.ofNullable(stack.getData(DataComponentTypes.LORE))
                                .map(ItemLore::lines)
                                .orElse(List.of()));
        if (!lore.isEmpty()) {
            lore.add(Component.empty());
        }
        lore.add(api.messages().get("economy.craft.lore.header"));
        for (CraftMath.Need need : needs(uuid, recipe)) {
            boolean have = CraftMath.allocate(List.of(need), slots, this::fish).isPresent();
            lore.add(
                    api.messages()
                            .get(
                                    have ? "economy.craft.lore.have" : "economy.craft.lore.missing",
                                    Placeholder.component(
                                            "name", ingredientName(need.ingredient())),
                                    Placeholder.unparsed("count", String.valueOf(need.count()))));
            if (need.ingredient() instanceof RecipeDef.Item i) {
                String source = "gather.source." + i.item().id().name();
                if (api.messages().has(source)) lore.add(api.messages().get(source));
            }
        }
        if (recipe.gold() > 0) {
            lore.add(
                    api.messages()
                            .get(
                                    "economy.craft.lore.gold",
                                    Placeholder.unparsed("cost", String.valueOf(recipe.gold()))));
        }
        if (recipe.weeklyLimit() > 0) {
            lore.add(
                    api.messages()
                            .get(
                                    "economy.craft.lore.weekly",
                                    Placeholder.unparsed(
                                            "limit", String.valueOf(recipe.weeklyLimit()))));
        }
        String locked = lockReason(player, recipe);
        lore.add(Component.empty());
        lore.add(
                locked != null
                        ? api.messages().get(locked, unlockTags(recipe))
                        : api.messages().get("economy.craft.lore.click"));
        stack.setData(
                DataComponentTypes.LORE,
                ItemLore.lore(
                        lore.stream()
                                .map(
                                        c ->
                                                c.decorationIfAbsent(
                                                        TextDecoration.ITALIC,
                                                        TextDecoration.State.FALSE))
                                .toList()));
        return stack;
    }

    Component ingredientName(RecipeDef.Ingredient ingredient) {
        return new IngredientNames(api).describe(ingredient);
    }

    private net.kyori.adventure.text.minimessage.tag.resolver.TagResolver unlockTags(
            RecipeDef recipe) {
        RecipeDef.Unlock u = recipe.unlock();
        var visited = u.visited();
        return net.kyori.adventure.text.minimessage.tag.resolver.TagResolver.resolver(
                Placeholder.unparsed("tier", String.valueOf(u.jobTier())),
                Placeholder.unparsed("level", String.valueOf(u.level())),
                Placeholder.unparsed(
                        "region",
                        visited == null ? "" : new IngredientNames(api).regionName(visited)));
    }

    // ------------------------------------------------------------------ Rules

    Optional<FishDef> fish(FishId id) {
        return api.content().snapshot().get(FishDef.TYPE, id.id());
    }

    List<CraftMath.Need> needs(UUID uuid, RecipeDef recipe) {
        return CraftMath.needs(
                recipe, api.modifiers().value(uuid, MATERIAL_SAVE), balance().craftMaxSave());
    }

    private int resultAmount(UUID uuid, RecipeDef recipe) {
        return CraftMath.resultAmount(
                recipe.amount(), recipe.category(), api.modifiers().value(uuid, BAIT_BONUS));
    }

    /** Notice message key if locked, otherwise null. */
    @Nullable String lockReason(Player player, RecipeDef recipe) {
        if (CbtWaters.beta(api.infra().season().value())
                && switch (recipe.id().name()) {
                    case "deep_pressure_rod",
                            "deep_gear_reel",
                            "void_rod",
                            "chorus_bait",
                            "deep_glow_bait",
                            "summon_white_sturgeon",
                            "summon_trench_giant_squid",
                            "summon_void_nebula",
                            "fjord_soup",
                            "smelt_fry",
                            "salmon_pot",
                            "cod_fillet",
                            "smoked_herring",
                            "smoked_salmon",
                            "sable_grill",
                            "abyss_pot",
                            "star_slice",
                            "void_stock",
                            "fjord_braise",
                            "dawn_grill",
                            "trench_hotpot" ->
                            true;
                    default -> false;
                }) return "economy.craft.locked.quest";
        RecipeDef.Unlock u = recipe.unlock();
        HarborPlayer hp = api.players().get(player);
        if (hp.jobTier().level() < u.jobTier()) {
            return "economy.craft.locked.tier";
        }
        if (hp.level() < u.level()) {
            return "economy.craft.locked.level";
        }
        String feature = u.feature();
        if (feature != null
                && api.modifiers().value(player.getUniqueId(), StatKey.of(feature)) < 1) {
            String key = "economy.craft.locked.feature." + feature;
            return api.messages().has(key) ? key : "economy.craft.locked.feature.default";
        }
        var visited = u.visited();
        if (visited != null
                && !api.flags().hasPlayer(player.getUniqueId(), RecipeDef.visitedFlag(visited))) {
            return "economy.craft.locked.visited";
        }
        var quest = u.quest();
        if (quest != null
                && !api.flags().hasPlayer(player.getUniqueId(), RecipeDef.questFlag(quest))) {
            return "economy.craft.locked.quest";
        }
        for (String flag : u.flags()) {
            if (!api.flags().hasPlayer(player.getUniqueId(), flag)) {
                return "economy.craft.locked.flag";
            }
        }
        return null;
    }

    List<CraftMath.Slot> slots(Player player) {
        PlayerInventory inv = player.getInventory();
        List<CraftMath.Slot> slots = new ArrayList<>();
        for (int i = 0; i < 36; i++) {
            ItemStack stack = inv.getItem(i);
            if (stack == null || stack.isEmpty() || ItemLock.locked(stack)) {
                continue;
            }
            Optional<HarborItem> item = api.items().read(stack);
            if (item.orElse(null) instanceof HarborItem.Fish fish
                    && (fish.yoonseul() || !CraftMath.usable(fish, this::fish))) continue;
            slots.add(
                    new CraftMath.Slot(
                            i,
                            item.orElse(null),
                            item.isPresent() ? null : stack.getType().getKey().asString(),
                            stack.getAmount()));
        }
        return slots;
    }

    private List<CraftMath.Slot> automatic(Player player) {
        return slots(player).stream()
                .sorted(Comparator.comparingInt(CraftMath::ingredientOrder))
                .toList();
    }

    // ------------------------------------------------------------------ Crafting

    private void start(Player player, RecipeDef recipe) {
        String locked = lockReason(player, recipe);
        if (locked != null) {
            api.messages().send(player, locked, unlockTags(recipe));
            return;
        }
        UUID uuid = player.getUniqueId();
        Optional<Map<Integer, Integer>> plan =
                CraftMath.allocate(needs(uuid, recipe), automatic(player), this::fish);
        if (plan.isEmpty()) {
            api.messages().send(player, "economy.craft.missing");
            return;
        }
        if (api.players().get(player).balance(Currency.GOLD) < recipe.gold()) {
            api.messages().send(player, "economy.craft.no_gold");
            return;
        }
        Optional<ItemDef> def = resultDef(recipe);
        if (def.isEmpty()) {
            return;
        }
        int amount = resultAmount(uuid, recipe);
        player.closeInventory();
        api.dialogs()
                .confirm(
                        player,
                        api.messages().get("economy.craft.title"),
                        List.of(
                                api.messages()
                                        .get(
                                                "economy.craft.body",
                                                Placeholder.unparsed("name", def.get().name()),
                                                Placeholder.unparsed(
                                                        "amount", String.valueOf(amount)),
                                                Placeholder.unparsed(
                                                        "cost", String.valueOf(recipe.gold())))),
                        api.messages().get("economy.craft.yes"),
                        api.messages().get("economy.craft.no"),
                        ok -> {
                            if (ok) {
                                var _ = craft(player, recipe, def.get());
                            }
                        });
    }

    @Override
    public CompletableFuture<TradeResult> craft(Player player, HarborId recipeId) {
        Optional<RecipeDef> recipe = api.content().snapshot().get(RecipeDef.TYPE, recipeId);
        Optional<ItemDef> def = recipe.flatMap(this::resultDef);
        if (recipe.isEmpty() || def.isEmpty()) {
            return done(TradeResult.Status.UNKNOWN);
        }
        if (recipe.get().station() == RecipeDef.Station.COOKING) {
            Kitchen.note(player, "요리는 /요리 에서 레시피를 배우고 재료를 하나씩 넣어 주세요.");
            return done(TradeResult.Status.LOCKED);
        }
        String locked = lockReason(player, recipe.get());
        if (locked != null) {
            api.messages().send(player, locked, unlockTags(recipe.get()));
            return done(TradeResult.Status.LOCKED);
        }
        if (api.players().get(player).balance(Currency.GOLD) < recipe.get().gold()) {
            api.messages().send(player, "economy.craft.no_gold");
            return done(TradeResult.Status.NO_GOLD);
        }
        return craft(player, recipe.get(), def.get());
    }

    private static CompletableFuture<TradeResult> done(TradeResult.Status status) {
        return CompletableFuture.completedFuture(TradeResult.of(status));
    }

    private CompletableFuture<TradeResult> craft(Player player, RecipeDef recipe, ItemDef result) {
        UUID uuid = player.getUniqueId();
        if (lockReason(player, recipe) != null) {
            return done(TradeResult.Status.LOCKED);
        }
        Optional<Map<Integer, Integer>> plan =
                CraftMath.allocate(needs(uuid, recipe), automatic(player), this::fish);
        if (plan.isEmpty()) {
            api.messages().send(player, "economy.craft.missing");
            return done(TradeResult.Status.MISSING);
        }
        return settle(player, recipe, result, plan.get(), null);
    }

    CompletableFuture<TradeResult> settle(
            Player player,
            RecipeDef recipe,
            ItemDef result,
            Map<Integer, Integer> allocation,
            @Nullable CookOrder order) {
        if (!player.isOnline()
                || !api.content()
                        .snapshot()
                        .get(RecipeDef.TYPE, recipe.id())
                        .filter(recipe::equals)
                        .isPresent()
                || !resultDef(recipe).filter(result::equals).isPresent()
                || (recipe.station() == RecipeDef.Station.COOKING) != (order != null)
                || (order != null && !order.recipe().equals(recipe.id().toString()))) {
            return done(TradeResult.Status.LOCKED);
        }
        PlayerInventory inv = player.getInventory();
        for (var take : allocation.entrySet()) {
            var stack = inv.getItem(take.getKey());
            if (stack == null
                    || take.getValue() <= 0
                    || stack.getAmount() < take.getValue()
                    || ItemLock.locked(stack)) return done(TradeResult.Status.MISSING);
        }
        UUID uuid = player.getUniqueId();
        Optional<TradeGuard.Ticket> ticket = guard.begin(uuid);
        if (ticket.isEmpty()) {
            api.messages().send(player, "economy.busy");
            return done(TradeResult.Status.BUSY);
        }
        // Hold: take from the assigned slots
        List<ItemStack> custody = new ArrayList<>();
        List<UUID> uids = new ArrayList<>();
        for (Map.Entry<Integer, Integer> take : allocation.entrySet()) {
            ItemStack stack = java.util.Objects.requireNonNull(inv.getItem(take.getKey()));
            ItemStack taken = stack.clone();
            taken.setAmount(take.getValue());
            custody.add(taken);
            api.items()
                    .read(taken)
                    .filter(i -> i instanceof HarborItem.Fish)
                    .map(i -> ((HarborItem.Fish) i).uid())
                    .ifPresent(
                            uid -> {
                                if (uid != null) {
                                    uids.add(uid);
                                }
                            });
            int left = stack.getAmount() - take.getValue();
            if (left <= 0) {
                inv.setItem(take.getKey(), null);
            } else {
                stack.setAmount(left);
            }
        }
        int amount = resultAmount(uuid, recipe) * (order == null ? 1 : order.batch());
        AtomicReference<String> reason = new AtomicReference<>("failed");
        WeeklyLimitService limits =
                recipe.weeklyLimit() > 0
                        ? api.service(WeeklyLimitService.class).orElse(null)
                        : null;
        if (recipe.weeklyLimit() > 0 && limits == null) {
            mail.giveOrMail(uuid, custody, "craft_return", "craft_fail:" + UUID.randomUUID());
            ticket.get().done();
            api.messages().send(player, "economy.craft.failed.season");
            return done(TradeResult.Status.FAILED);
        }
        String limitKey = WeeklyLimitService.craftKey(recipe.limitName());
        SqlConsumer extra =
                c -> {
                    if (limits != null
                            && !limits.tryConsume(c, uuid, limitKey, recipe.weeklyLimit())) {
                        reason.set("weekly");
                        throw new LedgerException(LedgerError.REJECTED, "주간 제작 한도");
                    }
                    if (order != null) order.recordMeal(c, uuid);
                    for (UUID uid : uids) {
                        if (!FishLedger.transition(
                                c, uid, FishLedger.State.ACTIVE, FishLedger.State.DESTROYED)) {
                            reason.set("ledger");
                            throw new LedgerException(
                                    LedgerError.REJECTED, "장부 상태가 ACTIVE가 아닌 재료: " + uid);
                        }
                    }
                };
        String ref = "craft:" + UUID.randomUUID();
        List<LedgerEntry> entries =
                recipe.gold() > 0
                        ? List.of(
                                new LedgerEntry(
                                        uuid,
                                        Currency.GOLD,
                                        -recipe.gold(),
                                        LedgerReason.CRAFT_COST,
                                        ref))
                        : List.of();
        return ticket.get()
                .track(Tx.run(api, tasks, entries, extra))
                .thenApply(
                        r -> {
                            LedgerError error = Tx.error(r);
                            if (error != null) {
                                mail.giveOrMail(uuid, custody, "craft_return", ref);
                                if (player.isOnline()) {
                                    api.messages()
                                            .send(
                                                    player,
                                                    error == LedgerError.INSUFFICIENT_FUNDS
                                                            ? "economy.craft.no_gold"
                                                            : "economy.craft.failed."
                                                                    + reason.get());
                                }
                                return TradeResult.of(
                                        error == LedgerError.INSUFFICIENT_FUNDS
                                                ? TradeResult.Status.NO_GOLD
                                                : "weekly".equals(reason.get())
                                                        ? TradeResult.Status.LIMIT
                                                        : TradeResult.Status.FAILED);
                            }
                            List<ItemStack> results = new ArrayList<>();
                            int left = amount;
                            while (left > 0) {
                                ItemStack one = api.items().create(result, 1);
                                int n = Math.min(left, one.getMaxStackSize());
                                ItemStack output = api.items().create(result, n);
                                if (order != null)
                                    order.finish(output, uuid, QualityStars.enabled(api));
                                results.add(output);
                                left -= n;
                            }
                            mail.giveOrMail(uuid, results, "craft_overflow", ref);
                            if (recipe.category() == RecipeDef.Category.BAIT) {
                                api.service(wiki.creeper.harbor.jobs.api.JobsService.class)
                                        .ifPresent(
                                                jobs ->
                                                        jobs.practice(
                                                                uuid,
                                                                wiki.creeper.harbor.jobs.api
                                                                        .Practice.PRODUCTION,
                                                                1));
                            }
                            log.info(
                                    "제작 {} {} x{} {}G ({})",
                                    player.getName(),
                                    recipe.id(),
                                    amount,
                                    recipe.gold(),
                                    ref);
                            Bukkit.getPluginManager()
                                    .callEvent(
                                            new ItemCraftedEvent(
                                                    uuid,
                                                    recipe.id(),
                                                    recipe.result(),
                                                    amount,
                                                    recipe.gold()));

                            return TradeResult.ok(recipe.gold(), amount);
                        });
    }

    /**
     * Repair cost basis: gold cost of the recipe that makes this item (gear without buy_price, docs
     * 20 7.4 repair).
     */
    OptionalLong recipeGold(ItemId item) {
        return api.content().snapshot().all(RecipeDef.TYPE).values().stream()
                .filter(r -> r.result().equals(item) && r.gold() > 0)
                .mapToLong(RecipeDef::gold)
                .min();
    }
}
