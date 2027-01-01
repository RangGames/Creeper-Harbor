package wiki.creeper.harbor.web.http;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.OptionalDouble;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.economy.api.PriceService;

class MarketRoutesTest {
    @Test
    void sizeBounds() throws Router.ApiException {
        assertEquals(24, ModuleRoutes.trophyMax(fish("a", Grade.COMMON, 1)));
        for (String value : List.of("10", "15.1", "24.0"))
            assertEquals(Double.parseDouble(value), ModuleRoutes.parseSize(value, 10, 24));
        for (String value : List.of("", "9.9", "24.1", "NaN", "1e1", "12.03", "Infinity"))
            assertEquals(
                    400,
                    assertThrows(
                                    Router.ApiException.class,
                                    () -> ModuleRoutes.parseSize(value, 10, 24))
                            .status());
    }

    @Test
    void forecastOnlyWithScopeAndSeasonRank() {
        Router router = new Router();
        ModuleRoutes.economy(router, null);
        assertEquals(Optional.of("market_forecast"), router.scope("/market/forecast/abc"));
        assertTrue(router.scope("/market").isEmpty());
        var fish = fish("a", Grade.COMMON, 1);
        var prices =
                (PriceService)
                        Proxy.newProxyInstance(
                                PriceService.class.getClassLoader(),
                                new Class<?>[] {PriceService.class},
                                (proxy, method, args) ->
                                        switch (method.getName()) {
                                            case "coefficient" -> 1.0;
                                            case "previousCoefficient" -> OptionalDouble.empty();
                                            case "referenceCents" ->
                                                    List.of(503L, 603L, 754L, 1256L, 2513L);
                                            case "marketHour" -> Optional.of(Instant.EPOCH);
                                            case "nextCoefficient" -> OptionalDouble.of(1.1234);
                                            default -> throw new AssertionError(method);
                                        });
        var row = ModuleRoutes.marketRow(prices, fish, 15.1);
        assertFalse(row.containsKey("next"));
        assertEquals(List.of(5L, 6L, 7L, 12L, 25L), row.get("prices_by_quality"));
        assertEquals(503L, ((List<?>) row.get("prices_by_quality_cents")).getFirst());
        assertEquals(
                Map.of("can_forecast", false), ModuleRoutes.forecastRows(0, prices, List.of(fish)));
        var allowed =
                ModuleRoutes.forecastRows(1, prices, List.of(fish, fish("b", Grade.MYTHIC, 1)));
        assertEquals(
                List.of(
                        Map.of(
                                "fish",
                                fish.id().toString(),
                                "market_hour",
                                Instant.EPOCH.toString(),
                                "next",
                                1.123)),
                allowed.get("items"));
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
}
