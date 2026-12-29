package wiki.creeper.harbor.common.content.type;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;

class QuickMenuTest {

    private static QuickMenu load(String yaml) throws Exception {
        return QuickMenu.load(
                        Path.of("no-such-dir", "quick_menu.yml"),
                        new ByteArrayInputStream(yaml.getBytes(StandardCharsets.UTF_8)))
                .orElseThrow();
    }

    @Test
    void shippedLobbyMenuKeepsHarborActionsOutOfTheQueue() throws Exception {
        var menu = QuickMenu.load(Path.of("../content/quick_menu.yml"), null).orElseThrow();
        var lobby = menu.forRole("lobby").buttons();
        var commands = lobby.stream().map(QuickMenu.Button::command).toList();
        assertEquals(commands.size(), commands.stream().distinct().count());
        assertTrue(commands.containsAll(List.of("출항", "우편함", "경매", "퀘스트")));
        assertTrue(java.util.Collections.disjoint(commands, List.of("로비", "판매", "수리", "선박", "제작")));
        assertTrue(
                menu.forRole("main").buttons().stream().noneMatch(b -> b.command().equals("마작")));
    }

    @Test
    void shippedMenusReserveColorsAndUseDistinctIcons() throws Exception {
        var menu = QuickMenu.load(Path.of("../content/quick_menu.yml"), null).orElseThrow();
        assertEquals(3, menu.columns());
        for (String role : List.of("main", "lobby", "instance")) {
            var buttons = menu.forRole(role).buttons();
            assertEquals(
                    buttons.size(),
                    buttons.stream().map(QuickMenu.Button::icon).distinct().count(),
                    role);
            assertEquals(
                    buttons.size(),
                    buttons.stream().map(QuickMenu.Button::command).distinct().count(),
                    role);
            for (var b : buttons) {
                String expected =
                        switch (b.command()) {
                            case "로비" -> "green";
                            case "출항" -> "blue";
                            case "낚시 설정", "설정" -> "slate";
                            default -> "beige";
                        };
                assertEquals(expected, b.skin(), b.command());
                assertTrue(QuickMenu.ICONS.contains(b.icon()), b.command());
                assertTrue(!b.command().equals("마작"));
            }
        }
    }

    @Test
    void partiesFleetsAndSearchAreReachableFromTheFirstRowOnEveryBackend() throws Exception {
        var regular = QuickMenu.load(Path.of("../content/quick_menu.yml"), null).orElseThrow();
        var island =
                QuickMenu.load(Path.of("../island-content/quick_menu.yml"), null).orElseThrow();
        for (var menu :
                List.of(
                        regular.forRole("main"),
                        regular.forRole("instance"),
                        regular.forRole("lobby"),
                        island.forRole("main"))) {
            assertEquals(
                    List.of("파티", "선단", "도움말"),
                    menu.buttons().stream()
                            .limit(menu.columns())
                            .map(QuickMenu.Button::command)
                            .toList());
        }
    }

    @Test
    void buttonsForOtherRolesAreLeftOut() throws Exception {
        QuickMenu menu =
                load(
                        """
                        columns: 3
                        buttons:
                          - {label: "로비", command: "로비"}
                          - {label: "선박", command: "선박", roles: [main]}
                          - {label: "도감", command: "도감"}
                        """);
        assertEquals(3, menu.columns());
        assertEquals(
                List.of("로비", "선박", "도감"),
                menu.forRole("main").buttons().stream().map(QuickMenu.Button::label).toList());
        assertEquals(
                List.of("로비", "도감"),
                menu.forRole("lobby").buttons().stream().map(QuickMenu.Button::label).toList());
    }

    @Test
    void skinNeedsOneOfTheTwoSupportedWidths() throws Exception {
        String bad =
                """
                buttons:
                  - {label: "a", command: "a", skin: green, width: 99}
                """;
        assertTrue(
                QuickMenu.load(
                                Path.of("no-such-dir", "quick_menu.yml"),
                                new ByteArrayInputStream(bad.getBytes(StandardCharsets.UTF_8)))
                        .isEmpty());
        QuickMenu ok =
                load(
                        """
                        buttons:
                          - {label: "a", command: "a", skin: blue, icon: squid}
                        """);
        assertEquals(150, ok.buttons().getFirst().width());
        assertEquals("blue", ok.buttons().getFirst().skin());
        assertEquals("squid", ok.buttons().getFirst().icon());
    }

    @Test
    void compactRowsFitNarrowScreensWithTheirGaps() throws Exception {
        for (String dir : List.of("content", "island-content")) {
            var menu = QuickMenu.load(Path.of("..", dir, "quick_menu.yml"), null).orElseThrow();
            for (var b : menu.buttons()) {
                assertEquals(QuickMenu.COMPACT_WIDTH, b.width(), b.command());
                assertTrue(menu.columns() * b.width() + 4 * (menu.columns() - 1) <= 320);
            }
        }
        var custom =
                load(
                        """
                        button_width: 100
                        buttons:
                          - {label: "a", command: "a", skin: blue}
                          - {label: "b", command: "b", skin: green, width: 150}
                        """);
        assertEquals(
                List.of(100, 150), custom.buttons().stream().map(QuickMenu.Button::width).toList());
    }

    @Test
    void unknownRoleIsRejected() throws Exception {
        assertTrue(
                QuickMenu.load(
                                Path.of("no-such-dir", "quick_menu.yml"),
                                new ByteArrayInputStream(
                                        """
                                        buttons:
                                          - {label: "a", command: "a", roles: [ocean]}
                                        """
                                                .getBytes(StandardCharsets.UTF_8)))
                        .isEmpty());
    }
}
