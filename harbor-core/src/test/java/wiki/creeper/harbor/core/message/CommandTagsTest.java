package wiki.creeper.harbor.core.message;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.ArrayList;
import java.util.List;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.junit.jupiter.api.Test;

class CommandTagsTest {
    @Test
    void templateCommandsBecomeCustomClicks() {
        var lines = new ArrayList<String>();
        var click = ClickEvent.custom(Key.key("harbor", "test"), null);
        var tags =
                MessageManager.commandTags(
                        line -> {
                            lines.add(line);
                            return click;
                        });
        var result =
                MiniMessage.miniMessage()
                        .deserialize("<click:run_command:'/튜토리얼 시작'>시작</click>", tags);
        assertEquals(click, result.clickEvent());
        assertEquals(List.of("/튜토리얼 시작"), lines);
    }

    @Test
    void suggestionsAndInsertedTextDoNotExecute() {
        var lines = new ArrayList<String>();
        var tags =
                MessageManager.commandTags(
                        line -> {
                            lines.add(line);
                            return ClickEvent.suggestCommand(line);
                        });
        var mm = MiniMessage.miniMessage();
        assertEquals(
                ClickEvent.suggestCommand("/파티 "),
                mm.deserialize("<click:suggest_command:'/파티 '>입력</click>", tags).clickEvent());
        assertEquals(
                ClickEvent.copyToClipboard("123"),
                mm.deserialize("<click:copy_to_clipboard:'123'>복사</click>", tags).clickEvent());
        var raw = "<click:run_command:'/출항'>입력</click>";
        assertEquals(
                Component.text(raw),
                mm.deserialize("<player>", tags, Placeholder.unparsed("player", raw)));
        assertTrue(lines.isEmpty());
    }
}
