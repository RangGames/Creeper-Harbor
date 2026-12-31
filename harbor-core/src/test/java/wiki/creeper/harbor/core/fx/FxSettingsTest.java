package wiki.creeper.harbor.core.fx;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;

/** /설정 storage, presets, and the option table against the content files. */
class FxSettingsTest {

    private static final Balance PRESETS =
            Balance.of(
                    Map.of(
                            "fx_settings.presets.high.intensity", "2",
                            "fx_settings.presets.high.off", "",
                            "fx_settings.presets.medium.intensity", "2",
                            "fx_settings.presets.medium.off", "particles, light_shafts, distortion",
                            "fx_settings.presets.low.intensity", "1",
                            "fx_settings.presets.low.on", "fishing, boss, hud"));

    @Test
    void welcomeChoicesPreserveIndividualOptions() {
        var medium = FxSettings.presetValue(FxSettings.Preset.MEDIUM, PRESETS);
        var off = medium.switchEffects(false);
        assertEquals(0, off.intensity());
        assertEquals(medium, off.switchEffects(true));
        var low = medium.preset(FxSettings.Preset.LOW, PRESETS);
        assertEquals(low, low.switchEffects(true));
        assertEquals(low.options(), low.switchEffects(false).options());
        for (var option : FxOption.values()) assertFalse(off.active(option));
    }

    @Test
    void firstDialogReplacesOnlyShaderChat() throws IOException {
        var messages =
                Files.readString(Path.of("../content/messages_ko.yml"), StandardCharsets.UTF_8);
        var welcome = messages.split("  welcome:", 2)[1].split("\n\n", 2)[0];
        for (var link : List.of("/튜토리얼", "/도움말"))
            assertTrue(welcome.contains("run_command:'" + link + "'"), link);
        assertFalse(welcome.contains("쉐이더"));
        var dialog = messages.split("fx_settings:", 2)[1].split("enabled_notice:", 2)[0];
        assertTrue(dialog.contains("전체화면"));
        for (var text :
                List.of("첫 항해 준비", "자체 쉐이더", "따로 다운로드", "/설정", "Low", "GUI 비율 2", "사용하기", "끄기"))
            assertTrue(dialog.contains(text), text);
    }

    @Test
    void actionsAreBoundToOnePromptAndChoice() {
        var token = java.util.UUID.randomUUID();
        var on = WelcomeDialog.action(token, true);
        assertFalse(on.equals(WelcomeDialog.action(token, false)));
        assertFalse(on.equals(WelcomeDialog.action(java.util.UUID.randomUUID(), true)));
        assertTrue(on.startsWith(WelcomeDialog.PREFIX));
    }

    @Test
    void absentFlagsMeanEverythingOn() {
        FxSettings s = FxSettings.parse(null, null);
        assertEquals(FxSettings.DEFAULT, s);
        assertEquals(2, s.intensity());
        for (FxOption o : FxOption.values()) {
            assertTrue(s.on(o), o.key());
        }
        assertEquals(0, s.offBits());
    }

    @Test
    void storesTheOffBits() {
        FxSettings s = FxSettings.parse("1", String.valueOf(FxShared.O_BLOOM | FxShared.O_SKY));
        assertEquals(1, s.intensity());
        assertFalse(s.on(FxOption.BLOOM));
        assertFalse(s.on(FxOption.SKY));
        assertTrue(s.on(FxOption.HUD));
        assertEquals(FxShared.O_BLOOM | FxShared.O_SKY, s.offBits());
        FxSettings back = s.toggle(FxOption.SKY);
        assertTrue(back.on(FxOption.SKY));
        assertEquals(FxShared.O_BLOOM, back.offBits());
    }

    @Test
    void badValuesFallBack() {
        FxSettings s = FxSettings.parse("x", "y");
        assertEquals(FxSettings.DEFAULT, s);
        assertEquals(2, FxSettings.parse("9", null).intensity());
        assertEquals(0, FxSettings.parse("-3", null).intensity());
        // Bits of options that do not exist (yet) are dropped
        assertEquals(FxShared.O_ALL, FxSettings.parse("2", String.valueOf(1 << 20)).options());
    }

    @Test
    void presetsAndMatching() {
        FxSettings high = FxSettings.DEFAULT.preset(FxSettings.Preset.HIGH, PRESETS);
        assertEquals(FxSettings.DEFAULT, high);
        assertEquals(FxSettings.Preset.HIGH, high.matching(PRESETS));

        FxSettings medium = high.preset(FxSettings.Preset.MEDIUM, PRESETS);
        assertEquals(2, medium.intensity());
        assertFalse(medium.on(FxOption.PARTICLES));
        assertFalse(medium.on(FxOption.LIGHT_SHAFTS));
        assertFalse(medium.on(FxOption.DISTORTION));
        assertTrue(medium.on(FxOption.BLOOM));
        assertEquals(FxSettings.Preset.MEDIUM, medium.matching(PRESETS));

        FxSettings low = medium.preset(FxSettings.Preset.LOW, PRESETS);
        assertEquals(1, low.intensity());
        assertEquals(FxShared.O_FISHING | FxShared.O_BOSS | FxShared.O_HUD, low.options(), "low");
        assertEquals(FxSettings.Preset.LOW, low.matching(PRESETS));

        // Off keeps the options, so turning the presentation back on restores them
        FxSettings off = low.preset(FxSettings.Preset.OFF, PRESETS);
        assertEquals(0, off.intensity());
        assertEquals(low.options(), off.options());
        assertEquals(FxSettings.Preset.OFF, off.matching(PRESETS));

        assertNull(medium.toggle(FxOption.CAMERA).matching(PRESETS));
    }

    @Test
    void defaultsWithoutBalanceValues() {
        Balance empty = Balance.of(Map.of());
        FxSettings medium = FxSettings.DEFAULT.preset(FxSettings.Preset.MEDIUM, empty);
        assertEquals(medium, FxSettings.DEFAULT.preset(FxSettings.Preset.MEDIUM, PRESETS));
        FxSettings low = FxSettings.DEFAULT.preset(FxSettings.Preset.LOW, empty);
        assertEquals(FxSettings.DEFAULT.preset(FxSettings.Preset.LOW, PRESETS), low);
    }

    @Test
    void optionKeysAreStable() {
        int all = 0;
        for (FxOption o : FxOption.values()) {
            assertEquals(o, FxOption.byKey(o.key()).orElseThrow());
            assertEquals(0, all & o.bit(), o.key());
            all |= o.bit();
        }
        assertEquals(FxShared.O_ALL, all);
        assertEquals(FxOption.LIGHT_SHAFTS, FxOption.byKey(" Light_Shafts ").orElseThrow());
    }

    @Test
    void shippedPresetsNameKnownOptions() throws IOException {
        String yml = Files.readString(Path.of("../content/balance.yml"), StandardCharsets.UTF_8);
        int start = yml.indexOf("\nfx_settings:");
        assertTrue(start >= 0, "balance.yml fx_settings");
        int end = yml.indexOf("\n\n", start + 1);
        String section = yml.substring(start, end < 0 ? yml.length() : end);
        Matcher m = Pattern.compile("(?:on|off): \"([^\"]*)\"").matcher(section);
        int lists = 0;
        while (m.find()) {
            lists++;
            for (String k : m.group(1).split(",", -1)) {
                if (!k.isBlank()) {
                    assertTrue(FxOption.byKey(k).isPresent(), "unknown option " + k);
                }
            }
        }
        assertEquals(3, lists);
    }

    @Test
    void presetKeysAndLobbyDefault() {
        assertEquals(FxSettings.Preset.LOW, FxSettings.Preset.byKey(" Low "));
        assertNull(FxSettings.Preset.byKey(""));
        assertNull(FxSettings.Preset.byKey("ultra"));
        // The lobby default (low) leaves no look option on, so the lobby ambience is not drawn and
        // the post effect stays off there
        FxSettings low = FxSettings.DEFAULT.preset(FxSettings.Preset.LOW, PRESETS);
        assertEquals(0, low.options() & FxOption.AMBIENCE_BITS);
    }

    @Test
    void everyOptionHasTexts() throws IOException {
        String msg =
                Files.readString(Path.of("../content/messages_ko.yml"), StandardCharsets.UTF_8);
        int start = msg.indexOf("\nfx_settings:");
        assertTrue(start >= 0);
        for (FxOption o : FxOption.values()) {
            assertTrue(
                    msg.indexOf("\n    " + o.key() + ":\n      name: ", start) > 0,
                    "messages_ko.yml " + o.nameKey());
            assertTrue(msg.indexOf("\n      tip: ", start) > 0);
        }
        for (FxOption.Cost c : FxOption.Cost.values()) {
            String key = c.messageKey().substring(c.messageKey().lastIndexOf('.') + 1);
            assertTrue(msg.indexOf("\n    " + key + ": ", start) > 0, c.messageKey());
        }
    }
}
