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
    private static ItemDef tool(String id, String stats) {
        var errors = new ValidationErrors();
        var yaml =
                """
                id: %s
                name: Test
                type: tool
                grade: common
                base_item: minecraft:stick
                model: harbor:tool/test
                tradeable: false
                season_reset: true
                stats: %s
                """
                        .formatted(id, stats);
        var node = YamlNode.parse("items/test.yml", new StringReader(yaml), errors).orElseThrow();
        var def = ItemDef.parse(node, new ParseContext());
        assertTrue(errors.isEmpty(), errors.format());
        return def;
    }

    @Test
    void onlyLandingNetsCanDealRpgDamage() {
        var b = Balance.of(Map.of());
        assertTrue(RpgWeapon.from(tool("item/tool/rake", "{rpg_attack: 9}"), b).isEmpty());
        assertTrue(RpgWeapon.from(tool("item/rod/bamboo", "{rpg_attack: 9}"), b).isEmpty());
        var tool = tool("item/tool/bugnet", "{rpg_attack: 2}");
        var stats = RpgWeapon.from(tool, b).orElseThrow();
        assertEquals(2, stats.attack());
        assertEquals(10, stats.hitTicks());
        assertEquals("0.5", stats.seconds());
        assertEquals(
                "0.35",
                RpgWeapon.from(tool, Balance.of(Map.of("rpg.hit_ticks", "7")))
                        .orElseThrow()
                        .seconds());
        assertTrue(RpgWeapon.from(tool("item/tool/bugnet", "{}"), b).isEmpty());
        assertTrue(RpgWeapon.from(tool("item/tool/bugnet", "{rpg_attack: -1}"), b).isEmpty());
    }

    @Test
    void forgedNets() {
        for (String kind : java.util.List.of("coral", "tide", "abyss")) {
            var base =
                    RpgWeapon.from(
                                    tool(
                                            "item/tool/bugnet_" + kind,
                                            "{rpg_attack: 3, rpg_hit_ticks: 8}"),
                                    Balance.of(Map.of()))
                            .orElseThrow();
            assertEquals(new RpgWeapon(3, 8), base.forged(-1));
            for (int n = 1; n <= 10; n++) {
                var prev = base.forged(n - 1);
                assertEquals(prev.attack() + n % 2, base.forged(n).attack());
                assertEquals(prev.hitTicks() - (1 - n % 2), base.forged(n).hitTicks());
            }
            assertEquals("0.15", base.forged(11).seconds());
        }
    }
}
