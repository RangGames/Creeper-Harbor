package wiki.creeper.harbor.social.fortune;

import java.util.Optional;
import wiki.creeper.harbor.common.content.type.Balance;

/**
 * Numbers of today's fortune from balance.yml {@code fortune.*} (all proposed values).
 *
 * @param shellBlock block that works as the fortune shell (test stand-in for the furniture)
 * @param shellFurniture furniture id of the fortune shell
 * @param shellServer the only server whose shell reads fortunes
 * @param fishingSizeLuck size_luck of the fishing focus (times the grade multiplier)
 * @param wealthSellPrice sell_price of the wealth focus (times the grade multiplier)
 * @param craftSafeZone extra tension safe zone for craft
 * @param adventureWeight extra weight of undiscovered species for adventure
 * @param bondPoints friendship points of a heart to a friend on a bond focus day (1 otherwise)
 * @param placeRareWeight rare_weight while fishing in the lucky region
 * @param hourSizeLuck size_luck during the lucky hour
 * @param hourFrom first lucky hour candidate
 * @param hourTo last lucky hour candidate
 * @param numberMax lucky numbers 1..numberMax
 * @param luckyFishScales sea scales for catching the lucky fish
 * @param luckyFishDailyMax lucky fish rewards per day
 * @param charmEvery a charm for every this many stamps
 * @param titleAt stamps for the title
 * @param title title id given at {@code titleAt}
 * @param furnitureAt stamps for the shell furniture
 * @param furnitureItem furniture id given at {@code furnitureAt} (empty = not yet)
 * @param matchMinScore compatibility score that gives the fishing-together bonus
 * @param matchSizeLuck size_luck while fishing near a matched friend
 * @param matchRange blocks within which the matched friend counts as near
 * @param achievementCount draws of great luck / cleared missions for their achievement flags
 */
public record FortuneBalance(
        String shellBlock,
        String shellFurniture,
        String shellServer,
        double fishingSizeLuck,
        double wealthSellPrice,
        double craftSafeZone,
        double adventureWeight,
        int bondPoints,
        double placeRareWeight,
        double hourSizeLuck,
        int hourFrom,
        int hourTo,
        int numberMax,
        int luckyFishScales,
        int luckyFishDailyMax,
        int charmEvery,
        int titleAt,
        String title,
        int furnitureAt,
        String furnitureItem,
        int matchMinScore,
        double matchSizeLuck,
        double matchRange,
        int achievementCount) {

    record Bonus(String stat, double amount) {
        String percent() {
            return java.math.BigDecimal.valueOf(amount)
                    .movePointRight(2)
                    .setScale(2, java.math.RoundingMode.HALF_UP)
                    .stripTrailingZeros()
                    .toPlainString();
        }
    }

    Optional<Bonus> bonus(String focus, double multiplier) {
        if (multiplier <= 0) return Optional.empty();
        return switch (focus) {
            case "fishing" -> Optional.of(new Bonus("size_luck", fishingSizeLuck * multiplier));
            case "wealth" -> Optional.of(new Bonus("sell_price", wealthSellPrice * multiplier));
            case "craft" -> Optional.of(new Bonus("tension_safe_zone", craftSafeZone * multiplier));
            case "adventure" ->
                    Optional.of(new Bonus("uncaught_weight", adventureWeight * multiplier));
            default -> Optional.empty();
        };
    }

    int untilCharm(int stamps) {
        return charmEvery <= 0 ? 0 : charmEvery - stamps % charmEvery;
    }

    public static FortuneBalance of(Balance b) {
        return new FortuneBalance(
                b.string("fortune.shell.block").orElse("crying_obsidian"),
                b.string("fortune.shell.furniture").orElse("furniture/fortune_shell"),
                b.string("fortune.shell.server").orElse("lobby"),
                b.number("fortune.bonus.fishing_size_luck", 0.03),
                b.number("fortune.bonus.wealth_sell_price", 0.03),
                b.number("fortune.bonus.craft_safe_zone", 0.03),
                b.number("fortune.bonus.adventure_weight", 0.10),
                b.integer("fortune.bonus.bond_points", 2),
                b.number("fortune.lucky.place_rare_weight", 0.03),
                b.number("fortune.lucky.hour_size_luck", 0.02),
                b.integer("fortune.lucky.hour_from", 9),
                b.integer("fortune.lucky.hour_to", 23),
                b.integer("fortune.lucky.number_max", 10),
                b.integer("fortune.lucky.fish_scales", 2),
                b.integer("fortune.lucky.fish_daily_max", 3),
                b.integer("fortune.stamp.charm_every", 7),
                b.integer("fortune.stamp.title_at", 30),
                b.string("fortune.stamp.title").orElse("title/fortune_teller"),
                b.integer("fortune.stamp.furniture_at", 100),
                b.string("fortune.stamp.furniture_item").orElse(""),
                b.integer("fortune.match.min_score", 70),
                b.number("fortune.match.size_luck", 0.01),
                b.number("fortune.match.range", 24),
                b.integer("fortune.achievement_count", 10));
    }
}
