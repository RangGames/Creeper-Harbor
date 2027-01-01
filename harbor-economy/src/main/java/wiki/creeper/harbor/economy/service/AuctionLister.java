package wiki.creeper.harbor.economy.service;

import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.inventory.PlayerInventory;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.api.event.AuctionListedEvent;
import wiki.creeper.harbor.economy.content.AuctionRefs;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.npc.api.ReputationService;

/**
 * Auction listing (docs 20 7.4 listing). Checks (slots, tradable, listing price range, new account)
 * → confirmation screen → take the item from the hand and hold it → in one transaction, insert
 * auction_listing + listing fee AUCTION_LIST_FEE + fish_ledger ACTIVE → IN_AUCTION. On failure the
 * item is returned.
 */
final class AuctionLister {

    /** Listing candidate: reference price and category of the held item. */
    record Candidate(
            String itemId,
            String name,
            String category,
            Grade grade,
            long unitRef,
            @Nullable UUID uid,
            boolean trap) {}

    private static final NamespacedKey BOSS_UID = new NamespacedKey("harbor", "boss_uid");
    private static final StatKey LIST_FEE = StatKey.of("auction_list_fee");
    private static final StatKey SALE_FEE = StatKey.of("auction_fee");
    private static final StatKey SLOTS = StatKey.of("auction_slots");

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final MarketEngine market;
    private final MailManager mail;
    private final TradeGuard guard;
    private final AuctionHouse house;
    private final AuctionListings listings;

    AuctionLister(
            HarborApi api,
            Tasks tasks,
            Logger log,
            MarketEngine market,
            MailManager mail,
            TradeGuard guard,
            AuctionHouse house,
            AuctionListings listings) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.market = market;
        this.mail = mail;
        this.guard = guard;
        this.house = house;
        this.listings = listings;
    }

    private EconomyBalance balance() {
        return house.balance();
    }

    private Optional<Candidate> candidate(ItemStack stack) {
        ContentSnapshot snapshot = api.content().snapshot();
        Optional<HarborItem> read = api.items().read(stack);
        if (read.isEmpty()) {
            return Optional.empty();
        }
        boolean trap =
                api.service(FishingService.class)
                        .map(f -> f.traps().isTrapCatch(stack))
                        .orElse(false);
        EconomyBalance b = balance();
        return switch (read.get()) {
            case HarborItem.Fish fish -> {
                Optional<FishDef> def = snapshot.get(FishDef.TYPE, fish.species().id());
                if (def.isEmpty()
                        || def.get().releaseOnly()
                        || (fish.uid() == null
                                && (fish.quality().isMax()
                                        || def.get().grade().isAtLeast(Grade.LEGENDARY)))) {
                    yield Optional.empty();
                }
                OptionalLong ref =
                        AuctionMath.fishRef(
                                def.get().grade(), market.basePrice(fish), b.auctionMythicRef());
                yield ref.isEmpty()
                        ? Optional.empty()
                        : Optional.of(
                                new Candidate(
                                        fish.species().toString(),
                                        (fish.yoonseul() ? "✦ " : "") + def.get().name(),
                                        "fish",
                                        def.get().grade(),
                                        ref.getAsLong(),
                                        fish.uid(),
                                        trap));
            }
            case HarborItem.Plain plain -> {
                Optional<ItemDef> def = snapshot.get(ItemDef.TYPE, plain.id().id());
                if (def.isEmpty() || !def.get().tradeable()) {
                    yield Optional.empty();
                }
                UUID uid = null;
                var tags = stack.getPersistentDataContainer();
                if (tags.has(BOSS_UID)) {
                    if (!tags.has(BOSS_UID, PersistentDataType.STRING)) {
                        yield Optional.empty();
                    }
                    String id = tags.get(BOSS_UID, PersistentDataType.STRING);
                    if (id == null) {
                        yield Optional.empty();
                    }
                    try {
                        uid = UUID.fromString(id);
                    } catch (IllegalArgumentException e) {
                        yield Optional.empty();
                    }
                }
                OptionalLong ref =
                        AuctionMath.itemRef(
                                def.get().sellPrice(),
                                def.get().buyPrice(),
                                snapshot.single(AuctionRefs.TYPE).of(plain.id()));
                yield ref.isEmpty()
                        ? Optional.empty()
                        : Optional.of(
                                new Candidate(
                                        plain.id().toString(),
                                        def.get().name(),
                                        category(def.get().type()),
                                        def.get().grade(),
                                        ref.getAsLong(),
                                        uid,
                                        false));
            }
        };
    }

    static String category(ItemDef.Type type) {
        return switch (type) {
            case ROD, LINE, FLOAT, REEL, GEAR, TOOL, BOAT, TRAP -> "gear";
            case BAIT -> "bait";
            case MATERIAL -> "material";
            case FOOD -> "food";
            case CURRENCY, TOKEN -> "other";
        };
    }

    // Fish ownership, UUID and catch time never affect the comparison. Equipment compares the
    // actual single escrow unit (attachments, enchants, wear) after cosmetic removal.
    private String tradeVariant(Candidate candidate, ItemStack custody) {
        if (candidate.category().equals("fish")) {
            if (api.items().read(custody).orElse(null) instanceof HarborItem.Fish fish) {
                return "f1:"
                        + fish.quality().stars()
                        + ":"
                        + Math.round(fish.sizeCm() * 10)
                        + ":"
                        + fish.yoonseul()
                        + ":"
                        + candidate.trap();
            }
            return "";
        }
        if (!AuctionTradeQuery.requiresVariant(candidate.itemId(), candidate.category())) return "";
        try {
            var hash = java.security.MessageDigest.getInstance("SHA-256");
            return "g1:"
                    + java.util.HexFormat.of()
                            .formatHex(hash.digest(custody.asOne().serializeAsBytes()));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    private int slots(UUID player) {
        int tier = api.service(ReputationService.class).map(r -> r.tier(player)).orElse(1);
        return AuctionMath.slots(
                balance().auctionSlots(tier), api.modifiers().apply(player, SLOTS, 0));
    }

    /** A listing that passed the checks (held item, board, account age, price range). */
    private record Prepared(
            int slot,
            ItemStack snapshot,
            Candidate cand,
            int amount,
            AuctionMath.Bounds bounds,
            long price,
            long fee,
            AuctionMath.Settlement settle,
            double saleRate,
            int slots) {}

    /** Check result: prepared is null when status says why it was refused. */
    private record Check(@Nullable Prepared prepared, TradeResult.Status status) {}

    /** Listing checks; a refusal sends its notice to the player. */
    private Check prepare(Player player, long price) {
        return prepare(player, OptionalLong.of(price), null);
    }

    /** An empty price is a preview only. No inventory or currency changes occur here. */
    private Check prepare(Player player, OptionalLong requested, @Nullable Runnable back) {
        UUID uuid = player.getUniqueId();
        ItemStack held = player.getInventory().getItemInMainHand();
        if (held.isEmpty()) {
            AuctionDialogs.declined(
                    api,
                    player,
                    back,
                    back == null ? "economy.auction.hold_item" : "auction_ui.hold");
            return new Check(null, TradeResult.Status.NOTHING);
        }
        if (wiki.creeper.harbor.fishing.api.SocketedRod.attached(
                held, api.players().get(player).season().value())) {
            AuctionDialogs.declined(api, player, back, "forge.blocked");
            return new Check(null, TradeResult.Status.NOT_TRADEABLE);
        }
        if (ItemLock.locked(held)) {
            AuctionDialogs.declined(api, player, back, "economy.auction.locked");
            return new Check(null, TradeResult.Status.NOT_TRADEABLE);
        }
        if (!house.nearBoard(player)) {
            AuctionDialogs.declined(api, player, back, "economy.auction.board_only");
            return new Check(null, TradeResult.Status.NOT_NEAR);
        }
        EconomyBalance b = balance();
        HarborPlayer hp = api.players().get(player);
        if (AuctionMath.newAccountBlocked(hp.playtime(), b.auctionNewAccountHours())) {
            AuctionDialogs.declined(
                    api,
                    player,
                    back,
                    "economy.auction.new_account",
                    Placeholder.unparsed("hours", String.valueOf(b.auctionNewAccountHours())));
            return new Check(null, TradeResult.Status.NEW_ACCOUNT);
        }
        Optional<Candidate> found = candidate(held);
        if (found.isEmpty() || (found.get().uid() != null && held.getAmount() != 1)) {
            AuctionDialogs.declined(api, player, back, "economy.auction.not_tradeable");
            return new Check(null, TradeResult.Status.NOT_TRADEABLE);
        }
        Candidate cand = found.get();
        int amount = held.getAmount();
        long ref = cand.unitRef() * amount;
        AuctionMath.Bounds bounds =
                AuctionMath.bounds(ref, b.auctionMinRatio(), b.auctionMaxRatio());
        long price = requested.orElse(bounds.min());
        if (!bounds.contains(price)) {
            AuctionDialogs.declined(
                    api,
                    player,
                    back,
                    "economy.auction.price_range",
                    Placeholder.unparsed("min", AuctionDialogs.gold(bounds.min())),
                    Placeholder.unparsed("max", AuctionDialogs.gold(bounds.max())));
            return new Check(null, TradeResult.Status.PRICE_RANGE);
        }
        int tier = AuctionPass.online(uuid);
        if (tier < 0) {
            AuctionDialogs.declined(api, player, back, "economy.auction.pass_pending");
            return new Check(null, TradeResult.Status.BUSY);
        }
        double listRate =
                AuctionMath.clampRate(api.modifiers().apply(uuid, LIST_FEE, b.auctionListFee()));
        double saleRate =
                AuctionMath.clampRate(api.modifiers().apply(uuid, SALE_FEE, b.auctionSaleFee()));
        var benefits = AuctionPass.apply(tier, slots(uuid), listRate, saleRate);
        int slots = benefits.slots();
        saleRate = benefits.saleRate();
        long fee = AuctionMath.listFee(price, benefits.listingRate());
        AuctionMath.Settlement settle = AuctionMath.settle(price, saleRate);
        return new Check(
                new Prepared(
                        player.getInventory().getHeldItemSlot(),
                        held.clone(),
                        cand,
                        amount,
                        bounds,
                        price,
                        fee,
                        settle,
                        saleRate,
                        slots),
                TradeResult.Status.OK);
    }

    void askPrice(Player player, Runnable back) {
        if (!AuctionDialogs.available(api, player) || house.refuse(player)) return;
        var preview = prepare(player, OptionalLong.empty(), back).prepared();
        if (preview == null) return;
        AuctionDialogs.price(
                api,
                player,
                preview.cand().name(),
                preview.amount(),
                preview.bounds(),
                null,
                price -> {
                    var inventory = player.getInventory();
                    if (inventory.getHeldItemSlot() != preview.slot()
                            || !inventory.getItemInMainHand().equals(preview.snapshot())) {
                        AuctionDialogs.declined(api, player, back, "economy.auction.changed");
                        return;
                    }
                    startListing(player, price, back);
                },
                back);
    }

    /** /경매 등록 <price>: lists the held item as a whole stack (confirmation screen). */
    void startListing(Player player, long price) {
        startListing(player, price, null);
    }

    private void startListing(Player player, long price, @Nullable Runnable back) {
        if (!AuctionDialogs.available(api, player) || house.refuse(player)) return;
        Prepared p = prepare(player, OptionalLong.of(price), back).prepared();
        if (p == null) {
            return;
        }
        var current = AuctionDialogs.reserve(api, player);
        // Read reference prices before listing (lowest unit price, recent sale average), then show
        // the confirmation screen
        var _ =
                listings.priceInfo(
                                p.cand().itemId(),
                                house.balance()
                                        .balance()
                                        .integer("economy.auction.price_info_days", 7))
                        .exceptionally(
                                e ->
                                        new AuctionListings.PriceInfo(
                                                java.util.OptionalLong.empty(),
                                                java.util.OptionalLong.empty(),
                                                0,
                                                0))
                        .thenAcceptAsync(
                                info -> {
                                    if (!current.getAsBoolean()) return;
                                    var inv = player.getInventory();
                                    if (inv.getHeldItemSlot() != p.slot()
                                            || !inv.getItemInMainHand().equals(p.snapshot())) {
                                        AuctionDialogs.declined(
                                                api, player, back, "economy.auction.changed");
                                        return;
                                    }
                                    confirmListing(player, p, info, back);
                                },
                                tasks.main());
    }

    /**
     * Api listing (AuctionService.listHeld): the same checks and transaction as /경매 등록, without the
     * reference price screen and confirmation.
     */
    CompletableFuture<TradeResult> listNow(Player player, long price) {
        Check check = prepare(player, price);
        Prepared p = check.prepared();
        if (p == null) {
            return CompletableFuture.completedFuture(TradeResult.of(check.status()));
        }
        return list(player, p);
    }

    private void confirmListing(
            Player player, Prepared p, AuctionListings.PriceInfo info, @Nullable Runnable back) {
        Candidate cand = p.cand();
        int amount = p.amount();
        long price = p.price();
        long fee = p.fee();
        AuctionMath.Settlement settle = p.settle();
        EconomyBalance b = balance();
        List<net.kyori.adventure.text.Component> body = new java.util.ArrayList<>();
        body.add(
                api.messages()
                        .get(
                                "economy.auction.list_body",
                                Placeholder.unparsed("name", cand.name()),
                                Placeholder.unparsed("amount", String.valueOf(amount)),
                                Placeholder.unparsed("price", AuctionDialogs.gold(price)),
                                Placeholder.unparsed("fee", AuctionDialogs.gold(fee)),
                                Placeholder.unparsed("sale_fee", AuctionDialogs.gold(settle.fee())),
                                Placeholder.unparsed(
                                        "net", AuctionDialogs.gold(settle.sellerNet())),
                                Placeholder.unparsed(
                                        "hours", String.valueOf(b.auctionDurationHours()))));
        long unit = price / Math.max(1, amount);
        body.add(
                api.messages()
                        .get(
                                "economy.auction.price_ref.mine",
                                Placeholder.unparsed("unit", AuctionDialogs.gold(unit))));
        body.add(
                info.lowestUnit().isPresent()
                        ? api.messages()
                                .get(
                                        "economy.auction.price_ref.lowest",
                                        Placeholder.unparsed(
                                                "unit",
                                                AuctionDialogs.gold(info.lowestUnit().getAsLong())))
                        : api.messages().get("economy.auction.price_ref.no_listing"));
        body.add(
                info.averageUnit().isPresent()
                        ? api.messages()
                                .get(
                                        "economy.auction.price_ref.average",
                                        Placeholder.unparsed(
                                                "unit",
                                                AuctionDialogs.gold(
                                                        info.averageUnit().getAsLong())),
                                        Placeholder.unparsed("count", String.valueOf(info.sold())),
                                        Placeholder.unparsed("days", String.valueOf(info.days())))
                        : api.messages()
                                .get(
                                        "economy.auction.price_ref.no_sales",
                                        Placeholder.unparsed("days", String.valueOf(info.days()))));
        api.dialogs()
                .afterRegistration()
                .confirm(
                        player,
                        api.messages().get("economy.auction.list_title"),
                        body,
                        api.messages().get("economy.auction.yes"),
                        api.messages().get("economy.auction.no"),
                        ok -> {
                            if (!AuctionDialogs.available(api, player) || house.refuse(player))
                                return;
                            if (!ok) {
                                if (back != null) back.run();
                                return;
                            }
                            // Price lookup and the dialog may outlive the board visit or a fee
                            // change.
                            Prepared current =
                                    prepare(player, OptionalLong.of(p.price()), back).prepared();
                            if (current == null) {
                                return;
                            }
                            if (current.slot() != p.slot()
                                    || !current.snapshot().equals(p.snapshot())) {
                                AuctionDialogs.declined(
                                        api, player, back, "economy.auction.changed");
                                return;
                            }
                            if (current.fee() != fee
                                    || !current.settle().equals(settle)
                                    || !current.cand().equals(cand)) {
                                startListing(player, p.price(), back);
                                return;
                            }
                            var _ = list(player, current);
                        });
    }

    private CompletableFuture<TradeResult> list(Player player, Prepared p) {
        UUID uuid = player.getUniqueId();
        PlayerInventory inv = player.getInventory();
        Candidate cand = p.cand();
        long price = p.price();
        long fee = p.fee();
        String name = player.getName();

        // Serialize a copy before taking possession. A failed attempt returns the exact original,
        // including any skin which is stripped from the item sent to the auction.
        ItemStack custody = p.snapshot().clone();
        CosmeticBridge.stripSkin(custody);
        String variant = tradeVariant(cand, custody);
        AuctionPosting posting =
                new AuctionPosting(
                        uuid,
                        name,
                        api.infra().season().value(),
                        cand,
                        p.amount(),
                        custody.serializeAsBytes(),
                        variant,
                        price,
                        fee,
                        p.saleRate(),
                        p.slots(),
                        api.infra().serverId(),
                        balance().auctionDurationHours());
        Optional<TradeGuard.Ticket> ticket = guard.begin(uuid);
        if (ticket.isEmpty()) {
            api.messages().send(player, "economy.busy");
            return CompletableFuture.completedFuture(TradeResult.of(TradeResult.Status.BUSY));
        }
        CompletableFuture<Result<List<Long>, LedgerError>> transaction;
        try {
            inv.setItem(p.slot(), null);
            transaction = Tx.run(api, tasks, posting.entries(), posting);
        } catch (RuntimeException e) {
            inv.setItem(p.slot(), p.snapshot());
            ticket.get().done();
            throw e;
        }
        return ticket.get()
                .track(
                        transaction.thenApply(
                                result -> {
                                    LedgerError error = Tx.error(result);
                                    if (error != null) {
                                        mail.giveOrMail(
                                                uuid,
                                                List.of(p.snapshot()),
                                                "auction_fail",
                                                "alist_fail:" + UUID.randomUUID());
                                        if (player.isOnline()) {
                                            api.messages()
                                                    .send(
                                                            player,
                                                            error == LedgerError.INSUFFICIENT_FUNDS
                                                                    ? "economy.auction.no_gold"
                                                                    : "economy.auction.list_failed."
                                                                            + posting.reason());
                                        }
                                        return TradeResult.of(
                                                error == LedgerError.INSUFFICIENT_FUNDS
                                                        ? TradeResult.Status.NO_GOLD
                                                        : "slots".equals(posting.reason())
                                                                ? TradeResult.Status.SLOTS_FULL
                                                                : TradeResult.Status.FAILED);
                                    }
                                    listings.invalidate();
                                    log.info(
                                            "경매 등록 #{} {} {} x{} {}G (등록비 {}G)",
                                            posting.listingId(),
                                            name,
                                            cand.itemId(),
                                            custody.getAmount(),
                                            price,
                                            fee);
                                    Bukkit.getPluginManager()
                                            .callEvent(
                                                    new AuctionListedEvent(
                                                            uuid,
                                                            posting.listingId(),
                                                            cand.itemId(),
                                                            custody.getAmount(),
                                                            price,
                                                            fee));
                                    if (player.isOnline()) {
                                        api.messages()
                                                .send(
                                                        player,
                                                        "economy.auction.listed",
                                                        Placeholder.unparsed("name", cand.name()),
                                                        Placeholder.unparsed(
                                                                "price",
                                                                AuctionDialogs.gold(price)));
                                    }
                                    return new TradeResult(
                                            TradeResult.Status.OK,
                                            fee,
                                            custody.getAmount(),
                                            posting.listingId());
                                }));
    }
}
