package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import java.util.List;
import org.junit.jupiter.api.Test;

class DockTreeTest {
    private final CommandDispatcher<String> dispatcher = new CommandDispatcher<>();

    DockTreeTest() {
        var tree =
                new DockTree<String>(
                        ctx ->
                                DockCommand.parse(ctx.getInput())
                                                .orElseThrow()
                                                .arrival()
                                                .isPresent()
                                        ? 1
                                        : 0,
                        (ctx, b) -> b.suggest("ZenE_").buildFuture(),
                        (ctx, b) -> b.suggest("Alex").buildFuture());
        dispatcher.register(tree.root());
    }

    private List<String> complete(String text) {
        return dispatcher
                .getCompletionSuggestions(dispatcher.parse(text, "player"))
                .join()
                .getList()
                .stream()
                .map(Suggestion::getText)
                .toList();
    }

    @Test
    void suggestCommandsAndContextualArguments() {
        assertEquals(List.of("부두"), complete("부"));
        assertTrue(complete("부두 방").containsAll(List.of("방문", "방문자", "방명록")));
        assertEquals(List.of("ZenE_"), complete("부두 방문 Ze"));
        assertEquals(List.of("Alex"), complete("부두 방문자 추가 A"));
        assertEquals(List.of("인기"), complete("부두 둘러보기 인"));
        assertTrue(complete("부두 시간 ").containsAll(List.of("낮", "밤", "새벽", "노을", "기본")));
    }

    @Test
    void validClientInputsRemainDirectArrivals() throws CommandSyntaxException {
        for (String line :
                List.of(
                        "부두",
                        "부두 방문",
                        "부두 방문 ZenE_",
                        "부두 메뉴",
                        "부두 이동",
                        "부두 둘러보기 인기 2",
                        "부두 검색 푸른 바다",
                        "부두 방문자 제거 Alex",
                        "부두 방명록 쓰기 안녕하세요",
                        "부두 날씨 맑음")) assertEquals(1, dispatcher.execute(line, "player"), line);
        assertEquals(0, dispatcher.execute("부두 나가기", "player"));
        for (String invalid : List.of("부두 둘러보기 0", "부두 방문 Alex Bob", "부두 날씨 없음"))
            assertThrows(CommandSyntaxException.class, () -> dispatcher.execute(invalid, "player"));
    }
}
