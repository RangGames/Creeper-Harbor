package wiki.creeper.harbor.social;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.social.talk.TalkLayout;
import wiki.creeper.harbor.social.talk.TalkStore;

class TalkLayoutTest {

    private static final UUID ME = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final UUID YOU = UUID.fromString("00000000-0000-0000-0000-000000000002");

    /** Every character is 5 px wide. */
    private static final TalkLayout LAYOUT =
            new TalkLayout(
                    60, c -> PlainTextComponentSerializer.plainText().serialize(c).length() * 5.0);

    private static TalkStore.Msg msg(long id, UUID sender, String name, String body) {
        return msg(id, sender, name, body, 0);
    }

    private static TalkStore.Msg msg(long id, UUID sender, String name, String body, long sec) {
        return new TalkStore.Msg(
                id, sender, name, TalkStore.TEXT, body, Instant.EPOCH.plusSeconds(sec));
    }

    private static String plain(TalkLayout.Line line) {
        return PlainTextComponentSerializer.plainText().serialize(line.text());
    }

    @Test
    void ownMessagesSitRightWithUnreadCount() {
        List<TalkLayout.Line> lines =
                LAYOUT.layout(List.of(msg(5, ME, "me", "hi")), ME, Map.of(ME, 5L, YOU, 4L), 8);
        assertEquals(1, lines.size());
        assertEquals(TalkLayout.Align.RIGHT, lines.getFirst().align());
        assertEquals("1 hi", plain(lines.getFirst()));
        List<TalkLayout.Line> read =
                LAYOUT.layout(List.of(msg(5, ME, "me", "hi")), ME, Map.of(ME, 5L, YOU, 5L), 8);
        assertEquals("hi", plain(read.getFirst()));
    }

    @Test
    void othersGetANameLineWithTheirHeadAndLongTextWraps() {
        List<TalkLayout.Line> lines =
                LAYOUT.layout(List.of(msg(1, YOU, "you", "aaaa bbbb cccc dddd")), ME, Map.of(), 8);
        assertEquals("you", plain(lines.getFirst()));
        assertEquals(YOU, lines.getFirst().head());
        assertTrue(lines.size() > 2);
        for (TalkLayout.Line line : lines.subList(1, lines.size())) {
            assertTrue(line.width() <= 60 - TalkLayout.INDENT, plain(line));
            assertEquals(TalkLayout.Align.LEFT, line.align());
            assertNull(line.head());
        }
    }

    @Test
    void theSamePersonTalkingOnSkipsTheNameLine() {
        List<TalkLayout.Line> lines =
                LAYOUT.layout(
                        List.of(msg(1, YOU, "you", "a"), msg(2, YOU, "you", "b", 30)),
                        ME,
                        Map.of(),
                        8);
        assertEquals(List.of("you", "a", "b"), lines.stream().map(TalkLayoutTest::plain).toList());
        List<TalkLayout.Line> later =
                LAYOUT.layout(
                        List.of(msg(1, YOU, "you", "a"), msg(2, YOU, "you", "b", 600)),
                        ME,
                        Map.of(),
                        8);
        assertEquals(4, later.size());
    }

    @Test
    void keepsOnlyTheLastLines() {
        List<TalkStore.Msg> many =
                List.of(msg(1, YOU, "y", "a"), msg(2, ME, "m", "b"), msg(3, YOU, "y", "c"));
        List<TalkLayout.Line> lines = LAYOUT.layout(many, ME, Map.of(), 2);
        assertEquals(2, lines.size());
        assertEquals("c", plain(lines.getLast()));
    }
}
