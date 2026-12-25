package wiki.creeper.harbor.world;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.RegionDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.common.util.ValidationError;
import wiki.creeper.harbor.common.util.ValidationErrors;
import wiki.creeper.harbor.fishing.content.FishingContent;
import wiki.creeper.harbor.world.api.SeaEventType;
import wiki.creeper.harbor.world.api.ShipFlag;
import wiki.creeper.harbor.world.content.RegionExt;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.content.ShipDef;
import wiki.creeper.harbor.world.content.TreasureTable;
import wiki.creeper.harbor.world.content.WorldContent;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Reads the repository's content/ with the same loader as the server and checks the World files for
 * errors (errors in other modules' files are out of scope).
 */
class WorldContentTest {

    private static final Set<String> OWNED =
            Set.of("world/", "items/world.yml", "rigs/ships.yml", "regions.yml");

    @Test
    void worldContentParses() {
        Path dir = Path.of("..", "content");
        assumeTrue(Files.isDirectory(dir), "content 폴더가 없습니다");
        ContentLoader loader = new ContentLoader();
        CoreContent.register(loader);
        FishingContent.TYPES.forEach(loader::register);
        WorldContent.TYPES.forEach(loader::register);
        Result<ContentSnapshot, ValidationErrors> result = loader.load(dir);
        switch (result) {
            case Result.Err<ContentSnapshot, ValidationErrors>(ValidationErrors errors) -> {
                List<ValidationError> mine =
                        errors.list().stream()
                                .filter(
                                        e -> {
                                            var pos = e.pos();
                                            String file =
                                                    pos == null
                                                            ? ""
                                                            : pos.file().replace('\\', '/');
                                            return OWNED.stream().anyMatch(file::contains);
                                        })
                                .toList();
                assertTrue(mine.isEmpty(), () -> "World 콘텐츠 오류: " + mine);
                assumeTrue(false, "다른 콘텐츠 오류로 건너뜀: " + errors.size() + "건");
            }
            case Result.Ok<ContentSnapshot, ValidationErrors>(ContentSnapshot snapshot) -> {
                assertEquals(7, snapshot.all(RegionDef.TYPE).size());
                for (RegionDef r : snapshot.all(RegionDef.TYPE).values()) {
                    assertTrue(
                            r.trapZone().size() >= 40 && r.trapZone().size() <= 60,
                            () -> "부표 자리 40~60개: " + r.id());
                    for (RegionDef.Point p : r.trapZone()) {
                        assertTrue(
                                r.contains(p.x(), p.z()), () -> "부표 자리가 지역 밖: " + r.id() + " " + p);
                    }
                }
                RegionExt fjord =
                        snapshot.get(RegionExt.TYPE, HarborId.parse("region/frost_fjord"))
                                .orElseThrow();
                assertTrue(fjord.unlock().firstEntryOnly());
                assertTrue(fjord.hasEnv(RegionExt.EnvType.COLD));
                ShipDef explorer =
                        snapshot.get(ShipDef.TYPE, HarborId.parse("ship/ocean_explorer"))
                                .orElseThrow();
                assertEquals(60000, explorer.price());
                assertEquals(50, explorer.requires().level());
                assertEquals(2, explorer.requires().jobTier());
                assertTrue(explorer.has(ShipFlag.STORM));
                SeaEventDef tour =
                        snapshot.get(SeaEventDef.TYPE, HarborId.parse("event/weekly_tournament"))
                                .orElseThrow();
                assertEquals(SeaEventType.TOURNAMENT, tour.type());
                assertTrue(
                        snapshot.single(TreasureTable.TYPE)
                                .tier(
                                        "ghost",
                                        wiki.creeper.harbor.common.id.RegionId.parse(
                                                "region/harbor"))
                                .isPresent());
                WorldIndex index = WorldIndex.build(snapshot);
                assertEquals(7, index.regions().size());
                for (var entry : index.regions()) {
                    assertEquals("harbor_main", entry.def().world());
                    var spawn = entry.ext().spawn();
                    assertEquals(
                            entry.id(),
                            index.at("harbor_main", spawn.x(), spawn.z()).orElseThrow().id());
                }
                for (String key : List.of("lava_lake", "void_sea")) {
                    var entry = index.get(HarborId.parse("region/" + key)).orElseThrow();
                    var pier = entry.ext().dock(RegionExt.DockKind.PIER).orElseThrow().at();
                    assertEquals(
                            entry.id(),
                            index.at("harbor_main", pier.x(), pier.z()).orElseThrow().id());
                    assertEquals(29.0, pier.y());
                    for (var site : entry.ext().treasureSites()) {
                        assertEquals(
                                entry.id(),
                                index.at("harbor_main", site.at().x(), site.at().z())
                                        .orElseThrow()
                                        .id());
                    }
                }
                var messages =
                        snapshot.single(wiki.creeper.harbor.common.content.type.Messages.TYPE);
                for (var event : snapshot.all(SeaEventDef.TYPE).values()) {
                    assertTrue(messages.get("sea_guide." + event.type().key()).isPresent());
                    if (event.type() == SeaEventType.STORM)
                        for (var id : event.regions())
                            assertTrue(
                                    index.get(id).orElseThrow().areas().stream()
                                            .anyMatch(a -> a.area().id().equals(event.area())));
                }
                var coral = index.get(HarborId.parse("region/coral_isles")).orElseThrow();
                assertTrue(coral.inArea("open_sea", 0, 64, 1450));
                assertTrue(!coral.inArea("open_sea", 0, 64, 1399));
                var migration =
                        snapshot.get(SeaEventDef.TYPE, HarborId.parse("event/great_migration"))
                                .orElseThrow();
                var book = new wiki.creeper.harbor.fishing.sea.SeaEventBook();
                var start = java.time.Instant.parse("2026-12-16T10:00:00Z");
                var end = start.plusSeconds(10800);
                var harbor = migration.regions().getFirst();
                var signal =
                        new wiki.creeper.harbor.fishing.api.SeaEventMessage(
                                "migration",
                                wiki.creeper.harbor.fishing.api.SeaEventMessage.State.START,
                                harbor.toString(),
                                end,
                                migration.fishEffects());
                book.apply(signal, start);
                book.apply(signal, start.plusSeconds(120));
                assertEquals(3, book.speciesMult(harbor, start.plusSeconds(120)).size());
                assertEquals(
                        3.0,
                        book.speciesMult(harbor, start.plusSeconds(120))
                                .get("harbor:fish/harbor_mackerel"));
                assertTrue(book.speciesMult(coral.id(), start.plusSeconds(120)).isEmpty());
                assertTrue(book.speciesMult(harbor, end).isEmpty());
                var balance = snapshot.single(wiki.creeper.harbor.common.content.type.Balance.TYPE);
                int routes = 0;
                for (var entry : index.regions()) {
                    for (var site : entry.ext().treasureSites()) {
                        if (balance.integer("world.voyage.gold." + site.id(), 0) <= 0) continue;
                        assertEquals(
                                entry.id(),
                                index.at("harbor_main", site.at().x(), site.at().z())
                                        .orElseThrow()
                                        .id());
                        routes++;
                    }
                }
                assertEquals(6, routes);
                assertEquals(
                        "harbor:region/harbor",
                        index.at("harbor_main", 0, 0).orElseThrow().id().toString());
                assertEquals(
                        "harbor:region/coral_isles",
                        index.at("harbor_main", 0, 2000).orElseThrow().id().toString());
                assertTrue(index.at("harbor_main", 3000, 3000).isEmpty());
                assertEquals(
                        List.of("lighthouse"),
                        index.at("harbor_main", -10, -60).orElseThrow().areasAt(-10, 80, -60));
                // There must be more school candidates than fishing_spots so spots have somewhere
                // to move
                for (WorldIndex.Entry e : index.regions()) {
                    assertTrue(
                            e.ext().spotCandidates().size() > e.def().fishingSpots(),
                            () -> "물고기 떼 후보 부족: " + e.id());
                }
            }
        }
    }
}
