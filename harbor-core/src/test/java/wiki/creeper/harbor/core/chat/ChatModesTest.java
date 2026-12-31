package wiki.creeper.harbor.core.chat;

import static org.junit.jupiter.api.Assertions.*;
import static wiki.creeper.harbor.core.chat.ChatModes.Route.*;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.format.ShadowColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.GlyphText;
import wiki.creeper.harbor.core.api.PartyService.Party;
import wiki.creeper.harbor.core.chat.ChatModes.Choice;

class ChatModesTest {
    @Test
    void channelButtonsUseCompactSpritesAndKeepTheIconAndCaptionTogether() {
        var plain = PlainTextComponentSerializer.plainText();
        var names = List.of("전체", "서버", "길드", "파티", "소라톡", "귓속말", "마작", "닫기");
        String icons = "\uE317\uE323\uE32A\uE329\uE31B\uE328\uE315\uE326";
        for (String current : List.of("전체", "서버", "길드", "파티", "소라톡", "귓속말 · Other", "마작", "전환 중")) {
            for (int i = 0; i < names.size(); i++) {
                String name = names.get(i);
                var children = ChatModes.channelButton(name, current).children();
                var art = children.getFirst();
                String picture = plain.serialize(art);
                boolean close = name.equals("닫기");
                boolean active = current.equals(i == 5 ? "귓속말 · Other" : name);
                char left = close ? '\uE346' : active ? '\uE340' : '\uE349';
                assertTrue(picture.contains(left + GlyphText.space(-1) + (char) (left + 2)));
                assertTrue(picture.indexOf(icons.charAt(i)) >= 0);
                assertEquals(Key.key("harbor:quick_menu"), art.font());
                var text = children.get(1);
                assertEquals(name, plain.serialize(text));
                assertEquals(Key.key("minecraft:default"), text.font());
                assertEquals(close ? 0x343140 : 0xFFFFFE, text.color().value());
                assertEquals(ShadowColor.none(), text.shadowColor());
                assertTrue(28 + GlyphText.width(text) <= 96);
            }
        }
    }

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
