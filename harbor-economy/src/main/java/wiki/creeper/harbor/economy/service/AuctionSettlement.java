package wiki.creeper.harbor.economy.service;

import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.api.event.AuctionSoldEvent;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.service.AuctionHouse.Row;
import wiki.creeper.harbor.economy.service.AuctionHouse.SoldNotice;

/**
 * Auction buying and settlement (docs 20 7.4 buying). Reads the row and suspicion signals on a
 * virtual thread, then on the main thread handles, in one CurrencyService.atomic transaction, buyer
 * −price (AUCTION_BUY) + seller +price (AUCTION_SALE) −fee (AUCTION_FEE) + auction row SOLD +
 * auction_sale + ledger IN_AUCTION → ACTIVE + mail with the won item. If the suspicion score is
 * high, the seller's share is sent as HELD mail gold.
 */
final class AuctionSettlement {

    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final MailManager mail;
    private final TradeGuard guard;
    private final FraudMonitor fraud;
    private final AuctionHouse house;
    private final AuctionListings listings;

    AuctionSettlement(
            HarborApi api,
            Tasks tasks,
            Logger log,
            MailManager mail,
            TradeGuard guard,
            FraudMonitor fraud,
            AuctionHouse house,
            AuctionListings listings) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.mail = mail;
        this.guard = guard;
        this.fraud = fraud;
        this.house = house;
        this.listings = listings;
    }

    private static CompletableFuture<TradeResult> done(TradeResult.Status status) {
        return CompletableFuture.completedFuture(TradeResult.of(status));
    }

    /**
     * Buys the listing as shown (the price must still match). The result completes on the main
     * thread.
     */
    CompletableFuture<TradeResult> buy(Player player, Row shown) {
        if (house.refuse(player)) {
            return done(TradeResult.Status.LOCKED);
        }
        UUID buyer = player.getUniqueId();
        if (shown.seller().equals(buyer)) {
            api.messages().send(player, "economy.auction.own");
            return done(TradeResult.Status.OWN);
        }
        if (api.players().get(player).balance(Currency.GOLD) < shown.price()) {
            api.messages().send(player, "economy.auction.no_gold");
            return done(TradeResult.Status.NO_GOLD);
        }
        Optional<TradeGuard.Ticket> ticket = guard.begin(buyer);
        if (ticket.isEmpty()) {
            api.messages().send(player, "economy.busy");
            return done(TradeResult.Status.BUSY);
        }
        EconomyBalance.FraudRules rules = house.balance().fraud();
        int season = api.infra().season().value();
        CompletableFuture<Optional<AuctionPurchase>> prepared =
                api.database()
                        .async(
                                c -> {
                                    Optional<Row> active =
                                            AuctionListings.active(c, shown.id(), false);
                                    if (active.isEmpty() || !shown.equals(active.get())) {
                                        return Optional.<AuctionPurchase>empty();
                                    }
                                    Row row = active.get();
                                    FraudMath.Signals signals =
                                            FraudMonitor.signals(
                                                    c,
                                                    buyer,
                                                    row.seller(),
                                                    row.price(),
                                                    row.refPrice(),
                                                    row.trapSrc(),
                                                    rules);
                                    return Optional.of(
                                            new AuctionPurchase(
                                                    row, buyer, season, rules, signals));
                                });
        CompletableFuture<TradeResult> flow =
                prepared.thenComposeAsync(
                        found -> {
                            if (found.isEmpty()) {
                                if (player.isOnline()) {
                                    api.messages().send(player, "economy.auction.gone");
                                }
                                listings.invalidate();
                                return done(TradeResult.Status.GONE);
                            }
                            return settle(player, found.get(), true);
                        },
                        tasks.main());
        return ticket.get()
                .track(flow)
                .exceptionallyAsync(
                        e -> {
                            log.warn("경매 구매 실패 {} #{}", buyer, shown.id(), e);
                            if (player.isOnline()) {
                                api.messages().send(player, "economy.auction.buy_failed");
                            }
                            return TradeResult.of(TradeResult.Status.FAILED);
                        },
                        tasks.main());
    }

    /** Retry only a changed risk decision, once, after the first transaction rolled back. */
    private CompletableFuture<TradeResult> settle(
            Player player, AuctionPurchase purchase, boolean mayRetry) {
        return Tx.run(api, tasks, purchase.entries(), purchase)
                .thenCompose(
                        result -> {
                            LedgerError error = Tx.error(result);
                            AuctionPurchase revision = purchase.revision();
                            if (mayRetry && error == LedgerError.REJECTED && revision != null) {
                                return settle(player, revision, false);
                            }
                            return CompletableFuture.completedFuture(
                                    finish(player, purchase, error));
                        });
    }

    private TradeResult finish(
            Player player, AuctionPurchase purchase, @Nullable LedgerError error) {
        listings.invalidate();
        Row row = purchase.row();
        FraudMath.Verdict verdict = purchase.verdict();
        UUID buyer = player.getUniqueId();
        UUID seller = row.seller();
        boolean hold = verdict.hold();
        AuctionMath.Settlement settle = purchase.settlement();
        String ref = AuctionHouse.ref(row.id());
        if (error != null) {
            if (player.isOnline()) {
                api.messages()
                        .send(
                                player,
                                switch (error) {
                                    case INSUFFICIENT_FUNDS -> "economy.auction.no_gold";
                                    case REJECTED, DUPLICATE -> "economy.auction.gone";
                                    default -> "economy.auction.buy_failed";
                                });
            }
            return TradeResult.of(
                    switch (error) {
                        case INSUFFICIENT_FUNDS -> TradeResult.Status.NO_GOLD;
                        case REJECTED, DUPLICATE -> TradeResult.Status.GONE;
                        default -> TradeResult.Status.FAILED;
                    });
        }
        log.info(
                "경매 낙찰 #{} {} → {} {}G (수수료 {}G{})",
                row.id(),
                row.sellerName(),
                player.getName(),
                row.price(),
                settle.fee(),
                hold ? ", 대금 보류" : "");
        mail.notifyArrived(buyer);
        if (hold) {
            mail.notifyArrived(seller);
        }
        api.bus()
                .publish(
                        AuctionHouse.SOLD,
                        new SoldNotice(
                                seller, row.itemName(), row.price(), settle.sellerNet(), hold));
        Bukkit.getPluginManager()
                .callEvent(
                        new AuctionSoldEvent(
                                buyer,
                                seller,
                                row.id(),
                                row.itemId(),
                                row.price(),
                                settle.fee(),
                                hold));
        if (verdict.flag()) {
            fraud.announce(buyer, seller, ref, verdict, hold);
        }
        if (player.isOnline()) {
            api.messages()
                    .send(
                            player,
                            "economy.auction.bought",
                            Placeholder.unparsed("name", row.itemName()),
                            Placeholder.unparsed("price", AuctionDialogs.gold(row.price())));
            mail.autoClaim(player, MailManager.SOURCE_AUCTION_WON, ref);
        }
        return new TradeResult(TradeResult.Status.OK, row.price(), row.amount(), row.id());
    }
}
