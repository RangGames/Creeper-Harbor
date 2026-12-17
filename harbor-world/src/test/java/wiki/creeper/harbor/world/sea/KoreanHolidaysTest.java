package wiki.creeper.harbor.world.sea;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.LocalDate;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class KoreanHolidaysTest {
    @Test
    void decreeAndElection() {
        var days = KoreanHolidays.year(2026, Balance.of(Map.of()));
        assertEquals("전국동시지방선거일", days.get(LocalDate.of(2026, 6, 3)));
        assertEquals("대체공휴일 · 부처님오신날", days.get(LocalDate.of(2026, 5, 25)));
        assertFalse(days.containsKey(LocalDate.of(2026, 6, 8)));
        assertFalse(days.containsKey(LocalDate.of(2026, 9, 28)));
        assertEquals("성탄절", days.get(LocalDate.of(2026, 12, 25)));
    }

    @Test
    void lunarHolidayAndNewSubstitutes() {
        var days = KoreanHolidays.year(2027, Balance.of(Map.of()));
        assertEquals("설날", days.get(LocalDate.of(2027, 2, 7)));
        assertEquals("대체공휴일 · 설날", days.get(LocalDate.of(2027, 2, 9)));
        assertEquals("대체공휴일 · 노동절", days.get(LocalDate.of(2027, 5, 3)));
        assertEquals("대체공휴일 · 제헌절", days.get(LocalDate.of(2027, 7, 19)));
        assertEquals("추석", days.get(LocalDate.of(2027, 9, 15)));
    }

    @Test
    void overlapAndExtraDay() {
        var days =
                KoreanHolidays.year(
                        2028, Balance.of(Map.of("calendar.holidays.2028-10-05", "임시공휴일")));
        assertEquals("개천절 · 추석", days.get(LocalDate.of(2028, 10, 3)));
        assertEquals("임시공휴일", days.get(LocalDate.of(2028, 10, 5)));
        assertTrue(days.containsKey(LocalDate.of(2028, 10, 6)));
    }
}
