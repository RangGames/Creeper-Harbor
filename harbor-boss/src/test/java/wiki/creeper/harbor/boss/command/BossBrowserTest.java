package wiki.creeper.harbor.boss.command;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;

class BossBrowserTest {
    @Test
    void bothLeaderboardsKeepTheOriginalTenthSecondPrecision() {
        assertEquals("0:00.0", BossBrowser.duration(0));
        assertEquals("0:59.9", BossBrowser.duration(59999));
        assertEquals("1:00.0", BossBrowser.duration(60000));
        assertEquals("61:03.4", BossBrowser.duration(3663499));
    }
}
