package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.google.gson.JsonParser;
import java.util.List;
import org.junit.jupiter.api.Test;

class DockCommandTest {
    private static void roundTrip(String line, String expected) {
        var arrival = DockCommand.parse(line).orElseThrow().arrival().orElseThrow();
        var ticket = JsonParser.parseString(arrival.ticket("island")).getAsJsonObject();
        assertEquals(expected, DockArrival.read(ticket, "island").orElseThrow().command(), line);
        assertTrue(DockArrival.read(ticket, "play").isEmpty());
    }

    @Test
    void allDockAliasesAndActions() {
        for (String root : List.of("부두", "섬", "나의항구", "항구", "harbor-world:부두")) {
            roundTrip("/" + root, "부두 이동");
            for (String args :
                    List.of(
                            "이동",
                            "성장",
                            "통계",
                            "순위",
                            "협업",
                            "최근",
                            "추천목록",
                            "목록",
                            "검색",
                            "검색 푸른 바다",
                            "메뉴",
                            "정보",
                            "둘러보기 인기 2",
                            "경계",
                            "확장",
                            "랜덤",
                            "방명록",
                            "방명록 쓰기 안녕",
                            "이름 푸른 바다",
                            "인사말 반가워요",
                            "시간 새벽",
                            "날씨 맑음",
                            "추방 Alex",
                            "차단 Alex",
                            "차단해제 Alex",
                            "방문",
                            "방문 _Sailor",
                            "설정",
                            "좋아요",
                            "입구",
                            "도구",
                            "상점",
                            "방문자",
                            "방문자 추가",
                            "방문자 제거 Alex")) roundTrip(root + "  " + args, "부두 " + args);
        }
        roundTrip("/섬 방문   Alex", "부두 방문 Alex");
        roundTrip("/어획전시", "어획전시");
        roundTrip("어획전시 내기록", "어획전시 내기록");
    }

    @Test
    void keepInvalidDockRequestsLocalAndOtherCommandsSeparate() {
        for (String line :
                List.of(
                        "부두 나가기",
                        "섬 없는명령",
                        "항구 방문 Alex Bob",
                        "나의항구 시간 무효",
                        "부두 이름 x\nstop",
                        "부두 둘러보기 0"))
            assertTrue(DockCommand.parse(line).orElseThrow().arrival().isEmpty());
        for (String line : List.of("선단 부두", "출항", "어획전시 등록", "어획전시 철회", "other:부두"))
            assertTrue(DockCommand.parse(line).isEmpty());
    }

    @Test
    void rejectForgedActions() {
        var value = JsonParser.parseString(DockArrival.PERSONAL.ticket("island")).getAsJsonObject();
        for (String action : List.of("op Alex", "방문 Alex", "메뉴\nstop", "차단 Alex extra")) {
            value.addProperty("action", action);
            assertTrue(DockArrival.read(value, "island").isEmpty());
        }
        value.addProperty("action", "메뉴");
        value.addProperty("fleet", "");
        assertTrue(DockArrival.read(value, "island").isEmpty());
    }
}
