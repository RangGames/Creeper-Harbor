package wiki.creeper.harbor.core.playerlog;

import static org.junit.jupiter.api.Assertions.assertEquals;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LogTextTest {

    @Test
    void masksSensitiveCommandArguments() {
        Set<String> masked = LogText.words("login /register, l");
        assertEquals("/login ***", LogText.maskCommand("/login hunter2", masked));
        assertEquals("/AuthMe:Login ***", LogText.maskCommand("/AuthMe:Login hunter2", masked));
        assertEquals("/login", LogText.maskCommand("/login", masked));
        assertEquals("/ LOGIN ***", LogText.maskCommand("/ LOGIN\tsecret", masked));
        assertEquals("/Auth:login ***", LogText.maskCommand("/Auth:login\tsecret", masked));
        assertEquals("/tp a b", LogText.maskCommand("/tp a b", masked));
    }

    @Test
    void chatAliasesNeverRepeatTheirBodyInCommandHistory() {
        for (String line :
                List.of(
                        "/선단 채팅 비밀",
                        "/길드 말 비밀",
                        "/fleet chat 비밀",
                        "/harbor:fc 비밀",
                        "/파티 채팅 비밀",
                        "/pArTy CHAT 비밀",
                        "/선단채팅 비밀",
                        "/minecraft:msg Someone 비밀",
                        "/w Someone 비밀",
                        "/답장 비밀",
                        "/me 비밀")) {
            assertEquals(line.split(" ", 2)[0] + " ***", LogText.maskCommand(line, Set.of()));
        }
        assertEquals("/선단 가입 바다", LogText.maskCommand("/선단 가입 바다", Set.of()));
        var line = LogText.submitted("/minecraft:msg Sea 안녕 모두", Set.of());
        assertEquals("chat.whisper", line.channel().action());
        assertEquals("안녕 모두", line.message());
        assertEquals("route=command status=submitted command=msg to=Sea", line.context());
        org.junit.jupiter.api.Assertions.assertNull(
                LogText.submitted("/msg Sea 안녕", Set.of("msg")));
        org.junit.jupiter.api.Assertions.assertNull(LogText.submitted("/fc 안녕", Set.of()));
    }

    @Test
    void wordsAcceptListsAndStrings() {
        assertEquals(Set.of("a", "b", "c"), LogText.words(List.of("A b", "/c")));
        assertEquals(Set.of(), LogText.words(null));
    }

    @Test
    void containerDiffShowsChangesOnly() {
        Map<String, Integer> before = Map.of("cod", 5, "harbor:item/rod", 1, "stone", 3);
        Map<String, Integer> after = Map.of("cod", 2, "stone", 3, "salmon", 4);
        assertEquals("-3 cod, -1 harbor:item/rod, +4 salmon", LogText.diff(before, after, 10));
        assertEquals("-3 cod, …+2", LogText.diff(before, after, 1));
        assertEquals("", LogText.diff(before, before, 10));
    }

    @Test
    void eventDetailDropsOwnPlayerAndSortsKeys() {
        UUID self = UUID.randomUUID();
        UUID other = UUID.randomUUID();
        String detail =
                LogText.eventDetail(
                        Map.of("seller", self.toString(), "buyer", other.toString(), "price", 30),
                        self);
        assertEquals("buyer=" + other + " price=30", detail);
    }

    @Test
    void clipAndEscape() {
        assertEquals("abc", LogText.clip("abc", 3));
        assertEquals("a…", LogText.clip("a🦈b", 3));
        assertEquals("ab…", LogText.clip("abcd", 3));
        assertEquals("50!% off!_x!!", LogText.likeEscape("50% off_x!"));
        assertEquals("1h 05m", LogText.duration(3900));
        assertEquals("2m 03s", LogText.duration(123));
    }
}
