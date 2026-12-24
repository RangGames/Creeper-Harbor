package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import org.junit.jupiter.api.Test;

class CommandRelayLobbyTest {
    @Test
    void limitsAutomaticActions() {
        assertTrue(CommandRelay.fleetTravel("선단 부두"));
        assertTrue(CommandRelay.fleetTravel("선단 방문 바다"));
        for (String line :
                java.util.List.of(
                        "선단 탈퇴", "선단 해산 확인", "선단 부두 확인", "선단 방문 바다 추가", "선단 방문 /op", "선단 생성 바다 확인"))
            assertFalse(CommandRelay.fleetTravel(line));
    }
}
