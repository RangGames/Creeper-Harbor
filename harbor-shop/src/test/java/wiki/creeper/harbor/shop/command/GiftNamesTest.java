package wiki.creeper.harbor.shop.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.shop.content.CosmeticDef;

class GiftNamesTest {
    @Test
    void keepsProductIdentityAndFiltersSuggestions() throws Exception {
        var loader = new ContentLoader();
        loader.register(CosmeticDef.TYPE);
        var defs = loader.load(Path.of("..", "content")).orThrow().all(CosmeticDef.TYPE);
        var rod = GiftNames.resolve(defs, "산호 낚싯대").orElseThrow();
        assertTrue(rod.giftable());
        for (String raw :
                List.of(
                        "산호낚싯대",
                        "산호  낚싯대",
                        "rod_coral",
                        "cosmetic/rod_coral",
                        "harbor:cosmetic/rod_coral")) {
            assertEquals(rod, GiftNames.resolve(defs, raw).orElseThrow());
        }
        defs.values()
                .forEach(d -> assertEquals(d, GiftNames.resolve(defs, d.name()).orElseThrow()));
        assertTrue(GiftNames.resolve(defs, "산호").isEmpty());
        assertTrue(
                GiftNames.resolve(
                                Map.of(
                                        HarborId.parse("cosmetic/a"),
                                        rod,
                                        HarborId.parse("cosmetic/b"),
                                        rod),
                                "산호 낚싯대")
                        .isEmpty());
        var b = new SuggestionsBuilder("rod_", 0);
        GiftNames.suggest(b, defs, rod::equals);
        assertEquals(1, b.build().getList().size());
        assertEquals("산호 낚싯대", b.build().getList().getFirst().getText());
    }
}
