package wiki.creeper.harbor.economy.api;

import java.util.List;
import java.util.OptionalDouble;
import java.util.OptionalLong;
import java.util.UUID;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.core.api.HarborItem;

/**
 * Fish sell price (docs 20 7.4): base price × quality multiplier × market factor M × (1 + sum of
 * sell_price modifiers) × region factor. Legendary is capped per fish; mythic and release_only
 * cannot be sold. Whole-gold reference methods truncate fractions. Use quoteCents for settlement.
 */
public interface PriceService {

    /**
     * Empty if not sellable. If player is given, that player's sell_price modifiers are applied.
     */
    OptionalLong quote(UUID player, HarborItem.Fish fish);

    default OptionalLong quoteCents(UUID player, HarborItem.Fish fish) {
        var whole = quote(player, fish);
        return whole.isPresent()
                ? OptionalLong.of(Math.multiplyExact(100, whole.getAsLong()))
                : OptionalLong.empty();
    }

    /** Reference price without personal bonuses (auction reference price). */
    OptionalLong basePrice(HarborItem.Fish fish);

    /**
     * Current single-fish gold amounts for stars 1 through 5, without personal bonuses. Empty for
     * unsellable fish.
     */
    List<Long> standardPrices(FishId fish);

    /** One ordinary fish, no personal or bulk modifiers. Values in hundredths of G. */
    List<Long> referenceCents(FishDef fish, double sizeCm);

    /** Hour of the actual cached observation, absent during initial loading. */
    java.util.Optional<java.time.Instant> marketHour(FishId fish);

    /** Factor exactly 24 hours before the current quote, if recorded. */
    OptionalDouble previousCoefficient(FishId fish);

    /** Current market factor (default 1.0). */
    double coefficient(FishId fish);

    /**
     * Forecast factor for the next hour (economy line "market forecast"). Empty if never computed
     * yet.
     */
    OptionalDouble nextCoefficient(FishId fish);
}
