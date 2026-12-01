package wiki.creeper.harbor.boss.content;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.logic.HookDuties;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

/** Hook phase {@code assist} block parsing and balance fallbacks. */
class HookAssistDefTest {

    private static HookAssistDef parse(String yaml, ValidationErrors errors) {
        YamlNode node = YamlNode.parse("test.yml", new StringReader(yaml), errors).orElseThrow();
        return HookAssistDef.parse(node);
    }

    @Test
    void bossValuesWinAndGapsTakeBalance() {
        ValidationErrors errors = new ValidationErrors();
        HookAssistDef def =
                parse(
                        """
                        snag: {interval: 5, tension: 0.3, animation: mud_spit}
                        pull: {interval: 0}
                        """,
                        errors);
        assertTrue(errors.isEmpty(), errors::toString);
        BossBalance bb =
                new BossBalance(
                        Balance.of(
                                Map.of(
                                        "boss.hook.assist.snag.window",
                                        "3",
                                        "boss.hook.assist.harpoon.gauge",
                                        "0.05")));
        HookDuties.Rules r = def.resolve(bb);
        assertEquals(100, r.snagIntervalTicks());
        assertEquals(60, r.snagWindowTicks());
        assertEquals(0.3, r.snagTension(), 1e-9);
        assertEquals(2, r.snagClicks());
        assertEquals(0.05, r.harpoonGauge(), 1e-9);
        assertEquals(40, r.creditTicks());
        assertTrue(r.snags());
        assertTrue(r.harpoons());
        assertFalse(r.pulls());
        assertEquals("mud_spit", def.animation());
        assertEquals("minecraft:muddy_mangrove_roots", def.block(bb));
    }

    @Test
    void rejectsUnknownKeysAndBadRatios() {
        ValidationErrors errors = new ValidationErrors();
        parse("snag: {tension: 2, wobble: 1}\nextra: 1\n", errors);
        assertEquals(3, errors.size(), errors::toString);
    }
}
