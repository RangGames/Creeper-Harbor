package wiki.creeper.harbor.quest.service;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.regex.Pattern;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.GlyphText;

class JourneyLinksTest {
    private static String plain(Component text) {
        return PlainTextComponentSerializer.plainText().serialize(text);
    }

    private static void assertNoClicks(Component component) {
        assertTrue(component.clickEvent() == null);
        component.children().forEach(JourneyLinksTest::assertNoClicks);
    }

    @Test
    void installedLinksBecomeButtonsInAuthoredOrder(@TempDir Path dir) throws IOException {
        Files.copy(Path.of("../play-content/journey-messages.yml"), dir.resolve("messages_ko.yml"));
        var loader = new ContentLoader();
        loader.register(Messages.TYPE);
        var messages = loader.load(dir).orThrow().single(Messages.TYPE);
        var click = Pattern.compile("<click:run_command:'/([^']+)'");
        int tested = 0;
        for (String key : messages.keys()) {
            var template = messages.get(key).orElseThrow();
            if (!template.contains("<click:")) continue;
            var expected = click.matcher(template).results().map(m -> m.group(1)).toList();
            var parsed = JourneyLinks.read(template, Placeholder.unparsed("v0", "고등어"));
            assertEquals(
                    expected,
                    parsed.links().stream().map(JourneyLinks.Link::command).toList(),
                    key);
            assertNoClicks(parsed.body());
            for (var link : parsed.links()) {
                assertFalse(plain(link.label()).isBlank(), key);
                assertNoClicks(link.label());
            }
            tested += expected.size();
        }
        assertTrue(tested > 0);
    }

    @Test
    void expandsServerOverridesWithoutTurningPlayerTextIntoActions() {
        String supplied = "<click:run_command:'/부두 삭제'>안내</click>";
        var page =
                JourneyLinks.read(
                        "<v0> <gold><click:run_command:'/나의안내 타래'>[알림]</click> "
                                + "<click:suggest_command:'/채팅'>입력</click>",
                        Placeholder.unparsed("v0", supplied));
        assertEquals(
                List.of(
                        new JourneyLinks.Link(
                                "나의안내 타래", Component.text("알림", NamedTextColor.GOLD))),
                page.links());
        assertEquals(supplied + " 알림 입력", plain(page.body()));
        assertNoClicks(page.body());
    }

    @Test
    void linkOnlyLinesNeedNoDuplicateBodyAndIdenticalProseSurvives() {
        String action = "<aqua><click:run_command:'/여정 선박'>[선박]</click>";
        assertEquals(Component.empty(), JourneyLinks.read(action).body());
        assertEquals("선박 선박", plain(JourneyLinks.read("선박 " + action).body()));
    }

    @Test
    void longButtonNamesFitWithoutSplittingSupplementaryCharacters() {
        var label = Component.text("다음 의뢰 🚢".repeat(12));
        for (int columns : List.of(1, 2)) {
            var clipped = JourneyLinks.fit(label, columns);
            assertTrue(GlyphText.width(clipped) <= 292 / columns - 16);
            assertTrue(plain(clipped).endsWith("…"));
            assertFalse(
                    plain(clipped)
                            .codePoints()
                            .anyMatch(cp -> Character.getType(cp) == Character.SURROGATE));
        }
    }

    @Test
    void returnKeepsTheOriginPageAndSkipsIntermediateTurns() {
        var home = new JourneyPage.Route("");
        var list = home.child("3장").replace("3장 2").replace("3장 3");
        var picks = list.child("추천 3장");
        assertEquals(list, picks.back());
        assertEquals(list, picks.child("3장 3"));
        assertEquals(home, list.back());
        var tools = home.child("안내");
        var codex = tools.child("도감").child("도감 늪지").replace("도감 늪지 2");
        assertEquals(codex, codex.child("도감 늪지 2"));
        assertEquals(tools.child("도감"), codex.child("도감 산호").back());
        assertEquals(home, codex.child(""));
    }
}
