package wiki.creeper.harbor.core.api;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.Objects;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.HarborId;

class ContentNamesTest {
    @Test
    void savedReferencesUseCanonicalNamesAcrossBackends() {
        assertEquals("레오", ContentNames.plain(HarborId.parse("npc/reo")));
        assertEquals("보리", ContentNames.plain(HarborId.parse("harbor:npc/cook")));
        assertEquals("항구 고등어", ContentNames.plain(HarborId.parse("fish/harbor_mackerel")));
        assertEquals("지렁이", ContentNames.plain(HarborId.parse("item/bait/earthworm")));
        assertEquals(
                "가구 상점 간판", ContentNames.plain(HarborId.parse("furniture/furnitureshop_sign")));
        assertEquals("…", ContentNames.plain(HarborId.parse("other:fish/harbor_mackerel")));
    }

    @Test
    void everyBundledLabelRendersWithoutAPlaceholderOrId() throws Exception {
        try (var reader =
                new BufferedReader(
                        new InputStreamReader(
                                Objects.requireNonNull(
                                        ContentNames.class.getResourceAsStream(
                                                "/harbor-labels.tsv")),
                                StandardCharsets.UTF_8))) {
            for (String line; (line = reader.readLine()) != null; ) {
                String key = line.substring(0, line.indexOf('\t'));
                String label = ContentNames.plain(HarborId.parse(key));
                assertFalse(label.isBlank() || label.contains("미확인"), key);
                assertNotEquals("…", label, key);
                assertNotEquals(key, label);
            }
        }
    }
}
