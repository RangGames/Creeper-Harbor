package wiki.creeper.harbor.social.fleet;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class FleetLobbyTest {
    @Test
    void limitsAutomaticActions() {
        for (String cmd : java.util.List.of("문양저장", "공지", "초대", "창고", "부두", "방문"))
            assertTrue(Fleet.localAction(cmd, ""));
        for (String cmd :
                java.util.List.of("가입", "탈퇴", "해산", "생성", "추방", "공개", "위임", "승인", "직책", "승계", "원정"))
            assertFalse(Fleet.localAction(cmd, "모집"));
        assertTrue(Fleet.localAction("원정", "종료"));
    }
}
