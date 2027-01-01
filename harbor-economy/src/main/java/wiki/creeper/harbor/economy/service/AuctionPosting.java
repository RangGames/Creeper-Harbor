package wiki.creeper.harbor.economy.service;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.SQLIntegrityConstraintViolationException;
import java.sql.Statement;
import java.util.List;
import java.util.UUID;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerException;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.core.item.FishLedger;
import wiki.creeper.harbor.economy.service.AuctionLister.Candidate;

/** One listing attempt, run as the extra work of the listing fee transaction. */
final class AuctionPosting implements SqlConsumer {
    private final UUID uuid;
    private final String name;
    private final int season;
    private final Candidate cand;
    private final int amount;
    private final byte[] data;
    private final String variant;
    private final long price;
    private final long fee;
    private final double saleRate;
    private final int slots;
    private final String server;
    private final int durationHours;
    private final List<LedgerEntry> entries;
    private long listingId;
    private String reason = "failed";

    AuctionPosting(
            UUID uuid,
            String name,
            int season,
            Candidate cand,
            int amount,
            byte[] data,
            String variant,
            long price,
            long fee,
            double saleRate,
            int slots,
            String server,
            int durationHours) {
        this.uuid = uuid;
        this.name = name;
        this.season = season;
        this.cand = cand;
        this.amount = amount;
        this.data = data;
        this.variant = variant;
        this.price = price;
        this.fee = fee;
        this.saleRate = saleRate;
        this.slots = slots;
        this.server = server;
        this.durationHours = durationHours;
        entries =
                fee > 0
                        ? List.of(
                                new LedgerEntry(
                                        uuid,
                                        Currency.GOLD,
                                        -fee,
                                        LedgerReason.AUCTION_LIST_FEE,
                                        "alist:" + UUID.randomUUID()))
                        : List.of();
    }

    List<LedgerEntry> entries() {
        return entries;
    }

    long listingId() {
        return listingId;
    }

    String reason() {
        return reason;
    }

    @Override
    public void accept(Connection c) throws SQLException {
        // LedgerWriter has already locked this seller's balance for a paid listing. Take
        // the same lock for a free listing, even when there are no auction rows to lock.
        if (entries.isEmpty()) {
            try (PreparedStatement ps =
                    c.prepareStatement(
                            "SELECT uuid FROM player_season WHERE uuid = ? AND season = ? FOR UPDATE")) {
                ps.setString(1, uuid.toString());
                ps.setInt(2, season);
                try (ResultSet rs = ps.executeQuery()) {
                    if (!rs.next()) {
                        throw new LedgerException(LedgerError.REJECTED, "판매자 시즌 정보가 없음");
                    }
                }
            }
        }
        if (AuctionListings.activeCount(c, uuid) >= slots) {
            reason = "slots";
            throw new LedgerException(LedgerError.REJECTED, "경매 슬롯이 가득 참");
        }
        UUID uid = cand.uid();
        if (uid != null
                && !AuctionCustody.move(
                        c,
                        uid,
                        cand.itemId(),
                        amount,
                        season,
                        FishLedger.State.ACTIVE,
                        FishLedger.State.IN_AUCTION)) {
            reason = "ledger";
            throw new LedgerException(LedgerError.REJECTED, "고유 아이템 장부 불일치: " + uid);
        }
        try (PreparedStatement ps =
                c.prepareStatement(
                        "INSERT INTO auction_listing (seller, seller_name, item_uuid, item_id, item_name, category, grade,"
                                + " trap_src, item_data, amount, price, ref_price, fee, sale_fee_rate, server, expires_at, trade_variant)"
                                + " VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, TIMESTAMPADD(HOUR, ?, CURRENT_TIMESTAMP(3)), NULLIF(?, ''))",
                        Statement.RETURN_GENERATED_KEYS)) {
            ps.setString(1, uuid.toString());
            ps.setString(2, name);
            ps.setString(3, uid == null ? null : uid.toString());
            ps.setString(4, cand.itemId());
            ps.setString(5, truncate(cand.name(), 64));
            ps.setString(6, cand.category());
            ps.setString(7, cand.grade().key());
            ps.setBoolean(8, cand.trap());
            ps.setBytes(9, data);
            ps.setInt(10, amount);
            ps.setLong(11, price);
            ps.setLong(12, Math.multiplyExact(cand.unitRef(), amount));
            ps.setLong(13, fee);
            ps.setDouble(14, saleRate);
            ps.setString(15, server);
            ps.setInt(16, durationHours);
            ps.setString(17, variant);
            ps.executeUpdate();
            try (ResultSet keys = ps.getGeneratedKeys()) {
                if (!keys.next() || keys.getLong(1) <= 0) {
                    throw new SQLException("Missing auction listing ID");
                }
                listingId = keys.getLong(1);
            }
        } catch (SQLIntegrityConstraintViolationException e) {
            reason = "ledger";
            throw new LedgerException(LedgerError.REJECTED, "같은 고유 아이템이 이미 등록됨");
        }
    }

    private static String truncate(String s, int max) {
        return s.length() > max ? s.substring(0, max) : s;
    }
}
