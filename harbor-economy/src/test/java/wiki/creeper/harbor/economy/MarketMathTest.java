package wiki.creeper.harbor.economy;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.economy.content.EconomyBalance;
import wiki.creeper.harbor.economy.service.MarketMath;

class MarketMathTest {

    private static final EconomyBalance BALANCE = new EconomyBalance(Balance.of(Map.of()));

    @Test
    void zeroSwingRestoresBalanceFormula() {
        EconomyBalance legacy =
                new EconomyBalance(Balance.of(Map.of("economy.market.demand_swing", "0")));
        // "7. Balance design" 6.2: M = clamp(1 − 0.35 × (S/S₀ − 1), 0.5, 1.2)
        assertEquals(1.2, MarketMath.coefficient("a", Instant.EPOCH, 0, 100, legacy), 1e-9);
        assertEquals(1.0, MarketMath.coefficient("a", Instant.EPOCH, 100, 100, legacy), 1e-9);
        assertEquals(0.65, MarketMath.coefficient("a", Instant.EPOCH, 200, 100, legacy), 1e-9);
        assertEquals(0.5, MarketMath.coefficient("a", Instant.EPOCH, 1000, 100, legacy), 1e-9);
        assertEquals(1.175, MarketMath.coefficient("a", Instant.EPOCH, 50, 100, legacy), 1e-9);
    }

    @Test
    void hourlyDemandIsStableAndSpeciesSpecific() {
        Instant hour = Instant.EPOCH;
        double price = MarketMath.coefficient("a", hour, 0, 100, BALANCE);
        assertEquals(price, MarketMath.coefficient("a", hour.plusSeconds(3599), 0, 100, BALANCE));
        assertNotEquals(price, MarketMath.coefficient("b", hour, 0, 100, BALANCE));
        assertNotEquals(
                price, MarketMath.coefficient("a", hour.plusSeconds(3600), 0, 100, BALANCE));
        for (int i = 0; i < 500; i++) {
            Instant tick = hour.plusSeconds(3600L * i);
            double idle = MarketMath.coefficient("a", tick, 0, 100, BALANCE);
            assertTrue(idle >= 0.9 && idle <= 1.2);
            assertTrue(idle > MarketMath.coefficient("a", tick, 10, 100, BALANCE));
            assertEquals(0.5, MarketMath.coefficient("a", tick, 1000, 100, BALANCE));
        }
    }

    @Test
    void forecastUsesNextDemandAndBulkUsesCurrentDemand() {
        Instant hour = Instant.EPOCH;
        assertEquals(
                MarketMath.coefficient("a", hour.plusSeconds(3600), 103, 100, BALANCE),
                MarketMath.forecast("a", hour, 100, 2, 5, 100, BALANCE));
        double now = MarketMath.coefficient("a", hour, 100, 100, BALANCE);
        double after = MarketMath.coefficient("a", hour, 140, 100, BALANCE);
        assertEquals(
                (now + after) / 2,
                MarketMath.bulkCoefficient("a", hour, now, 100, 40, 100, 0, BALANCE),
                1e-9);
    }

    @Test
    void pricesUseSaleRoundingAndPersonalBonus() {
        FishDef f = fish("a", Grade.COMMON, 100);
        assertEquals(List.of(6L, 7L, 9L, 15L, 30L), MarketMath.prices(f, 1.2, 1, BALANCE));
        assertEquals(List.of(7L, 9L, 11L, 18L, 37L), MarketMath.prices(f, 1.2, 1.25, BALANCE));
    }

    @Test
    void pricesApplyRegionAndLegendCap() {
        var b =
                new EconomyBalance(
                        Balance.of(
                                Map.of(
                                        "economy.region_factor.harbor",
                                        "0.65",
                                        "economy.legend_cap",
                                        "7")));
        assertEquals(
                List.of(3L, 3L, 4L, 7L, 7L),
                MarketMath.prices(fish("a", Grade.LEGENDARY, 100), 1, 1, b));
    }

    @Test
    void lengthAndCents() {
        var f = fish("a", Grade.COMMON, 100);
        var q = wiki.creeper.harbor.common.model.Quality.of(1);
        assertEquals(375, MarketMath.unitCents(f, q, 10, 1, 1, BALANCE).orElseThrow());
        assertEquals(500, MarketMath.unitCents(f, q, 15, 1, 1, BALANCE).orElseThrow());
        var cents = MarketMath.referenceCents(f, 15.1, 1, BALANCE);
        assertEquals(5, cents.size());
        assertEquals(503L, cents.getFirst());
        assertEquals(
                MarketMath.prices(f, 1, 1, BALANCE),
                MarketMath.referenceCents(f, 15, 1, BALANCE).stream().map(v -> v / 100).toList());
        assertTrue(
                MarketMath.referenceCents(fish("m", Grade.MYTHIC, 100), 15, 1, BALANCE).isEmpty());
        assertEquals(503, MarketMath.unitCents(f, q, 15.1, 1, 1, BALANCE).orElseThrow());
        assertEquals(625, MarketMath.unitCents(f, q, 20, 1, 1, BALANCE).orElseThrow());
        assertEquals(750, MarketMath.unitCents(f, q, 24, 1, 1, BALANCE).orElseThrow());
        assertEquals(750, MarketMath.unitCents(f, q, 500, 1, 1, BALANCE).orElseThrow());
        assertEquals(600, MarketMath.unitCents(f, q, 15, 1.2, 1, BALANCE).orElseThrow());
        assertEquals(
                700,
                MarketMath.unitCents(
                                fish("b", Grade.LEGENDARY, 100),
                                q,
                                24,
                                1,
                                1,
                                new EconomyBalance(Balance.of(Map.of("economy.legend_cap", "7"))))
                        .orElseThrow());
    }

    private static FishDef fish(String id, Grade grade, int weight) {
        return new FishDef(
                FishId.parse("fish/" + id),
                1,
                id,
                List.of(),
                grade,
                RegionId.parse("region/harbor"),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                List.of(),
                0,
                null,
                10,
                20,
                grade == Grade.MYTHIC ? 0 : 5,
                weight,
                false,
                "harbor:fish/x",
                1);
    }

    @Test
    void expectedShareUsesGradeAndSpeciesWeights() {
        FishDef a = fish("a", Grade.COMMON, 100);
        FishDef b = fish("b", Grade.COMMON, 300);
        FishDef c = fish("c", Grade.UNCOMMON, 100);
        Map<Grade, Double> weights =
                Map.of(Grade.COMMON, 60.0, Grade.UNCOMMON, 25.0, Grade.RARE, 10.0, Grade.EPIC, 4.0);
        // The region has only common and uncommon, so common is 60/85, and within it a is 100/400
        assertEquals(
                60.0 / 85 * 0.25, MarketMath.expectedShare(a, List.of(a, b, c), weights), 1e-9);
        assertEquals(25.0 / 85, MarketMath.expectedShare(c, List.of(a, b, c), weights), 1e-9);
    }
}
