package wiki.creeper.harbor.fishing.trap;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.RegionDef.Point;

class TrapGuideTest {
    @Test
    void turnWithPlayerAndUseQuestFrames() {
        var plain = PlainTextComponentSerializer.plainText();
        for (int i = 0; i < 8; i++) {
            double angle = Math.toRadians(i * 45);
            assertEquals(i, TrapGuide.direction(-Math.sin(angle), Math.cos(angle), 0));
            assertEquals(i, TrapGuide.direction(0, 1, 720 - i * 45));
            Component text = Component.text("통발 부표");
            String arrow = plain.serialize(TrapGuide.arrow(text, i, true));
            assertTrue(arrow.contains(String.valueOf("".charAt(i))));
            assertTrue(arrow.endsWith("통발 부표"));
            assertEquals(
                    "↑↗→↘↓↙←↖".charAt(i) + " 통발 부표",
                    plain.serialize(TrapGuide.arrow(text, i, false)));
        }
    }

    @Test
    void guideBeyondPlacementRangeAndIgnoreOccupiedBuoys() {
        Point first = new Point(55.5, 217.5), next = new Point(29.5, 229.5);
        var points = List.of(first, next);
        assertNull(TrapBlocks.nearest(points, 36.36, 170.3, 2.5, p -> true));
        assertEquals(
                first,
                TrapBlocks.nearest(points, 36.36, 170.3, Double.POSITIVE_INFINITY, p -> true));
        assertEquals(
                next,
                TrapBlocks.nearest(
                        points, 36.36, 170.3, Double.POSITIVE_INFINITY, p -> !p.equals(first)));
        assertEquals(first, TrapBlocks.nearest(points, 53, 217.5, 2.5, p -> true));
        assertNull(TrapBlocks.nearest(points, 53, 217.5, 2.5, p -> false));
    }
}
