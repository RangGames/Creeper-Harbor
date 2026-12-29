package wiki.creeper.harbor.world.housing;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.*;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ParseContext;
import wiki.creeper.harbor.common.content.type.QuickMenu;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.common.yaml.YamlNode;
import wiki.creeper.harbor.world.api.PlotInfo;
import wiki.creeper.harbor.world.api.VisitPolicy;
import wiki.creeper.harbor.world.content.DecorDef;

class DockMaterialsTest {
    @Test
    void catalogueCoversTheGeneratedTerrainAndExcludesDisplayBlocks() {
        var errors = new ValidationErrors();
        var entries =
                YamlNode.read(
                                Path.of("../content/world/housing_decor.yml"),
                                "housing_decor.yml",
                                errors)
                        .orElseThrow()
                        .asList();
        Set<String> stock = new HashSet<>();
        for (var row : entries) {
            var d = DecorDef.TYPE.parser().parse(row, new ParseContext());
            var key = d.id().name();
            if (d.kind() != DecorDef.Kind.BLOCK || d.material() == null) {
                assertFalse(DockMaterials.matches(d, "barrier"));
                continue;
            }
            assertTrue(DockMaterials.matches(d, key), key);
            assertFalse(DockMaterials.matches(d, "air"));
            assertTrue(stock.add(key), key);
            assertTrue(d.amount() > 0 && d.amount() <= 64 && d.price() > 0);
        }
        assertTrue(errors.isEmpty(), errors::format);
        assertTrue(stock.size() >= 200);
        for (String name :
                List.of(
                        "jungle_log",
                        "cherry_log",
                        "spruce_log",
                        "stripped_spruce_log",
                        "spruce_planks",
                        "spruce_slab",
                        "dark_oak_slab",
                        "dark_oak_planks",
                        "crafting_table",
                        "barrel",
                        "lantern",
                        "snow",
                        "calcite",
                        "sand",
                        "sandstone",
                        "grass_block",
                        "dirt",
                        "stone",
                        "cyan_wool",
                        "white_wool",
                        "red_wool",
                        "black_wool",
                        "tube_coral_block",
                        "brain_coral_block",
                        "fire_coral_block",
                        "horn_coral_block")) assertTrue(stock.contains(name), name);
        for (String name : List.of("air", "bedrock", "water", "barrier", "command_block"))
            assertFalse(stock.contains(name));
    }

    @Test
    void onlyOwnersAndCrewCanRecover() {
        var owner = UUID.randomUUID();
        var visitor = UUID.randomUUID();
        var builder = UUID.randomUUID();
        var plot =
                new PlotInfo(
                        1,
                        owner,
                        "owner",
                        0,
                        0,
                        32,
                        "palm",
                        VisitPolicy.PUBLIC,
                        0,
                        "world",
                        -16,
                        -16,
                        15,
                        15,
                        0,
                        65,
                        0,
                        0,
                        Set.of(visitor, builder),
                        Set.of(builder));
        assertTrue(plot.canBuild(owner));
        assertTrue(plot.canBuild(builder));
        assertFalse(plot.canBuild(visitor));
        assertFalse(plot.canBuild(UUID.randomUUID()));
        assertEquals(builder, plot.recoveryOwner(builder));
    }

    @Test
    void dockActionsKeepTheDepartureSkinWithoutChangingPlay() throws java.io.IOException {
        var menu =
                QuickMenu.load(Path.of("../island-content/quick_menu.yml"), null)
                        .orElseThrow()
                        .forRole("main");
        assertEquals(3, menu.columns());
        assertEquals(
                List.of(
                        "파티",
                        "선단",
                        "도움말",
                        "부두",
                        "부두 상점",
                        "부두 도구",
                        "부두 방문",
                        "항구수첩 친구와교류",
                        "부두 나가기",
                        "로비",
                        "설정"),
                menu.buttons().stream().map(QuickMenu.Button::command).toList());
        assertEquals(11, menu.buttons().stream().map(QuickMenu.Button::icon).distinct().count());
        var common = QuickMenu.load(Path.of("../content/quick_menu.yml"), null).orElseThrow();
        var depart =
                common.forRole("lobby").buttons().stream()
                        .filter(b -> b.command().equals("출항"))
                        .findFirst()
                        .orElseThrow();
        var leave =
                menu.buttons().stream()
                        .filter(b -> b.command().equals("부두 나가기"))
                        .findFirst()
                        .orElseThrow();
        assertEquals(depart.skin(), leave.skin());
        assertEquals(depart.icon(), leave.icon());
        assertEquals(depart.width(), leave.width());
        assertTrue(
                common.forRole("main").buttons().stream()
                        .noneMatch(b -> b.command().equals("부두 도구")));
    }

    @Test
    void eachModeTakesTheSameTimeAcrossHardnesses() {
        for (var mode : DockTool.Mode.values()) {
            int expected =
                    switch (mode) {
                        case PRECISE -> 8;
                        case FAST -> 4;
                        case INSTANT -> 1;
                    };
            for (float hardness : new float[] {0.1f, 0.3f, 0.5f, 1.5f, 2f, 3f, 5f, 50f}) {
                double progress = mode.speed(hardness) / hardness / 30;
                assertEquals(expected, (int) Math.ceil(1 / progress));
            }
        }
    }

    @Test
    void fractionalIngredientsSurviveCraftAndPlacement() {
        var id = HarborId.parse("decor/jungle_planks");
        for (double share : List.of(.25, .5, 1.5, 2.0)) {
            var amounts = Map.of(id, share);
            assertEquals(amounts, DecorCrafting.parse(DecorCrafting.format(amounts)));
        }
    }
}
