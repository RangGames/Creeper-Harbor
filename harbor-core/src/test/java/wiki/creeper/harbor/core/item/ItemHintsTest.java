package wiki.creeper.harbor.core.item;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class ItemHintsTest {
    @Test
    void starterToolsHaveSpecificControls() {
        assertEquals("net", ItemHints.key("item/tool/bugnet", "tool"));
        assertEquals("rake", ItemHints.key("item/tool/rake", "tool"));
        assertEquals("repair_kit", ItemHints.key("item/boat/repair_kit", "tool"));
        assertEquals("boat", ItemHints.key("item/boat/rowboat", "boat"));
        assertEquals("part", ItemHints.key("item/float/feather", "float"));
        assertEquals("bait", ItemHints.key("item/bait/earthworm", "bait"));
        assertEquals("summon", ItemHints.key("item/boss/summon_swamp_catfish", "tool"));
        assertNull(ItemHints.key("item/islet/rake", "tool"));
        assertNull(ItemHints.key("item/example/telescope", "tool"));
    }
}
