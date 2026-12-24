package wiki.creeper.harbor.fishing.roll;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.fishing.api.FishingWeather;
import wiki.creeper.harbor.fishing.content.FishingBalance;

class CatchVarietyTest {
    private static final RegionId SWAMP = RegionId.parse("region/swamp");

    static RollEngine engine(Path path) {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        var snapshot = loader.load(path).orThrow();
        return new RollEngine(snapshot, new FishingBalance(snapshot.single(Balance.TYPE)));
    }

    @Test
    void forecastCountsDownToActualTransitions() {
        Map<String, Integer> durations = new HashMap<>();
        for (int t = 0; t < 900; t++) {
            Instant now = Instant.ofEpochSecond(t);
            var forecast = FishingWeather.forecast(SWAMP, now);
            assertNotEquals(forecast.current(), forecast.next());
            assertTrue(forecast.secondsLeft() > 0);
            Instant boundary = now.plusSeconds(forecast.secondsLeft());
            assertEquals(
                    forecast.current(),
                    FishingWeather.forecast(SWAMP, boundary.minusSeconds(1)).current());
            assertEquals(forecast.next(), FishingWeather.forecast(SWAMP, boundary).current());
            durations.merge(forecast.current(), 1, Integer::sum);
        }
        assertEquals(Map.of("clear", 540, "rain", 180, "thunder", 180), durations);
    }

    @Test
    void repeatedCatchesDecayAndExpire() {
        var a = FishId.parse("fish/moss_crucian");
        var b = FishId.parse("fish/river_carp");
        var recent = new CatchHistory();
        var now = Instant.EPOCH;
        recent.landed(a, now);
        assertEquals(0.2, recent.weights(now).get(a), 1e-8);
        recent.landed(b, now);
        recent.landed(a, now);
        assertEquals(.16, recent.weights(now).get(a), 1e-8);
        assertEquals(.55, recent.weights(now).get(b), 1e-8);
        recent.landed(b, now);
        assertEquals(.55, recent.weights(now).get(a), 1e-8);
        assertTrue(recent.weights(now.plusSeconds(300)).isEmpty());
    }

    @Test
    void everyPublishedSpeciesHasAnEligibleWindow() {
        var engine = engine(Path.of("..", "content"));
        var all = engine.snapshot().all(FishDef.TYPE).values();
        assertEquals(145, all.size());
        for (var f : all) {
            assertTrue(f.no() <= 145);
            var context =
                    new RollContext(
                            f.region(),
                            f.time().isEmpty() ? "day" : f.time().getFirst(),
                            f.weather().contains("storm")
                                    ? "thunder"
                                    : f.weather().contains("rain") ? "rain" : "clear",
                            f.moon().isEmpty() ? "" : f.moon().getFirst(),
                            f.bait().isEmpty() ? null : f.bait().getFirst(),
                            3,
                            k -> true,
                            id -> false,
                            f.area(),
                            true,
                            List.of(),
                            k -> true,
                            Set.of("gold"));
            assertEquals(f.grade() != Grade.MYTHIC, RollEngine.eligible(f, context), f.name());
            if (!f.area().isEmpty() && !f.grade().isAtLeast(Grade.LEGENDARY))
                assertTrue(engine.local(f, context));
        }
    }

    @Test
    void habitatAndDiscoveryBoostWithinTheSameGrade() {
        var engine = engine(Path.of("..", "content"));
        var r = RegionId.parse("region/coral_isles");
        var clown = FishId.parse("fish/clown_coralfish");
        var damsel = FishId.parse("fish/coral_damselfish");
        var wrasse = FishId.parse("fish/sandbar_wrasse");
        var ctx =
                new RollContext(
                        r,
                        "day",
                        "clear",
                        "",
                        null,
                        1,
                        k -> false,
                        id -> !id.equals(clown),
                        List.of("reef"),
                        true,
                        List.of(),
                        k -> false,
                        Set.of());
        Map<FishId, Integer> counts = new HashMap<>();
        var rng = new SplittableRandom(901);
        for (int i = 0; i < 16000; i++) {
            var pick = engine.roll(ctx, RollModifiers.NONE, Map.of(), rng).orElseThrow();
            counts.merge(pick.fish().id(), 1, Integer::sum);
        }
        assertEquals(1.60, (double) counts.get(clown) / counts.get(damsel), 0.22);
        assertEquals(1.65, (double) counts.get(damsel) / counts.get(wrasse), 0.22);
    }

    @Test
    void ordinaryWeightsNeverChangeGradeOrSpecialRolls() {
        var engine = engine(Path.of("..", "content"));
        var windows =
                engine.snapshot().all(FishDef.TYPE).values().stream()
                        .filter(f -> f.grade() == Grade.MYTHIC)
                        .map(f -> new RollContext.MythicWindow("event", f, 0.2, 3))
                        .limit(1)
                        .toList();
        var rngA = new SplittableRandom(8);
        var rngB = new SplittableRandom(8);
        var history = new CatchHistory();
        for (var fish : engine.snapshot().all(FishDef.TYPE).values()) {
            if (fish.grade() != Grade.LEGENDARY) continue;
            var context =
                    new RollContext(
                            fish.region(),
                            "night",
                            "thunder",
                            "new",
                            fish.bait().isEmpty() ? null : fish.bait().getFirst(),
                            3,
                            k -> true,
                            id -> false,
                            fish.area(),
                            true,
                            windows,
                            k -> true,
                            Set.of("gold"));
            for (int i = 0; i < 200; i++) {
                var base =
                        engine.roll(context, RollModifiers.NONE, Map.of(), rngA)
                                .orElseThrow()
                                .fish();
                var next =
                        engine.roll(
                                        context,
                                        RollModifiers.NONE,
                                        Map.of(),
                                        rngB,
                                        -1,
                                        history.weights(Instant.EPOCH))
                                .orElseThrow()
                                .fish();
                assertEquals(base.grade(), next.grade());
                if (base.grade().isAtLeast(Grade.LEGENDARY)) assertEquals(base.id(), next.id());
                history.landed(next.id(), Instant.EPOCH);
            }
        }
    }
}
