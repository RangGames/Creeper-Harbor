package wiki.creeper.harbor.world.region;

import static org.junit.jupiter.api.Assertions.assertEquals;

import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.world.api.UnlockStatus.Kind;
import wiki.creeper.harbor.world.api.UnlockStatus.Requirement;

class RegionRequirementTest {
    private static final MessageService MESSAGES =
            new MessageService() {
                @Override
                public Component get(String key, TagResolver... tags) {
                    String format =
                            switch (key) {
                                case "world.unlock.req.chapter" -> "chapter <chapter>";
                                case "world.unlock.req.flag" -> "progress <detail>";
                                case "world.unlock.req.item" -> "item <detail>";
                                case "world.unlock.req.level" -> "<have>/<need>";
                                default -> throw new AssertionError(key);
                            };
                    return MiniMessage.miniMessage().deserialize(format, tags);
                }

                @Override
                public void send(Audience audience, String key, TagResolver... tags) {
                    throw new AssertionError(key);
                }

                @Override
                public boolean has(String key) {
                    return true;
                }
            };

    private static String line(Requirement req) {
        return PlainTextComponentSerializer.plainText()
                .serialize(RegionBarrier.requirement(MESSAGES, req));
    }

    @Test
    void storyFlagsUseOnlyTheChapterNumber() {
        for (int n : new int[] {1, 4, 12}) {
            assertEquals(
                    "chapter " + n,
                    line(new Requirement(Kind.FLAG, "story/ch" + n + "_done", 0, 1)));
        }
    }

    @Test
    void unknownFlagsNeverExposeInternalKeys() {
        assertEquals("progress <detail>", line(new Requirement(Kind.FLAG, "story/arrived", 0, 1)));
    }

    @Test
    void otherRequirementsKeepTheirDetails() {
        assertEquals("item coat", line(new Requirement(Kind.ITEM, "coat", 0, 1)));
        assertEquals("30/40", line(new Requirement(Kind.LEVEL, "", 30, 40)));
    }
}
