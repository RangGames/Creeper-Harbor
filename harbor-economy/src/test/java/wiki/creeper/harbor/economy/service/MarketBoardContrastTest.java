package wiki.creeper.harbor.economy.service;

import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.HashSet;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.model.Grade;

class MarketBoardContrastTest {
    @Test
    void allGradesRemainDistinctAgainstDaylight() {
        var colors = new HashSet<Integer>();
        double background = luminance(0x1c2838);
        for (Grade grade : Grade.values()) {
            int rgb = MarketBoardText.boardColor(grade).value();
            assertTrue(colors.add(rgb));
            assertTrue((luminance(rgb) + 0.05) / (background + 0.05) > 8, grade.key());
        }
    }

    private static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16) + 0.7152 * linear(rgb >> 8) + 0.0722 * linear(rgb);
    }

    private static double linear(int channel) {
        double c = (channel & 255) / 255.0;
        return c <= 0.04045 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}
