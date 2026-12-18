package wiki.creeper.harbor.collection.service;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class CollectionRewardRefTest {
    @Test
    void preservesOldKeysAndFitsOverflow() {
        String raw = "codex1:1:00000000-0000-0000-0000-000000000001:";
        String limit = raw + "a".repeat(64 - raw.length());
        assertEquals(limit, CollectionRewardRef.fit(limit));
        String key = CollectionRewardRef.fit(limit + "a");
        assertTrue(key.length() <= 64);
        assertEquals(key, CollectionRewardRef.fit(limit + "a"));
        assertNotEquals(key, CollectionRewardRef.fit(limit + "b"));
        assertNotEquals(key, CollectionRewardRef.fit(limit.replace("codex1:", "codexr:") + "a"));
        assertNotEquals(key, CollectionRewardRef.fit(limit.replace(":1:", ":2:") + "a"));
    }
}
