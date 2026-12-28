package wiki.creeper.harbor.season.command;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;
import wiki.creeper.harbor.season.api.TitleId;
import wiki.creeper.harbor.season.content.TitleDef;

class TitleNamesTest {
    @Test
    void allPlayerSuggestionsRoundTripWithoutInternalKeys() {
        var errors = new ValidationErrors();
        var rows =
                YamlNode.read(Path.of("../content/titles.yml"), "titles.yml", errors)
                        .orElseThrow()
                        .asList();
        var defs =
                rows.stream()
                        .map(n -> TitleDef.TYPE.parser().parse(n, new ParseContext()))
                        .toList();
        assertTrue(errors.isEmpty(), errors::format);
        assertFalse(defs.isEmpty());
        for (var def : defs) {
            String label = TitleNames.plain(def);
            assertFalse(label.contains("<") || label.contains(def.id().shortName()));
            assertEquals(def.id(), TitleNames.resolve(label, defs, id -> true).orElseThrow());
            assertTrue(TitleNames.resolve(label, defs, id -> false).isEmpty());
        }
    }

    @Test
    void namesWithSpacesLegacyKeysAndAmbiguity() {
        var first = new TitleDef(TitleId.of("codex_25"), "<white>초보 <gold>수집가", "common", "", true);
        var second = new TitleDef(TitleId.of("other"), "초보 수집가", "common", "", true);
        var defs = List.of(first, second);
        assertEquals("초보 수집가", TitleNames.plain(first));
        assertTrue(TitleNames.resolve("초보 수집가", defs, id -> true).isEmpty());
        for (String input :
                List.of(" 초보 수집가 ", "codex_25", "title/codex_25", "harbor:title/codex_25")) {
            assertEquals(
                    first.id(), TitleNames.resolve(input, defs, first.id()::equals).orElseThrow());
            assertTrue(TitleNames.resolve(input, defs, id -> false).isEmpty());
        }
    }
}
