package wiki.creeper.harbor.boss.dungeon;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.nio.file.Path;
import java.util.List;
import org.bukkit.Location;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.command.EntryNames;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.content.type.QuickMenu;
import wiki.creeper.harbor.common.id.HarborId;

class DungeonGuideTest {
    @Test
    void visibleNamesAndLegacyIdsResolveToTheSameDungeon() {
        HarborId id = HarborId.parse("dungeon/" + DungeonGuide.PALACE);
        String label = "<aqua>가라앉은 왕궁";
        for (String input :
                List.of(
                        "가라앉은 왕궁",
                        "가라앉은왕궁",
                        "가라앉은   왕궁",
                        "sunken_palace",
                        "dungeon/sunken_palace",
                        "harbor:dungeon/sunken_palace")) {
            assertTrue(EntryNames.matches(input, id, label), input);
        }
        assertFalse(EntryNames.matches("<red>가라앉은 왕궁", id, label));
        assertFalse(EntryNames.matches("boss/sunken_palace", id, label));
        assertFalse(EntryNames.matches("", id, label));
        assertTrue(
                EntryNames.matches(
                        "군주의 분노", HarborId.parse("boss/trench_lord_raid"), "<dark_aqua>군주의 분노"));
    }

    @Test
    void distantMarkersStayNearThePlayerAndPointAtTheTarget() {
        Location start = new Location(null, 0, 29, 0);
        Location far = new Location(null, -300, 29, 400);
        Location marker = DungeonGuide.marker(start, far);
        assertEquals(-19.2, marker.getX(), 1e-6);
        assertEquals(25.6, marker.getZ(), 1e-6);
        assertEquals(0, start.getX(), 1e-6);
        assertEquals(-300, far.getX(), 1e-6);
        Location near = new Location(null, 1, 29, 1);
        assertEquals(near, DungeonGuide.marker(start, near));
    }

    @Test
    void mainOnlyMenuRowAndGuideButtonsMatchShippedMessages() throws Exception {
        Path content = Path.of("..", "content");
        var menu = QuickMenu.load(content.resolve("quick_menu.yml"), null).orElseThrow();
        List<String> expected = List.of("던전", "동행", "보스수첩");
        var main = menu.forRole("main").buttons();
        int row = main.size() - 6;
        assertEquals(0, row % menu.columns());
        assertEquals(
                expected,
                main.subList(row, row + 3).stream().map(QuickMenu.Button::command).toList());
        assertEquals("로비", main.get(row + 3).command());
        assertEquals(main.size(), main.stream().map(QuickMenu.Button::icon).distinct().count());
        for (String role : List.of("lobby", "instance")) {
            assertTrue(
                    menu.forRole(role).buttons().stream()
                            .noneMatch(b -> expected.contains(b.command())));
        }
        var loader = new ContentLoader();
        loader.register(Messages.TYPE);
        var messages = loader.load(content).orThrow().single(Messages.TYPE);
        assertEquals(List.of("palace", "route", "raid", "crew"), DungeonGuide.BUTTONS);
        for (String key :
                List.of(
                        "title",
                        "yes",
                        "no",
                        "raid",
                        "dungeon",
                        "timeout",
                        "expired",
                        "cancelled",
                        "declined",
                        "progress",
                        "arch")) {
            assertTrue(messages.get("embark." + key).isPresent(), key);
        }
        for (String key : DungeonGuide.BUTTONS) {
            assertTrue(messages.get("dungeon.guide." + key).isPresent(), key);
            assertTrue(messages.get("dungeon.guide." + key + "_tip").isPresent(), key);
        }
        for (String key : List.of("gear", "equipment", "raid_requirements")) {
            assertTrue(messages.get("dungeon.guide." + key).orElseThrow().contains("낚싯대"), key);
        }
        for (String key :
                List.of("boss.instance.away", "dungeon.enter.away", "boss.reward.unavailable")) {
            assertTrue(messages.get(key).isPresent(), key);
        }
    }
}
