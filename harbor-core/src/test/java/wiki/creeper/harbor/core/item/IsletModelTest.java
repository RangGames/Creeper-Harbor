package wiki.creeper.harbor.core.item;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Map;
import net.kyori.adventure.key.Key;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.id.ItemId;

class IsletModelTest {
    @Test
    void migratesOnlyMatchingLegacyIsletModels() {
        var old =
                Map.of(
                        "key", "minecraft:tripwire_hook",
                        "shell", "harbor:material/clam",
                        "coral", "harbor:material/coral_fragment",
                        "tablet", "harbor:tool/sea_chart",
                        "relic", "harbor:material/boss_scale");
        for (var entry : old.entrySet()) {
            var id = ItemId.parse("item/islet/" + entry.getKey());
            assertTrue(ItemManager.sharedIsletModel(id, Key.key(entry.getValue())));
            assertFalse(
                    ItemManager.sharedIsletModel(id, Key.key("harbor:islet/" + entry.getKey())));
            assertFalse(ItemManager.sharedIsletModel(id, Key.key("harbor:cosmetic/skin")));
            assertFalse(ItemManager.sharedIsletModel(id, null));
            assertFalse(
                    ItemManager.sharedIsletModel(
                            ItemId.parse("item/material/clam"), Key.key(entry.getValue())));
        }
        assertFalse(
                ItemManager.sharedIsletModel(
                        ItemId.parse("item/islet/coral"), Key.key("harbor:material/clam")));
    }
}
