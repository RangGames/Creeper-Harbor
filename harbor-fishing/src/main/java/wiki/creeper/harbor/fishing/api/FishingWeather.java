package wiki.creeper.harbor.fishing.api;

import java.time.Instant;
import org.bukkit.World;
import wiki.creeper.harbor.common.id.RegionId;

/** Rolling regional weather for frozen worlds. No changes to world or personal weather. */
public record FishingWeather(String current, String next, int secondsLeft) {
    private static final int STEP = 180;
    private static final int CYCLE = 5 * STEP;

    public static FishingWeather at(World world, RegionKeyResolver.RegionKey key, Instant now) {
        if (key.storm()) return constant("thunder");
        if (!Boolean.FALSE.equals(world.getGameRuleValue(org.bukkit.GameRules.ADVANCE_WEATHER)))
            return constant(world.isThundering() ? "thunder" : world.hasStorm() ? "rain" : "clear");
        return forecast(key.region(), now);
    }

    private static FishingWeather constant(String value) {
        return new FishingWeather(value, value, 0);
    }

    public static FishingWeather forecast(RegionId region, Instant now) {
        // Anchor to epoch time so a restart or a server transfer cannot reroll the forecast.
        int second = Math.floorMod(now.getEpochSecond() + region.toString().hashCode(), CYCLE);
        int phase = second / STEP;
        int duration = STEP - second % STEP;
        String current = phaseWeather(phase);
        if (phase == 2) {
            duration += STEP;
            phase++;
        }
        return new FishingWeather(current, phaseWeather((phase + 1) % 5), duration);
    }

    private static String phaseWeather(int phase) {
        return switch (phase) {
            case 1 -> "rain";
            case 4 -> "thunder";
            default -> "clear";
        };
    }
}
