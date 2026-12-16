package wiki.creeper.harbor.common.content.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.StringReader;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

class RpgWeaponTest {
    private static ItemDef tool(String stats) {
        var errors = new ValidationErrors();
        var yaml =
                """
                id: item/tool/test
                name: Test
                type: tool
                grade: common
                base_item: minecraft:stick
                model: harbor:tool/test
                tradeable: false
                season_reset: true
                stats: %s
                """
                        .formatted(stats);
        var node = YamlNode.parse("items/test.yml", new StringReader(yaml), errors).orElseThrow();
        var def = ItemDef.parse(node, new ParseContext());
        assertTrue(errors.isEmpty(), errors.format());
        return def;
    }

    @Test
    void weaponStatsAreIndependentOfRodsAndSpecies() {
        var b = Balance.of(Map.of("rpg.rod_attack", "7"));
        var tool = tool("{rpg_attack: 2}");
        var stats = RpgWeapon.from(tool, b).orElseThrow();
        assertEquals(2, stats.attack());
        assertEquals(10, stats.hitTicks());
        assertEquals("0.5", stats.seconds());
        assertEquals(
                "0.35",
                RpgWeapon.from(tool, Balance.of(Map.of("rpg.hit_ticks", "7")))
                        .orElseThrow()
                        .seconds());
        assertTrue(RpgWeapon.from(tool("{}"), b).isEmpty());
        assertTrue(RpgWeapon.from(tool("{rpg_attack: -1}"), b).isEmpty());
    }
}
