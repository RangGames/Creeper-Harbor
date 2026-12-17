package wiki.creeper.harbor.world.sea;

import java.time.LocalDate;
import java.util.Map;
import java.util.TreeMap;
import wiki.creeper.harbor.common.content.type.Balance;

/** Korean public holidays under Articles 2 and 3 of the 2026 public office holiday decree. */
final class KoreanHolidays {
    private KoreanHolidays() {}

    // Gregorian MMDD of Korean lunar 1/1, 4/8 and 8/15, computed with korean-lunar-calendar 0.4.0.
    private static final int[][] LUNAR = {
        {217, 524, 925}, // 2026
        {207, 513, 915}, // 2027
        {127, 502, 1003}, // 2028
        {213, 520, 922}, // 2029
        {203, 509, 912}, // 2030
        {123, 528, 1001}, // 2031
        {211, 516, 919}, // 2032
        {131, 506, 908}, // 2033
        {219, 525, 927}, // 2034
        {208, 515, 916}, // 2035
        {128, 503, 1004}, // 2036
        {215, 522, 924}, // 2037
        {204, 511, 913}, // 2038
        {124, 430, 1002}, // 2039
        {212, 518, 921}, // 2040
        {201, 507, 910}, // 2041
        {122, 526, 928}, // 2042
        {210, 516, 917}, // 2043
        {130, 505, 1005}, // 2044
        {217, 524, 925}, // 2045
        {206, 513, 915}, // 2046
        {126, 502, 1004}, // 2047
        {214, 520, 922}, // 2048
        {202, 509, 911}, // 2049
        {123, 528, 930}, // 2050
    };

    static Map<LocalDate, String> year(int year, Balance balance) {
        var holidays = new TreeMap<LocalDate, String>();
        var substitutes = new TreeMap<LocalDate, String>();
        holidays.put(LocalDate.of(year, 1, 1), "신정");
        holidays.put(LocalDate.of(year, 6, 6), "현충일");
        if (year == 2026) holidays.put(LocalDate.of(year, 6, 3), "전국동시지방선거일");
        add(holidays, substitutes, LocalDate.of(year, 3, 1), "삼일절", false);
        add(holidays, substitutes, LocalDate.of(year, 5, 1), "노동절", false);
        add(holidays, substitutes, LocalDate.of(year, 5, 5), "어린이날", false);
        add(holidays, substitutes, LocalDate.of(year, 7, 17), "제헌절", false);
        add(holidays, substitutes, LocalDate.of(year, 8, 15), "광복절", false);
        add(holidays, substitutes, LocalDate.of(year, 10, 3), "개천절", false);
        add(holidays, substitutes, LocalDate.of(year, 10, 9), "한글날", false);
        add(holidays, substitutes, LocalDate.of(year, 12, 25), "성탄절", false);
        if (year >= 2026 && year < 2026 + LUNAR.length) {
            int[] dates = LUNAR[year - 2026];
            for (int i = 0; i < dates.length; i++) {
                var day = LocalDate.of(year, dates[i] / 100, dates[i] % 100);
                if (i == 1) add(holidays, substitutes, day, "부처님오신날", false);
                else {
                    String name = i == 0 ? "설날" : "추석";
                    add(holidays, substitutes, day.minusDays(1), name + " 연휴", true);
                    add(holidays, substitutes, day, name, true);
                    add(holidays, substitutes, day.plusDays(1), name + " 연휴", true);
                }
            }
        }
        // Operator announcements such as one-off holidays can be added on content reload.
        for (String key : balance.keys("calendar.holidays")) {
            if (!key.startsWith(year + "-")) continue;
            try {
                var day = LocalDate.parse(key);
                balance.string("calendar.holidays." + key)
                        .filter(s -> !s.isBlank())
                        .ifPresent(s -> holidays.merge(day, s, KoreanHolidays::join));
            } catch (java.time.format.DateTimeParseException ignored) {
                // Ignore incomplete dates rather than breaking the entire calendar.
            }
        }
        substitutes.forEach(
                (day, name) -> {
                    LocalDate next = day.plusDays(1);
                    while (next.getDayOfWeek().getValue() > 5 || holidays.containsKey(next))
                        next = next.plusDays(1);
                    holidays.put(next, "대체공휴일 · " + name);
                });
        return Map.copyOf(holidays);
    }

    private static String join(String a, String b) {
        return a + " · " + b;
    }

    private static void add(
            Map<LocalDate, String> holidays,
            Map<LocalDate, String> substitutes,
            LocalDate day,
            String name,
            boolean festival) {
        boolean collision = holidays.containsKey(day);
        String label = holidays.merge(day, name, KoreanHolidays::join);
        int weekday = day.getDayOfWeek().getValue();
        if (weekday == 7 || (!festival && weekday == 6) || (collision && weekday <= 5)) {
            substitutes.put(day, label);
        }
    }
}
