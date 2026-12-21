package wiki.creeper.harbor.social.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.GlyphText;

class WorldStatusTest {
    @Test
    void fishingPhaseBoundariesAndMidnight() {
        check(22999, "04:59", "night");
        check(23000, "05:00", "dawn");
        check(0, "06:00", "dawn");
        check(999, "06:59", "dawn");
        check(1000, "07:00", "day");
        check(11999, "17:59", "day");
        check(12000, "18:00", "dusk");
        check(13799, "19:47", "dusk");
        check(13800, "19:48", "night");
        check(17999, "23:59", "night");
        check(18000, "00:00", "night");
    }

    @Test
    void oneStripWithLocationLeftAndClockAndPhaseRight() {
        var location = Component.text("로비");
        var clock = Component.text("15:46");
        var phase = Component.text("낮");
        for (int scale = 0; scale <= 3; scale++) {
            StatusLine actual = new StatusLine();
            new WorldStatus(phase, clock, location, scale).draw(actual);
            StatusLine expected = new StatusLine();
            int code = 32 + scale * 16;
            expected.sprite(14, code, 0, '\ue360', 104);
            expected.sprite(14, code + 1, 0, '\ue361', 104);
            float x = 96.5f - GlyphText.width(phase);
            expected.label(14, code + 2, 6.5f, location.color(TextColor.color(0x9bf4e2)));
            expected.label(14, code + 2, x - 4 - GlyphText.width(clock), clock);
            expected.label(14, code + 2, x, phase);
            assertEquals(expected.build(), actual.build());
        }
    }

    @Test
    void longNamesStayClearOfTheClockAtDusk() {
        var clock = Component.text("18:00");
        var phase = Component.text("해질녘");
        for (String name : new String[] {"사냥꾼 야영지", "사냥꾼 야영지".repeat(5)}) {
            StatusLine line = new StatusLine();
            new WorldStatus(phase, clock, Component.text(name), 0).draw(line);
            Component place = line.build().children().get(7);
            String shown = PlainTextComponentSerializer.plainText().serialize(place);
            if (name.equals("사냥꾼 야영지")) assertEquals(name, shown);
            else assertTrue(shown.endsWith("…"));
            assertTrue(
                    GlyphText.width(place) + 8 + GlyphText.width(clock) + GlyphText.width(phase)
                            <= 90);
        }
    }

    private static void check(long ticks, String clock, String phase) {
        assertEquals(clock, WorldStatus.clock(ticks));
        assertEquals(phase, WorldStatus.phase(ticks));
    }
}
