package wiki.creeper.harbor.economy.service;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.ToLongFunction;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.SkillId;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.ActivityFeed;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.item.FishLedger;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.api.event.FishSoldEvent;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.jobs.api.CapstoneState;
import wiki.creeper.harbor.jobs.api.JobsService;

/**
 * Fish selling (docs 20 7.4 sell flow). Shows fish in the inventory (or the held one) with a quote;
 * on confirmation, takes the items and holds them, then in one transaction pays gold (FISH_SELL,
 * reference ID = sale batch UUID) and switches the unique ID ledger to SOLD. On failure the items
 * are returned.
 *
 * <ul>
 *   <li>Bulk-sale slippage (proposed): selling more than 32 of one species at once prices that
 *       batch at the average of the current M and "the M after this sale is reflected" (economy
 *       line "Bulk Trade" bulk_sell_slip reduces the drop).
 *   <li>Bulk-buyer trade (economy line capstone): once a week, sells up to 64 fish of the same
 *       species as the held one at M = 1.0. Reason BIG_DEAL_SELL, reference ID = uuid + season +
 *       week, so a second payout in the same week is blocked by the ledger. Sales volume is added
 *       to market_sales as-is.
 * </ul>
 */
public final class SellService {

    /**
     * One sale candidate line (slot index and the item at that time). The slot is an inventory slot
     * or a sell chest slot.
     *
     * @param protection valuable fish protection reason ({@link SellProtection})
     */
    record Line(
            int slot,
            ItemStack stack,
            HarborItem.Fish fish,
            long cents,
            SellProtection.Reason protection) {}

    private static final StatKey BULK_SLIP = StatKey.of("bulk_sell_slip");
    private static final SkillId BIG_DEAL = SkillId.parse("skill/capstone/big_deal");

    private final HarborApi api;
    private final MarketEngine market;
    private final MailManager mail;
    private final TradeGuard guard;
    private final Logger log;

    public SellService(
            HarborApi api, MarketEngine market, MailManager mail, TradeGuard guard, Logger log) {
        this.api = api;
        this.market = market;
        this.mail = mail;
        this.guard = guard;
        this.log = log;
    }

    /**
     * /판매 손 · /판매 전부: quote confirmation Dialog. All skips valuable fish (locked, unique number,
     * ★5); the held item is sold as-is but noted in the confirmation message.
     *
     * @param heldOnly only the held item
     */
    public void open(Player player, boolean heldOnly) {
        int reserved =
                reserve(player, player.getInventory().getStorageContents()).values().stream()
                        .mapToInt(Integer::intValue)
                        .sum();
        if (reserved > 0)
            api.messages()
                    .send(
                            player,
                            "harbor_trade.saved",
                            Placeholder.unparsed("n", Integer.toString(reserved)));
        List<Line> lines = collect(player, heldOnly);
        if (lines.isEmpty()) {
            api.messages().send(player, "economy.sell.nothing");
            return;
        }
        long total = lines.stream().mapToLong(Line::cents).sum();
        List<net.kyori.adventure.text.Component> body = new ArrayList<>();
        body.add(
                api.messages()
                        .get(
                                "economy.sell.body",
                                Placeholder.unparsed("count", String.valueOf(count(lines))),
                                Placeholder.unparsed(
                                        "total",
                                        wiki.creeper.harbor.common.ledger.Gold.price(total))));
        if (lines.stream().anyMatch(l -> l.protection().protects())) {
            for (Line l : lines)
                if (l.fish().yoonseul())
                    body.add(
                            l.stack()
                                    .effectiveName()
                                    .append(
                                            net.kyori.adventure.text.Component.text(
                                                    " · 윤슬 개체를 판매하면 되돌릴 수 없어요.")));
            body.add(api.messages().get("economy.sell.protected_warning"));
        }
        api.dialogs()
                .confirm(
                        player,
                        api.messages().get("economy.sell.title"),
                        body,
                        api.messages().get("economy.sell.yes"),
                        api.messages().get("economy.sell.no"),
                        ok -> {
                            if (ok) {
                                var current = collect(player, heldOnly);
                                if (!lines.equals(current)) {
                                    api.messages().send(player, "economy.sell.nothing");
                                    return;
                                }
                                sell(player, heldOnly, total);
                            }
                        });
    }

    static int count(List<Line> lines) {
        return lines.stream().mapToInt(l -> l.stack().getAmount()).sum();
    }

    /**
     * Fish in inventory slots. price is per line (unit price × count); unit price comes from
     * pricer.
     */
    Map<Integer, Integer> reserve(Player player, @Nullable ItemStack[] items) {
        return api.service(wiki.creeper.harbor.core.api.DeliveryReserve.class)
                .map(service -> service.required(player, items))
                .orElse(Map.of());
    }

    private List<Line> scan(
            Player player, int from, int to, ToLongFunction<HarborItem.Fish> pricer) {
        PlayerInventory inv = player.getInventory();
        List<Line> lines = new ArrayList<>();
        Map<Integer, Integer> required = reserve(player, inv.getStorageContents());
        for (int slot = from; slot < to; slot++) {
            ItemStack stack = inv.getItem(slot);
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            int remain = stack.getAmount() - required.getOrDefault(slot, 0);
            if (remain > 0) line(slot, stack.asQuantity(remain), pricer).ifPresent(lines::add);
        }
        return lines;
    }

    private Optional<Line> line(int slot, ItemStack stack, ToLongFunction<HarborItem.Fish> pricer) {
        Optional<HarborItem> item = api.items().read(stack);
        if (item.isPresent() && item.get() instanceof HarborItem.Fish fish) {
            long unit = pricer.applyAsLong(fish);
            if (unit > 0) {
                return Optional.of(
                        new Line(
                                slot,
                                stack.clone(),
                                fish,
                                unit * stack.getAmount(),
                                protection(fish, stack)));
            }
        }
        return Optional.empty();
    }

    /** Valuable fish protection reason (locked → unique number → ★5). */
    static SellProtection.Reason protection(HarborItem.Fish fish, ItemStack stack) {
        return SellProtection.of(
                fish.quality().stars(),
                wiki.creeper.harbor.common.model.Quality.MAX,
                fish.uid() != null || fish.yoonseul(),
                ItemLock.locked(stack));
    }

    /**
     * Quote for sell chest slots (bulk-sale slippage included). Slot indexes are chest slots.
     * Non-fish or zero-value slots are skipped.
     *
     * @param contents chest slots (null and empty slots allowed)
     * @param slots number of slots to look at (from the front)
     */
    List<Line> boxLines(Player player, @Nullable ItemStack[] contents, int slots) {
        UUID uuid = player.getUniqueId();
        List<Line> lines = new ArrayList<>();
        for (int slot = 0; slot < Math.min(slots, contents.length); slot++) {
            ItemStack stack = contents[slot];
            if (stack == null || stack.isEmpty()) {
                continue;
            }
            line(slot, stack, f -> market.quoteCents(uuid, f).orElse(0)).ifPresent(lines::add);
        }
        return slip(uuid, lines);
    }

    /** Whether this item is a species that can go into the sell chest (regardless of value). */
    boolean isFish(ItemStack stack) {
        return !stack.isEmpty()
                && api.items().read(stack).filter(i -> i instanceof HarborItem.Fish).isPresent();
    }

    /** Protection reason of this item (NONE if not a fish). */
    SellProtection.Reason protectionOf(ItemStack stack) {
        Optional<HarborItem> item = stack.isEmpty() ? Optional.empty() : api.items().read(stack);
        return item.isPresent() && item.get() instanceof HarborItem.Fish fish
                ? protection(fish, stack)
                : SellProtection.Reason.NONE;
    }

    /**
     * Sells lines taken from the sell chest (the caller has already cleared the chest slots).
     * Transaction and failure return are the same as /판매.
     *
     * @return true if the trade started (false if one is in progress, in which case the caller
     *     returns the items)
     */
    boolean sellTaken(Player player, List<Line> lines) {
        return sellTakenResult(player, lines) != null;
    }

    /**
     * {@link #sellTaken} with the result. Null if the trade did not start (empty or one in
     * progress), in which case the caller returns the items.
     */
    @Nullable CompletableFuture<TradeResult> sellTakenResult(Player player, List<Line> lines) {
        long total = lines.stream().mapToLong(Line::cents).sum();
        if (lines.isEmpty() || total <= 0) {
            return null;
        }
        return commit(
                player,
                lines,
                total,
                LedgerReason.FISH_SELL,
                "sell:" + UUID.randomUUID(),
                null,
                false);
    }

    /**
     * Api sale (SaleService): the /판매 손 · 전부 flow without the confirmation dialog.
     *
     * @param species only this species (null = all)
     */
    CompletableFuture<TradeResult> sellNow(
            Player player, boolean heldOnly, @Nullable FishId species) {
        List<Line> lines = collect(player, heldOnly, species);
        long total = lines.stream().mapToLong(Line::cents).sum();
        if (lines.isEmpty() || total <= 0) {
            api.messages().send(player, "economy.sell.nothing");
            return CompletableFuture.completedFuture(TradeResult.of(TradeResult.Status.NOTHING));
        }
        CompletableFuture<TradeResult> started =
                commit(
                        player,
                        lines,
                        total,
                        LedgerReason.FISH_SELL,
                        "sell:" + UUID.randomUUID(),
                        null,
                        true);
        return started != null
                ? started
                : CompletableFuture.completedFuture(TradeResult.of(TradeResult.Status.BUSY));
    }

    private List<Line> collect(Player player, boolean heldOnly) {
        return collect(player, heldOnly, null);
    }

    private List<Line> collect(Player player, boolean heldOnly, @Nullable FishId species) {
        PlayerInventory inv = player.getInventory();
        int from = heldOnly ? inv.getHeldItemSlot() : 0;
        int to = heldOnly ? inv.getHeldItemSlot() + 1 : 36;
        UUID uuid = player.getUniqueId();
        List<Line> lines = scan(player, from, to, f -> market.quoteCents(uuid, f).orElse(0));
        if (!heldOnly) {
            // Sell-all skips valuable fish (they are sold only when placed in the sell screen and
            // confirmed)
            lines = lines.stream().filter(l -> !l.protection().protects()).toList();
        }
        if (species != null) {
            lines = lines.stream().filter(l -> l.fish().species().equals(species)).toList();
        }
        return slip(uuid, lines);
    }

    /**
     * Bulk-sale slippage: if a species' count exceeds the threshold, recompute its lines with the
     * adjusted factor.
     */
    private List<Line> slip(UUID uuid, List<Line> lines) {
        // Bulk-sale slippage: if a species' count exceeds the threshold, recompute its lines with
        // the adjusted factor
        Map<FishId, Integer> counts = new HashMap<>();
        for (Line line : lines) {
            counts.merge(line.fish().species(), line.stack().getAmount(), Integer::sum);
        }
        EconomyBalance b = market.balance();
        double slip = api.modifiers().apply(uuid, BULK_SLIP, 0);
        Map<FishId, Double> adjusted = new HashMap<>();
        counts.forEach(
                (fish, n) -> {
                    double now = market.coefficient(fish);
                    double coef = market.bulkCoefficient(fish, n, slip, b);
                    if (coef != now) {
                        adjusted.put(fish, coef);
                    }
                });
        if (adjusted.isEmpty()) {
            return lines;
        }
        List<Line> result = new ArrayList<>();
        for (Line line : lines) {
            Double coef = adjusted.get(line.fish().species());
            if (coef == null) {
                result.add(line);
                continue;
            }
            OptionalLong unit = market.quoteWithCents(uuid, line.fish(), coef);
            if (unit.isPresent() && unit.getAsLong() > 0) {
                result.add(
                        new Line(
                                line.slot(),
                                line.stack(),
                                line.fish(),
                                unit.getAsLong() * line.stack().getAmount(),
                                line.protection()));
            }
        }
        return result;
    }

    private void sell(Player player, boolean heldOnly, long quoted) {
        List<Line> lines = collect(player, heldOnly);
        long total = lines.stream().mapToLong(Line::cents).sum();
        if (lines.isEmpty()) {
            return;
        }
        if (total != quoted) {
            // If the quote changed due to the hourly market update or a reload, show it again
            api.messages().send(player, "economy.sell.requote");
            open(player, heldOnly);
            return;
        }
        var _ =
                commit(
                        player,
                        lines,
                        total,
                        LedgerReason.FISH_SELL,
                        "sell:" + UUID.randomUUID(),
                        null,
                        true);
    }

    /**
     * Hold → one transaction (gold + ledger SOLD + volume) → after commit, event; on failure,
     * return.
     *
     * @param fromInventory if true, take from inventory slots. If false, the caller (sell chest)
     *     already took them
     * @return the result once committed, or null if the trade did not start (one in progress)
     */
    private @Nullable CompletableFuture<TradeResult> commit(
            Player player,
            List<Line> lines,
            long total,
            LedgerReason reason,
            String ref,
            @Nullable Integer bigDealWeek,
            boolean fromInventory) {
        boolean bigDeal = bigDealWeek != null;
        UUID uuid = player.getUniqueId();
        Optional<TradeGuard.Ticket> ticket = guard.begin(uuid);
        if (ticket.isEmpty()) {
            api.messages().send(player, "economy.busy");
            return null;
        }
        // Hold: take it out of the inventory
        PlayerInventory inv = player.getInventory();
        List<ItemStack> custody = new ArrayList<>();
        for (Line line : lines) {
            if (fromInventory) {
                ItemStack current = java.util.Objects.requireNonNull(inv.getItem(line.slot()));
                int remaining = current.getAmount() - line.stack().getAmount();
                inv.setItem(line.slot(), remaining > 0 ? current.asQuantity(remaining) : null);
            }
            custody.add(line.stack());
        }
        List<UUID> uids = lines.stream().map(l -> l.fish().uid()).filter(Objects::nonNull).toList();
        // Snapshot stacks on the main thread and write species in a consistent lock order.
        Map<String, Integer> volume = new java.util.TreeMap<>();
        for (Line line : lines) {
            volume.merge(line.fish().species().toString(), line.stack().getAmount(), Integer::sum);
        }
        SqlConsumer ledger =
                c -> {
                    for (UUID uid : uids) {
                        if (!FishLedger.transition(
                                c, uid, FishLedger.State.ACTIVE, FishLedger.State.SOLD)) {
                            throw new LedgerException(
                                    LedgerError.REJECTED, "장부 상태가 ACTIVE가 아닌 고유 어종: " + uid);
                        }
                    }
                    MarketEngine.recordSales(c, MarketEngine.currentHour(), volume);
                };
        LedgerEntry payment =
                new LedgerEntry(uuid, Currency.GOLD, total / 100, reason, ref, (int) (total % 100));
        CompletableFuture<Result<List<Long>, LedgerError>> sale;
        if (bigDealWeek == null) {
            sale = api.currency().atomic(List.of(payment), ledger);
        } else {
            sale =
                    api.service(JobsService.class)
                            .map(jobs -> jobs.postWeeklyUse(BIG_DEAL, bigDealWeek, payment, ledger))
                            .orElseGet(
                                    () ->
                                            CompletableFuture.completedFuture(
                                                    Result.err(LedgerError.REJECTED)));
        }
        return ticket.get()
                .track(sale)
                .thenApply(
                        result -> {
                            LedgerError error = Tx.error(result);
                            if (error != null) {
                                log.warn("판매 실패 {} ({}): {}", player.getName(), ref, error);
                                // Each failed attempt holds different stacks, even in one week.
                                String refund = bigDeal ? "sell:" + UUID.randomUUID() : ref;
                                mail.giveOrMail(uuid, custody, "sell_return", refund);
                                if (player.isOnline()) {
                                    api.messages()
                                            .send(
                                                    player,
                                                    bigDeal && error == LedgerError.DUPLICATE
                                                            ? "economy.big_deal.used"
                                                            : "economy.sell.failed");
                                }
                                return TradeResult.of(TradeResult.Status.FAILED);
                            }
                            List<FishSoldEvent.Line> sold = new ArrayList<>();
                            for (Line line : lines) {
                                sold.add(
                                        new FishSoldEvent.Line(
                                                line.fish().species(),
                                                line.fish().quality(),
                                                line.fish().sizeCm(),
                                                line.cents() / 100,
                                                (int) (line.cents() % 100)));
                            }
                            log.info(
                                    "{} {} {}마리 {}G ({})",
                                    bigDeal ? "큰손 거래" : "판매",
                                    player.getName(),
                                    count(lines),
                                    wiki.creeper.harbor.common.ledger.Gold.price(total),
                                    ref);
                            Bukkit.getPluginManager()
                                    .callEvent(
                                            new FishSoldEvent(
                                                    uuid, sold, total / 100, (int) (total % 100)));
                            api.service(JobsService.class)
                                    .ifPresent(
                                            jobs ->
                                                    jobs.practice(
                                                            uuid,
                                                            wiki.creeper.harbor.jobs.api.Practice
                                                                    .SALE,
                                                            count(lines)));
                            if (player.isOnline()
                                    && (bigDeal || !saleNotice(player, lines, total))) {
                                api.messages()
                                        .send(
                                                player,
                                                bigDeal
                                                        ? "economy.big_deal.done"
                                                        : "economy.sell.done",
                                                Placeholder.unparsed(
                                                        "count", String.valueOf(count(lines))),
                                                Placeholder.unparsed(
                                                        "total",
                                                        wiki.creeper.harbor.common.ledger.Gold
                                                                .price(total)));
                            }
                            return new TradeResult(
                                    TradeResult.Status.OK,
                                    total / 100,
                                    count(lines),
                                    0,
                                    (int) (total % 100));
                        });
    }

    private boolean saleNotice(Player player, List<Line> lines, long total) {
        var species = lines.getFirst().fish().species();
        String label =
                lines.stream().allMatch(line -> line.fish().species().equals(species))
                        ? api.content()
                                .snapshot()
                                .get(
                                        wiki.creeper.harbor.common.content.type.FishDef.TYPE,
                                        species.id())
                                .map(wiki.creeper.harbor.common.content.type.FishDef::name)
                                .orElse("물고기")
                        : "물고기";
        return ActivityFeed.offer(
                player,
                new ActivityFeed.Entry(
                        "판매", label, count(lines), 0, 0, total / 100, 0, (int) (total % 100)));
    }

    // ------------------------------------------------------------------ Bulk-buyer trade

    /**
     * /큰손: sells up to 64 fish of the same species as the held one at M = 1.0 (confirmation
     * screen).
     */
    public void bigDeal(Player player) {
        UUID uuid = player.getUniqueId();
        Optional<JobsService> jobs = api.service(JobsService.class);
        CapstoneState cap = jobs.map(j -> j.capstone(uuid)).orElse(null);
        if (cap == null || cap.node().filter(BIG_DEAL::equals).isEmpty()) {
            api.messages().send(player, "economy.big_deal.locked");
            return;
        }
        if (cap.weeklyUsesLeft() == 0) {
            api.messages().send(player, "economy.big_deal.used");
            return;
        }
        Optional<HarborItem> held = api.items().read(player.getInventory().getItemInMainHand());
        if (held.isEmpty() || !(held.get() instanceof HarborItem.Fish heldFish)) {
            api.messages().send(player, "economy.big_deal.hold_fish");
            return;
        }
        List<Line> lines = bigDealLines(player, heldFish.species());
        if (lines.isEmpty()) {
            api.messages().send(player, "economy.sell.nothing");
            return;
        }
        long total = lines.stream().mapToLong(Line::cents).sum();
        api.dialogs()
                .confirm(
                        player,
                        api.messages().get("economy.big_deal.title"),
                        List.of(
                                api.messages()
                                        .get(
                                                "economy.big_deal.body",
                                                Placeholder.unparsed(
                                                        "count", String.valueOf(count(lines))),
                                                Placeholder.unparsed(
                                                        "total",
                                                        wiki.creeper.harbor.common.ledger.Gold
                                                                .price(total)))),
                        api.messages().get("economy.sell.yes"),
                        api.messages().get("economy.sell.no"),
                        ok -> {
                            if (!ok) {
                                return;
                            }
                            List<Line> again = bigDealLines(player, heldFish.species());
                            long recheck = again.stream().mapToLong(Line::cents).sum();
                            if (again.isEmpty() || recheck != total) {
                                api.messages().send(player, "economy.sell.requote");
                                return;
                            }
                            int week = CapstoneState.weekKey(api.time());
                            String ref =
                                    CapstoneState.bigDealRef(
                                            uuid, api.infra().season().value(), week);
                            var _ =
                                    commit(
                                            player,
                                            again,
                                            recheck,
                                            LedgerReason.BIG_DEAL_SELL,
                                            ref,
                                            week,
                                            true);
                        });
    }

    /**
     * Same-species lines from the front up to the max count (an overflowing slot is dropped whole
     * rather than split).
     */
    private List<Line> bigDealLines(Player player, FishId species) {
        UUID uuid = player.getUniqueId();
        EconomyBalance b = market.balance();
        List<Line> all =
                scan(
                        player,
                        0,
                        36,
                        f ->
                                f.species().equals(species)
                                        ? market.quoteWithCents(uuid, f, b.bigDealCoef()).orElse(0)
                                        : 0);
        return pickBulk(all, b.bigDealMax());
    }

    static List<Line> pickBulk(List<Line> all, int max) {
        List<Line> picked = new ArrayList<>();
        int total = 0;
        for (Line line : all) {
            // Same-species selection is a bulk action, even when a fish is held.
            if (line.protection().protects()) {
                continue;
            }
            int n = line.stack().getAmount();
            if (total + n > max) {
                continue;
            }
            picked.add(line);
            total += n;
        }
        return picked;
    }
}
