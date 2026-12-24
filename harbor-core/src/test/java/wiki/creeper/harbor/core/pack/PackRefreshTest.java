package wiki.creeper.harbor.core.pack;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class PackRefreshTest {
    @Test
    void onlyRefreshesKnownOutdatedAutomaticPack() {
        String current = PackRefresh.AUTO_PACK_ID + "=new";
        String prior = PackRefresh.AUTO_PACK_ID + "=old";
        assertTrue(PackRefresh.needsUpdate(prior, current));
        assertFalse(PackRefresh.needsUpdate(current, current));
        assertFalse(PackRefresh.needsUpdate(null, current));
        assertFalse(PackRefresh.needsUpdate(prior + ",other=old", current));
        assertFalse(PackRefresh.needsUpdate("other=old", current));
    }
}
