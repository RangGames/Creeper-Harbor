package wiki.creeper.harbor.economy.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.api.mail.MailManager;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.service.AuctionHouse.Row;

/** The monetary entries and their required side effects form a single ledger transaction. */
final class AuctionPurchase implements SqlConsumer {
    private final Row row;
    private final UUID buyer;
    private final int season;
    private final EconomyBalance.FraudRules rules;
    private final FraudMath.Signals signals;
    private final FraudMath.Verdict verdict;
    private @Nullable AuctionPurchase revision;

    AuctionPurchase(
            Row row,
            UUID buyer,
            int season,
            EconomyBalance.FraudRules rules,
            FraudMath.Signals signals) {
        this.row = row;
        this.buyer = buyer;
        this.season = season;
        this.rules = rules;
        this.signals = signals;
        verdict = FraudMath.evaluate(signals, rules);
    }

    Row row() {
        return row;
    }

    FraudMath.Verdict verdict() {
        return verdict;
    }

    @Nullable AuctionPurchase revision() {
        return revision;
    }

    AuctionMath.Settlement settlement() {
        return AuctionMath.settle(row.price(), row.saleFeeRate());
    }

    List<LedgerEntry> entries() {
        String ref = AuctionHouse.ref(row.id());
        UUID seller = row.seller();
        boolean hold = verdict.hold();
        AuctionMath.Settlement settle = settlement();
        List<LedgerEntry> entries = new ArrayList<>();
        entries.add(
                new LedgerEntry(
                        buyer, Currency.GOLD, -settle.buyerPays(), LedgerReason.AUCTION_BUY, ref));
        if (!hold) {
            entries.add(
                    new LedgerEntry(
                            seller,
                            Currency.GOLD,
                            settle.sellerGross(),
                            LedgerReason.AUCTION_SALE,
                            ref));
            if (settle.fee() > 0) {
                entries.add(
                        new LedgerEntry(
                                seller,
                                Currency.GOLD,
                                -settle.fee(),
                                LedgerReason.AUCTION_FEE,
                                ref));
            }
        }
        return List.copyOf(entries);
    }

    @Override
    public void accept(Connection c) throws SQLException {
        UUID seller = row.seller();
        if (buyer.equals(seller)
                || !row.equals(AuctionListings.active(c, row.id(), true).orElse(null))) {
            throw new LedgerException(LedgerError.REJECTED, "경매가 만료되었거나 매물이 바뀜");
        }
        // The preliminary read can race a reciprocal purchase. At this point the ledger
        // holds both account locks for a direct payout, and this is the first snapshot read.
        int trades = FraudMonitor.pairTrades(c, buyer, seller, rules);
        if ((trades + 1 >= rules.pairCount()) != (signals.pairTrades() + 1 >= rules.pairCount())) {
            revision =
                    new AuctionPurchase(
                            row,
                            buyer,
                            season,
                            rules,
                            new FraudMath.Signals(
                                    signals.linked(),
                                    trades,
                                    signals.priceRatio(),
                                    signals.trapSource()));
            throw new LedgerException(LedgerError.REJECTED, "거래 횟수가 바뀌어 정산 재검토");
        }
        boolean hold = verdict.hold();
        String ref = AuctionHouse.ref(row.id());
        AuctionMath.Settlement settle = settlement();
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO auction_sale (listing_id, buyer, seller, price, fee, held) VALUES (?, ?, ?, ?, ?, ?)")) {
            ps.setLong(1, row.id());
            ps.setString(2, buyer.toString());
            ps.setString(3, seller.toString());
            ps.setLong(4, row.price());
            ps.setLong(5, settle.fee());
            ps.setBoolean(6, hold);
            ps.executeUpdate();
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "UPDATE auction_listing SET state = 'SOLD', ended_at = CURRENT_TIMESTAMP(3) WHERE id = ? AND state = 'ACTIVE' AND expires_at > CURRENT_TIMESTAMP(3)")) {
            ps.setLong(1, row.id());
            if (ps.executeUpdate() != 1) {
                throw new LedgerException(LedgerError.REJECTED, "이미 끝난 경매");
            }
        }
        if (verdict.flag()) {
            FraudMonitor.record(
                    c,
                    verdict,
                    buyer,
                    seller,
                    ref,
                    String.join(",", verdict.reasons())
                            + " price="
                            + row.price()
                            + " ref="
                            + row.refPrice(),
                    hold);
        }

        Instant holdUntil =
                hold && rules.autoRelease()
                        ? Instant.now().plus(Duration.ofHours(rules.holdHours()))
                        : null;
        if (hold
                && !MailManager.insert(
                        c,
                        seller,
                        season,
                        "gold",
                        null,
                        settle.sellerNet(),
                        MailManager.SOURCE_AUCTION_HOLD,
                        ref,
                        true,
                        holdUntil)) {
            throw new SQLException("Auction proceeds mail already exists for " + ref);
        }
        AuctionCustody.deliver(
                c,
                buyer,
                season,
                row.itemUuid(),
                row.itemId(),
                row.amount(),
                Base64.getDecoder().decode(row.itemData()),
                MailManager.SOURCE_AUCTION_WON,
                ref);
    }
}
