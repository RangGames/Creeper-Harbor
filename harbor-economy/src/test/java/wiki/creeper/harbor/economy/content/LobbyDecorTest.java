package wiki.creeper.harbor.economy.content;

import static org.junit.jupiter.api.Assertions.*;

import java.io.StringReader;
import java.nio.file.Path;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;

class LobbyDecorTest {
    @Test
    void storefrontUsesDockCatalogAndExcludesBlocksAndTanks() {
        var errors = new ValidationErrors();
        var entries =
                YamlNode.read(
                                Path.of("../content/world/housing_decor.yml"),
                                "housing_decor.yml",
                                errors)
                        .orElseThrow()
                        .asList();
        int stock = 0;
        for (var node : entries) {
            var item = LobbyDecor.parse(node, new ParseContext());
            if (!node.has("furniture")) {
                assertFalse(item.available(10));
                continue;
            }
            stock++;
            assertEquals(HarborId.parse(node.string("id")), item.id());
            assertEquals(node.longValue("price", -1), item.price());
            assertEquals(node.integer("amount", 1), item.amount());
            int tier = node.integer("reputation_min", 0);
            assertTrue(item.available(tier));
            assertFalse(item.available(tier - 1));
        }
        assertTrue(stock > 0);
        assertTrue(errors.isEmpty(), errors::format);
    }

    @Test
    void invalidOffersDoNotLoad() {
        var errors = new ValidationErrors();
        var row =
                YamlNode.parse(
                                "test",
                                new StringReader(
                                        "{id: decor/test, name: test, kind: block, furniture: furniture/a, amount: -1, price: 0}"),
                                errors)
                        .orElseThrow();
        LobbyDecor.parse(row, new ParseContext());
        assertEquals(3, errors.size());
    }
}
