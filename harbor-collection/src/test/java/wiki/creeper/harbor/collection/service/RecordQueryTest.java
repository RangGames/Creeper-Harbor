package wiki.creeper.harbor.collection.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;

class RecordQueryTest {
    private static final Set<String> SPECIES =
            Set.of("왕연어", "항구 고등어", "갈대 송사리", "은어", "은어 채팅", "채팅");

    private static Optional<RecordQuery<String>> parse(String line) {
        return RecordQuery.parse(line, name -> Optional.of(name).filter(SPECIES::contains));
    }

    @Test
    void exactNamesTakePriorityOverOutputSuffixes() {
        for (String species : SPECIES) {
            assertEquals(
                    Optional.of(new RecordQuery<>(species, false)), parse(" " + species + " "));
        }
        assertEquals(Optional.of(new RecordQuery<>("은어 채팅", true)), parse("은어 채팅 채팅"));
    }

    @Test
    void onlyATerminalOptionAfterACompleteSpeciesSelectsChat() {
        for (String species : Set.of("왕연어", "항구 고등어", "갈대 송사리")) {
            assertEquals(Optional.of(new RecordQuery<>(species, true)), parse(species + "  채팅 "));
        }
        for (String invalid : Set.of("", "이름없음 채팅", "항구 채팅", "왕연어채팅", "왕연어 채팅 추가")) {
            assertTrue(parse(invalid).isEmpty());
        }
    }

    @Test
    void completionOnlyReplacesTheOptionToken() {
        for (String species : Set.of("왕연어", "항구 고등어", "갈대 송사리")) {
            for (String prefix : Set.of("", "채", "채팅")) {
                String line = species + " " + prefix;
                int start = RecordQuery.optionStart(line, SPECIES::contains);
                assertEquals(species + " 채팅", line.substring(0, start) + RecordQuery.CHAT);
            }
        }
        for (String line : Set.of("왕연어", "항구 고", "없는 어종 ", "왕연어 다른", "은어 채팅")) {
            assertEquals(-1, RecordQuery.optionStart(line, SPECIES::contains));
        }
    }
}
