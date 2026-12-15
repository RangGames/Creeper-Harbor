package wiki.creeper.harbor.boss.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Signature mechanic block ({@code mechanic:}) parsing. */
class BossMechanicTest {

    private static BossMechanic parse(String yaml, ValidationErrors errors) {
        YamlNode node = YamlNode.parse("test.yml", new StringReader(yaml), errors).orElseThrow();
        return BossMechanic.parse(node, List.of());
    }

    @Test
    void hideReadsPointsAndSeconds() {
        ValidationErrors errors = new ValidationErrors();
        BossMechanic m =
                parse(
                        "{kind: hide, points: [[-8, 0, -11], [8, 0, -11]], interval: 20, window:"
                                + " 7, groggy: 4, power: 15}",
                        errors);
        assertTrue(errors.isEmpty(), errors::toString);
        assertEquals(BossMechanic.Kind.HIDE, m.kind());
        assertEquals(2, m.points().size());
        assertEquals(400, m.intervalTicks());
        assertEquals(140, m.windowTicks());
        assertEquals(80, m.groggyTicks());
        assertEquals(15, m.power(), 1e-9);
    }

    @Test
    void rejectsMissingPiecesAndUnknownPatterns() {
        ValidationErrors errors = new ValidationErrors();
        parse("{kind: hide, points: [[0, 0, 0]]}", errors);
        assertEquals(2, errors.size(), errors::toString);
        ValidationErrors e2 = new ValidationErrors();
        BossMechanic mud = parse("{kind: mud, patterns: [nope]}", e2);
        assertEquals(1, e2.size(), e2::toString);
        assertFalse(mud.triggeredBy("other"));
    }
}
