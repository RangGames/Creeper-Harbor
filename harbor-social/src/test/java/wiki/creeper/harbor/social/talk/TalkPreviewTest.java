package wiki.creeper.harbor.social.talk;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.social.profile.ProfileMenu;

class TalkPreviewTest {
    @Test
    void listAndNotificationCutsKeepWholeCodePoints() {
        assertEquals("낚시🐋", TalkLayout.preview("낚시🐋", 3));
        assertEquals("낚시🐋…", TalkLayout.preview("낚시🐋성공", 3));
        assertEquals("낚시🐋", ProfileMenu.clean("낚시🐋성공", 3));
    }
}
