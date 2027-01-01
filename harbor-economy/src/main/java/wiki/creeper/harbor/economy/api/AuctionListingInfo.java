package wiki.creeper.harbor.economy.api;

import java.time.Instant;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * A single auction listing (for queries).
 *
 * @param itemId fish species ID or item ID ({@code harbor:fish/…}, {@code harbor:item/…})
 * @param category fish · gear · bait · material · food · other
 * @param price price for the whole stack
 * @param createdAt when it was listed
 */
public record AuctionListingInfo(
        long id,
        UUID seller,
        String sellerName,
        String itemId,
        String itemName,
        String category,
        int amount,
        long price,
        Instant expiresAt,
        Instant createdAt,
        @Nullable String iconKey) {
    /** Preserve the original constructor for existing plugins. */
    public AuctionListingInfo(
            long id,
            UUID seller,
            String sellerName,
            String itemId,
            String itemName,
            String category,
            int amount,
            long price,
            Instant expiresAt,
            Instant createdAt) {
        this(
                id,
                seller,
                sellerName,
                itemId,
                itemName,
                category,
                amount,
                price,
                expiresAt,
                createdAt,
                null);
    }
}
