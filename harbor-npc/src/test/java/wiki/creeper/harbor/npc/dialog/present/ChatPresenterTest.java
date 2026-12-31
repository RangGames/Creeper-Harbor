package wiki.creeper.harbor.npc.dialog.present;

import static org.junit.jupiter.api.Assertions.*;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.audience.Audience;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.MessageService;

class ChatPresenterTest {
    private final List<Component> received = new ArrayList<>();
    private final Audience viewer =
            new Audience() {
                @Override
                public void sendMessage(Component message) {
                    received.add(message);
                }
            };

    private final ChatPresenter chat =
            new ChatPresenter(
                    new MessageService() {
                        @Override
                        public Component get(String key, TagResolver... values) {
                            assertEquals("npc.dialog.style.chat", key);
                            return MiniMessage.miniMessage()
                                    .deserialize("<speaker> » <text>", values);
                        }

                        @Override
                        public void send(Audience target, String key, TagResolver... values) {
                            fail();
                        }

                        @Override
                        public boolean has(String key) {
                            return true;
                        }
                    },
                    null);

    private static Frame page(Component speaker, Component text) {
        return new Frame(
                NpcId.parse("npc/daon"),
                speaker,
                text,
                List.of(new Dialogs.Choice(Component.text("대답하기"), Component.empty())),
                false,
                false,
                0,
                i -> fail());
    }

    @Test
    void oneFullLineWithoutOptionsOrTypewriterFragments() {
        chat.transcript(viewer, page(Component.text("다온"), Component.text("장화 한 짝 못 봤어?")));
        assertEquals(
                List.of(Component.text("다온 » 장화 한 짝 못 봤어?")),
                received.stream().map(Component::compact).toList());
    }

    @Test
    void keepNarrationIntactAndSkipButtonsOnly() {
        var narration = Component.text("(장화 밑창에 모래가 묻어 있다.)");
        chat.transcript(viewer, page(Component.empty(), narration));
        chat.transcript(viewer, page(Component.text("다온"), null));
        chat.transcript(viewer, page(Component.text("다온"), Component.empty()));
        assertEquals(List.of(narration), received);
    }
}
