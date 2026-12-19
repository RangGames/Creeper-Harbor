package wiki.creeper.harbor.social.fleet;

import java.time.LocalDate;
import java.util.List;
import java.util.Map;

public final class FleetRules {
    private FleetRules() {}

    static final List<String> RANKS = List.of("견습", "선원", "항해사", "부선장", "선장");
    static final List<String> LEVELS =
            List.of(
                    "작은 나루터", "어부의 부두", "작은 어촌", "활기찬 어촌", "개척 항구", "무역 항구", "번영의 항구", "대형 항구",
                    "명예의 항구", "전설의 항구");
    static final List<Integer> LIMITS = List.of(8, 10, 12, 15, 18, 20, 22, 25, 28, 30);
    static final Map<String, Integer> TASKS =
            Map.of("낚시", 12, "채집", 10, "요리", 4, "토벌", 1, "탐험", 2, "수집", 3);

    static int week(int day) {
        return day - LocalDate.ofEpochDay(day).getDayOfWeek().getValue() + 1;
    }

    static int level(long xp, int step) {
        int n = 1;
        while (n < 10 && xp >= (long) step * n * (n + 1) / 2) n++;
        return n;
    }

    static int size(int level) {
        return 32 + 16 * level;
    }

    static boolean canManage(int rank, int other) {
        return rank >= 3 && rank > other;
    }

    static boolean validName(String s) {
        return s.matches("[가-힣a-zA-Z0-9_]{2,10}");
    }

    static String color(String input) {
        String hex = input.startsWith("#") ? input.substring(1) : input;
        if (hex.matches("[0-9a-fA-F]{6}")) return hex.toUpperCase(java.util.Locale.ROOT);
        String[] rgb = input.trim().split("[, ]+", -1);
        if (rgb.length != 3) return "";
        StringBuilder b = new StringBuilder();
        for (String s : rgb) {
            if (!s.matches("[0-9]{1,3}") || Integer.parseInt(s) > 255) return "";
            b.append("%02X".formatted(Integer.parseInt(s)));
        }
        return b.toString();
    }

    static boolean validBadge(String s) {
        return s.matches("(?:[0-9A-F]{6}|------){64}");
    }

    static String paint(String s, int i, String color) {
        if (i < 0 || i >= 64 || !validBadge(s) || !color.matches("[0-9A-F]{6}|------"))
            throw new IllegalArgumentException();
        return s.substring(0, i * 6) + color + s.substring(i * 6 + 6);
    }
}
