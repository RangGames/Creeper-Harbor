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
            var lines =
                    UsageTags.updated(List.of(info, legacy, Component.text("\uea01#요리")), badge);
            assertEquals(List.of(info, badge), lines);
            assertEquals(lines, UsageTags.updated(lines, badge));
            assertEquals(List.of(badge), UsageTags.updated(List.of(), badge));
            var plain = PlainTextComponentSerializer.plainText().serialize(badge);
            assertTrue(plain.startsWith("\uea02"));
            var panel = badge.children().getFirst();
            assertEquals(NamedTextColor.WHITE, panel.color());
            assertEquals(net.kyori.adventure.key.Key.key("harbor:usage"), panel.font());
            var text = badge.children().get(2);
            assertEquals("#요리", PlainTextComponentSerializer.plainText().serialize(text));
            assertEquals(wiki.creeper.harbor.core.api.GlyphText.SMALL_FONT, text.font());
            assertEquals(13.5f, wiki.creeper.harbor.core.api.GlyphText.width(text));
            assertEquals(0xffde00, Objects.requireNonNull(text.color()).value());
        }
    }

    @Test
    void multipleUsesAndUserNotesSurviveMigration() {
        var note = Component.text("#보관용");
        var badge = Objects.requireNonNull(UsageTags.label("harbor:material/boss_scale"));
        var lines = UsageTags.updated(List.of(note, Component.text("#제련  #장비제작  #조선소")), badge);
        assertEquals(List.of(note, badge), lines);
        String plain = PlainTextComponentSerializer.plainText().serialize(badge);
        assertTrue(plain.contains("\uea03"));
        for (String tag : List.of("#제련", "#장비제작", "#선박")) {
            assertTrue(plain.contains(tag));
            assertEquals(plain.indexOf(tag), plain.lastIndexOf(tag));
        }
    }
}
