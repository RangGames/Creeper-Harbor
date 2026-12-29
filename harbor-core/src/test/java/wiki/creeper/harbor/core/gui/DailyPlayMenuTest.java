package wiki.creeper.harbor.core.gui;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import org.yaml.snakeyaml.Yaml;
import wiki.creeper.harbor.core.api.mail.DailyPlayStore.Tier;

class DailyPlayMenuTest {
    private static final List<Tier> TIERS =
            List.of(
                    new Tier(15, 30, "지렁이", 10, ""), new Tier(30, 50, "새우 미끼", 10, ""),
                    new Tier(60, 100, "야광 미끼", 10, ""), new Tier(120, 150, "심해 발광 미끼", 5, ""));

    private static String draw(long ms, int mask) throws Exception {
        try (var in =
                Objects.requireNonNull(
                        DailyPlayMenuTest.class.getResourceAsStream(
                                "/harbor-content/messages_ko.yml"))) {
            String all = new String(in.readAllBytes(), StandardCharsets.UTF_8);
            Map<String, Map<String, String>> yaml =
                    new Yaml()
                            .load(
                                    all.substring(all.indexOf("\ndaily_play_gui:"))
                                            .split("\n(?=[^ \\n])", 2)[1]);
            var labels = yaml.get("daily_play_gui");
            String s =
                    PanelCanvas.plain(
                            DailyPlayMenu.draw(
                                    k -> labels.get(k.substring(k.indexOf('.') + 1)),
                                    TIERS,
                                    ms,
                                    mask));
            assertFalse(s.contains("…"), s);
            assertTrue(s.contains("우편함 열기"), s);
            assertTrue(s.contains("심해 발광 미끼 5개"), s);
            return s;
        }
    }

    @Test
    void example() throws Exception {
        var s = draw(2600000, 3);
        assertTrue(s.contains("43분 20초"), s);
        assertTrue(s.contains("16분 40초"), s);
        assertTrue(s.contains("2/4") && s.contains("80G"), s);
        assertEquals(2, s.split("지급 완료", -1).length - 1);
    }

    @Test
    void thresholds() throws Exception {
        assertTrue(draw(0, 0).contains("15분 00초"));
        assertTrue(draw(899999, 0).contains("0분 01초"));
        assertTrue(draw(900000, 0).contains("보상 지급 중"));
        assertTrue(draw(900000, 1).contains("15분 00초"));
        assertEquals(2, DailyPlayMenu.next(3));
        assertEquals(1, DailyPlayMenu.next(5));
    }

    @Test
    void completed() throws Exception {
        var s = draw(86399999, 15);
        assertTrue(s.contains("오늘 보상 모두 지급"), s);
        assertTrue(s.contains("1439분 59초") && s.contains("330G"), s);
        assertFalse(s.contains("다음"));
    }
}
