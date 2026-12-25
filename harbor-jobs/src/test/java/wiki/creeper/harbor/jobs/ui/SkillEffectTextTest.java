package wiki.creeper.harbor.jobs.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.Modifier;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.jobs.content.SkillNode;

class SkillEffectTextTest {
    private static SkillEffectText text(String key, double amount) {
        return SkillEffectText.of(
                new SkillNode.Effect(StatKey.of(key), Modifier.Op.ADD, amount), "fallback");
    }

    @Test
    void units() {
        assertEquals(new SkillEffectText("미끼 절약 확률", "+8%"), text("bait_save_chance", .08));
        assertEquals("-0.5%", text("auction_list_fee", -.005).value());
        assertEquals("+0.2초", text("pattern_warn", .2).value());
        assertEquals("-1시간", text("trap_cycle_hours", -1).value());
        assertEquals("+2칸", text("auction_slots", 2).value());
        assertEquals("해금", text("feature_school_radar", 1).value());
        assertEquals(
                "×2",
                SkillEffectText.of(
                                new SkillNode.Effect(
                                        StatKey.of("legend_chance"), Modifier.Op.MULTIPLY, 2),
                                "fallback")
                        .value());
    }

    @Test
    void allConfiguredEffectsHaveLabels() throws IOException {
        var modifiers =
                Pattern.compile("modifier: +([a-z0-9_]+)")
                        .matcher(Files.readString(Path.of("../content/skill_tree.yml")));
        assertTrue(modifiers.find());
        do {
            String key = modifiers.group(1);
            assertNotEquals("fallback", text(key, 1).label(), key);
        } while (modifiers.find());
    }

    @Test
    void goldAppearsOnce() throws IOException {
        int checked = 0;
        for (String line : Files.readAllLines(Path.of("../content/messages_ko.yml"))) {
            if (!line.contains("<color:gold>") || !line.contains("<gold>")) continue;
            var component =
                    MiniMessage.miniMessage()
                            .deserialize(
                                    line,
                                    Placeholder.unparsed("gold", "15,000"),
                                    Placeholder.unparsed("level", "30"));
            String plain = PlainTextComponentSerializer.plainText().serialize(component);
            assertTrue(plain.contains("15,000"), plain);
            assertEquals(plain.indexOf("15,000"), plain.lastIndexOf("15,000"), plain);
            assertFalse(plain.contains("</"), plain);
            if (line.contains("전직 퀘스트"))
                assertTrue(plain.contains("Lv.30 · 전직 퀘스트\n전직 확정 시 15,000골드 차감"), plain);
            checked++;
        }
        assertEquals(5, checked);
    }

    @Test
    void confirmationShowsTheActualChargeBeforeTheJob() throws IOException {
        String messages = Files.readString(Path.of("../content/messages_ko.yml"));
        String body =
                messages.lines()
                        .filter(
                                line ->
                                        line.contains("confirm_body:")
                                                && line.contains("<job>")
                                                && line.contains("<cost>"))
                        .findFirst()
                        .orElseThrow();
        for (String cost : java.util.List.of("15000", "90000")) {
            var component =
                    MiniMessage.miniMessage()
                            .deserialize(
                                    body,
                                    Placeholder.unparsed("job", "항해사"),
                                    Placeholder.unparsed("cost", cost));
            String text = PlainTextComponentSerializer.plainText().serialize(component);
            assertTrue(text.lines().findFirst().orElseThrow().contains(cost + "골드가 차감됩니다."), text);
            assertTrue(text.contains("항해사"), text);
            assertEquals(text.indexOf(cost), text.lastIndexOf(cost), text);
        }
    }
}
