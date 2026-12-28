package wiki.creeper.harbor.core.relay;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.suggestion.Suggestion;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

class LobbyRoutesTest {
    private final CommandDispatcher<String> dispatcher = new CommandDispatcher<>();

    LobbyRoutesTest() {
        var tree =
                new LobbyRoutes<String>(
                        ctx -> 1,
                        new RouteNames(
                                List.of("harbor", "coral_isles"),
                                List.of("군주의 분노", "해구의 군주"),
                                List.of("군주의 분노"),
                                List.of("가라앉은 왕궁")));
        for (String name : LobbyRoutes.LABELS) dispatcher.register(tree.root(name));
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
    void playerRootsOnly() throws CommandSyntaxException {
        assertEquals(45, Set.copyOf(LobbyRoutes.LABELS).size());
        for (String name : LobbyRoutes.LABELS) {
            assertEquals(1, dispatcher.execute(name, "player"));
            assertTrue(complete(name.substring(0, 1)).contains(name));
        }
        for (String name : List.of("forgeglowset", "부두", "선단", "출항", "퀘스트", "경매", "harbor"))
            assertNull(dispatcher.getRoot().getChild(name));
    }

    @Test
    void commandsAndArguments() throws CommandSyntaxException {
        for (String line :
                List.of(
                        "낚시 요약",
                        "판매 전부",
                        "선박 회수",
                        "항해 취소",
                        "해도 지도 harbor",
                        "어획전시 등록 오늘 잡았어요",
                        "여정 2장",
                        "보스 역할 선장",
                        "보스 기록 군주의 분노 전체",
                        "던전 입장 가라앉은 왕궁")) assertEquals(1, dispatcher.execute(line, "player"));
        assertEquals(List.of("날씨"), complete("낚시 날"));
        assertEquals(List.of("coral_isles"), complete("해도 지도 c"));
        assertEquals(List.of("군주의 분노"), complete("보스 입장 "));
        assertEquals(List.of("군주의 분노 전체"), complete("보스 기록 군주의 분노 "));
        assertEquals(List.of("선장"), complete("보스 역할 선"));
        assertEquals(List.of("가라앉은 왕궁"), complete("던전 입장 가"));
        assertEquals(List.of("선박"), complete("여정 선"));
        assertEquals(List.of("내기록"), complete("어획전시 내"));
        assertThrows(CommandSyntaxException.class, () -> dispatcher.execute("판매 오류", "player"));
    }

    @Test
    void namesFromContent(@TempDir Path root) throws Exception {
        Files.writeString(root.resolve("regions.yml"), "- id: region/harbor\n");
        Files.writeString(
                Files.createDirectory(root.resolve("bosses")).resolve("boss.yml"),
                "- name: '<red>바다의 왕'\n  type: raid\n- name: '<green>해구'\n  type: sea\n");
        var names = RouteNames.load(root);
        assertEquals(List.of("harbor"), names.regions());
        assertEquals(List.of("바다의 왕"), names.raids());
        assertEquals(List.of("바다의 왕", "해구"), names.bosses());
        assertTrue(names.dungeons().isEmpty());
    }
}
