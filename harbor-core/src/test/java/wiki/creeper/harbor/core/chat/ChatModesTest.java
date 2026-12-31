package wiki.creeper.harbor.core.chat;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static wiki.creeper.harbor.core.chat.ChatModes.Route.*;

import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.PartyService.Party;
import wiki.creeper.harbor.core.chat.ChatModes.Choice;

class ChatModesTest {
    @Test
    void aliasesAndUnknownNames() {
        assertEquals("길드", ChatModes.canonical("선단"));
        assertEquals("전체", ChatModes.canonical("일반"));
        assertEquals("소라톡", ChatModes.canonical("톡"));
        assertEquals("귓속말", ChatModes.canonical("귓"));
        assertEquals("", ChatModes.canonical("길드 메시지"));
    }

    @Test
    void privateDestinationsNeverBecomeGlobal() {
        UUID id = UUID.randomUUID();
        assertEquals(DEFAULT, ChatModes.route(false, null));
        assertEquals(BLOCK, ChatModes.route(true, null));
        assertEquals(BLOCK, ChatModes.route(true, new Choice("전체", null, null, 0)));
        assertEquals(BLOCK, ChatModes.route(false, new Choice("파티", null, null, 0)));
        assertEquals(BLOCK, ChatModes.route(false, new Choice("귓속말", null, null, 0)));
        assertEquals(BLOCK, ChatModes.route(false, new Choice("마작", null, null, 0)));
        assertEquals(
                WHISPER,
                ChatModes.route(false, new Choice("귓속말", null, new PlayerRef(id, "Other"), 0)));
        assertEquals(
                PARTY,
                ChatModes.route(false, new Choice("파티", new Party(id, id, List.of()), null, 0)));
        assertEquals(TABLE, ChatModes.route(false, new Choice("마작", null, null, 2)));
        assertEquals(GLOBAL, ChatModes.route(false, new Choice("전체", null, null, 0)));
        assertEquals(SERVER, ChatModes.route(false, new Choice("서버", null, null, 0)));
    }
}
