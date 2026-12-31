package wiki.creeper.harbor.social.hud;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.GlyphText;

class StatusLineTest {
    private static final Component TITLE = Component.text("칭호 없음", NamedTextColor.GRAY);
    private static final Component GOLD = Component.text("1,038.09 골드");

    @Test
    void shortNameKeepsItsOriginalScaleAndWalletPosition() {
        check(7, "IRYUSE", "Lv.7 ", 0, 0);
        check(100, "IRYUSE", "Lv.100 ", 0, 0);
    }

    @Test
    void gainingADigitExpandsThePanelBeforeShrinkingText() {
        check(9, "WaveRider", "Lv.9 ", 0, 0);
        check(10, "WaveRider", "Lv.10 ", 2, 0);
    }

    @Test
    void waitingForPlayerDataDoesNotShowLevelZero() {
        check(0, "IRYUSE", "", 0, 0);
    }

    @Test
    void longestNamesScaleTogetherWithTheLevelAndMoveTheWalletOnly() {
        check(7, "IRYUSE_WaveRider", "Lv.7 ", 20, 6);
        check(100, "IRYUSE_WaveRider", "Lv.100 ", 20, 11);
        check(100, "W".repeat(16), "Lv.100 ", 20, 25);
    }

    private static void check(int level, String player, String prefix, int extra, int shrink) {
        StatusLine actual = new StatusLine().panel(TITLE, level, player);
        Component pearl = Component.text("0 진주");
        Journal.wallet(actual, GOLD, pearl);
        Component clock = Component.text("05:51");
        actual.label(14, 34, 50, clock);

        Component name = Component.text(player, NamedTextColor.WHITE);
        if (!prefix.isEmpty())
            name = Component.text(prefix, TextColor.color(0x83ffe6)).append(name);

        // Compare the shader lanes, including the move back after the complete name.
        StatusLine expected = new StatusLine();
        int panelCode = StatusLine.OPAQUE + (extra == 0 ? 0 : 16 * (5 + extra));
        expected.sprite(StatusLine.PANEL_TOP, panelCode, 0, '\ue340', 104);
        expected.sprite(StatusLine.PANEL_BOTTOM, panelCode, 0, '\ue341', 104);
        expected.label(StatusLine.TITLE, StatusLine.OPAQUE, 0, TITLE);
        expected.label(StatusLine.NAME, StatusLine.OPAQUE + 16 * shrink, 0, name);
        expected.sprite(14, 0, extra, '\ue346', 72);
        expected.sprite(14, 13, extra, '\ue347', 72);
        expected.label(14, 1, extra + 68 - GlyphText.width(GOLD), GOLD);
        expected.label(14, 14, extra + 68 - GlyphText.width(pearl), pearl);
        expected.label(14, 34, 50, clock);
        assertEquals(expected.build(), actual.build());
    }
}
