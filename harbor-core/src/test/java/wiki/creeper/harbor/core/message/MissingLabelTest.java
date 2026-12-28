package wiki.creeper.harbor.core.message;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.Map;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.type.Messages;

class MissingLabelTest {
    @Test
    void unknownKeysNeverReachPlayersAndPlayerTextIsUntouched() {
        var messages =
                Messages.of(Map.of("display_fallback.message", "unavailable", "chat", "<player>"));
        var service =
                new MessageManager(
                        () -> messages,
                        TagResolver::empty,
                        LoggerFactory.getLogger(MissingLabelTest.class));
        assertEquals("unavailable", service.plainText("menu.missing"));
        assertEquals("unavailable", service.plainText("menu.missing"));
        assertEquals(
                "harbor:item/test",
                net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                        .serialize(
                                service.get(
                                        "chat",
                                        Placeholder.unparsed("player", "harbor:item/test"))));
    }

    @Test
    void missingFallbackDoesNotRecurse() {
        var service =
                new MessageManager(
                        () -> Messages.of(Map.of()),
                        TagResolver::empty,
                        LoggerFactory.getLogger(MissingLabelTest.class));
        assertEquals("…", service.plainText("display_fallback.message"));
    }
}
