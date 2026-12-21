package wiki.creeper.harbor.npc.affinity;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.FishId;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.model.Quality;
import wiki.creeper.harbor.common.model.SeasonId;
import wiki.creeper.harbor.core.api.HarborItem;

class GiftPolicyTest {
    private static ContentSnapshot content;

    @BeforeAll
    static void load() {
        ContentLoader loader = new ContentLoader();
        loader.register(ItemDef.TYPE);
        loader.register(FishDef.TYPE);
        content = loader.load(Path.of("..", "content")).orThrow();
    }

    @Test
    void equipmentIsProtectedEvenIfListed() {
        for (String name :
                new String[] {
                    "boat/rowboat",
                    "boat/harbor_trawler",
                    "boat/icebreaker",
                    "boat/ocean_explorer",
                    "boat/repair_kit",
                    "tool/sea_chart",
                    "gear/cold_coat",
                    "rod/apprentice_bamboo",
                    "rod/relic_harbor",
                    "tool/rake",
                    "tool/bugnet",
                    "line/cotton",
                    "reel/brass",
                    "float/feather",
                    "trap/wood"
                }) {
            ItemId id = ItemId.parse("item/" + name);
            assertTrue(content.get(ItemDef.TYPE, id.id()).isPresent(), name);
            assertFalse(
                    GiftPolicy.allows(new HarborItem.Plain(id, 1), content, Set.of(id.id())), name);
        }
    }

    @Test
    void giftsIncludeFoodMaterialsAndOnlyListedBait() {
        for (String name : new String[] {"item/food/grilled_fish", "item/material/herb"}) {
            assertTrue(
                    GiftPolicy.allows(
                            new HarborItem.Plain(ItemId.parse(name), 1), content, Set.of()));
        }
        ItemId worm = ItemId.parse("item/bait/earthworm");
        var bait = new HarborItem.Plain(worm, 1);
        assertFalse(GiftPolicy.allows(bait, content, Set.of()));
        assertTrue(GiftPolicy.allows(bait, content, Set.of(worm.id())));
    }

    @Test
    void onlyKnownFishAreAccepted() {
        assertTrue(GiftPolicy.allows(fish("fish/harbor_mackerel"), content, Set.of()));
        assertFalse(GiftPolicy.allows(fish("fish/unknown_species"), content, Set.of()));
    }

    private static HarborItem.Fish fish(String species) {
        return new HarborItem.Fish(
                FishId.parse(species),
                20,
                Quality.of(5),
                new PlayerRef(UUID.randomUUID(), "angler"),
                new SeasonId(1),
                Instant.EPOCH,
                UUID.randomUUID(),
                1);
    }

    @Test
    void unknownAndBoundItemsFailClosed(@TempDir Path root) throws IOException {
        Files.createDirectories(root.resolve("items"));
        Files.writeString(
                root.resolve("items/test.yml"),
                """
                - {id: item/material/bound, name: Bound, type: material, grade: common, base_item: minecraft:paper, model: 'harbor:test', tradeable: false, season_reset: true}
                """);
        ContentLoader loader = new ContentLoader();
        loader.register(ItemDef.TYPE);
        var snapshot = loader.load(root).orThrow();
        for (String name : new String[] {"item/material/bound", "item/material/unknown"}) {
            ItemId id = ItemId.parse(name);
            assertFalse(GiftPolicy.allows(new HarborItem.Plain(id, 1), snapshot, Set.of(id.id())));
        }
    }
}
