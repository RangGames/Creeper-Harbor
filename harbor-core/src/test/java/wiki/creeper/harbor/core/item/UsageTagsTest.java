package wiki.creeper.harbor.core.item;

import static org.junit.jupiter.api.Assertions.*;

import java.util.List;
import java.util.Objects;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;

class UsageTagsTest {
    @Test
    void cookingBadgesReplaceLegacyLinesAndRemainStable() {
        var info = Component.text("A description");
        var legacy = Component.text("#요리", NamedTextColor.AQUA);
        for (String model :
                List.of("minecraft:potato", "minecraft:brown_mushroom", "harbor:material/tomato")) {
            var badge = Objects.requireNonNull(UsageTags.label(model));
            var lines = UsageTags.updated(List.of(info, legacy, legacy), badge);
            assertEquals(List.of(info, badge), lines);
            assertEquals(lines, UsageTags.updated(lines, badge));
            assertEquals(List.of(badge), UsageTags.updated(List.of(), badge));
            var plain = PlainTextComponentSerializer.plainText().serialize(badge);
            assertTrue(plain.startsWith("\uea01"));
            assertTrue(plain.contains("#요리"));
            assertTrue(
                    badge.children().stream()
                            .anyMatch(
                                    c ->
                                            c.color() != null
                                                    && Objects.requireNonNull(c.color()).value()
                                                            == 0xffdc24));
        }
    }

    @Test
    void multipleUsesAndUserNotesSurviveMigration() {
        var note = Component.text("#보관용");
        var badge = Objects.requireNonNull(UsageTags.label("harbor:material/boss_scale"));
        var lines = UsageTags.updated(List.of(note, Component.text("#제련  #장비제작  #조선소")), badge);
        assertEquals(List.of(note, badge), lines);
        String plain = PlainTextComponentSerializer.plainText().serialize(badge);
        for (String tag : List.of("#제련", "#장비제작", "#선박")) {
            assertTrue(plain.contains(tag));
            assertEquals(plain.indexOf(tag), plain.lastIndexOf(tag));
        }
    }
}
