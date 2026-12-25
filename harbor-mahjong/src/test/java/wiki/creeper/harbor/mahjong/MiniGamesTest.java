package wiki.creeper.harbor.mahjong;

import static org.junit.jupiter.api.Assertions.*;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import java.util.List;
import org.junit.jupiter.api.Test;

class MiniGamesTest {
    @Test
    void groupedNamesKeepCompletionPermissionsAndArguments() throws Exception {
        var d = new CommandDispatcher<String>();
        var game =
                d.register(
                        LiteralArgumentBuilder.<String>literal("2048")
                                .requires("player"::equals)
                                .executes(c -> 1)
                                .then(
                                        LiteralArgumentBuilder.<String>literal("나가기")
                                                .executes(c -> 2)));
        var shop =
                d.register(
                        LiteralArgumentBuilder.<String>literal("부띠끄")
                                .executes(c -> 3)
                                .then(
                                        LiteralArgumentBuilder.<String>literal("이름")
                                                .then(
                                                        RequiredArgumentBuilder
                                                                .<String, String>argument(
                                                                        "name",
                                                                        StringArgumentType
                                                                                .greedyString())
                                                                .executes(
                                                                        c ->
                                                                                "항구 빵집"
                                                                                                .equals(
                                                                                                        StringArgumentType
                                                                                                                .getString(
                                                                                                                        c,
                                                                                                                        "name"))
                                                                                        ? 4
                                                                                        : 0))));
        d.register(
                LiteralArgumentBuilder.<String>literal("미니게임")
                        .then(MiniGames.named("밀물[2048]", game))
                        .then(MiniGames.named("2048", game))
                        .then(MiniGames.named("크리퍼부띠끄", shop)));
        for (String command : List.of("2048", "미니게임 2048", "미니게임 밀물[2048]")) {
            assertEquals(1, d.execute(command, "player"));
            assertEquals(2, d.execute(command + " 나가기", "player"));
            assertThrows(CommandSyntaxException.class, () -> d.execute(command, "blocked"));
        }
        assertEquals(3, d.execute("미니게임 크리퍼부띠끄", "player"));
        assertEquals(4, d.execute("미니게임 크리퍼부띠끄 이름 항구 빵집", "player"));
        var suggestions = d.getCompletionSuggestions(d.parse("미니게임 밀", "player")).join();
        assertEquals("밀물[2048]", suggestions.getList().getFirst().getText());
    }
}
