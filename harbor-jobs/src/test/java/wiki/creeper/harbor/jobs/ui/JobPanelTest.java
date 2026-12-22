package wiki.creeper.harbor.jobs.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.model.JobLine;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.jobs.api.JobState;
import wiki.creeper.harbor.jobs.content.JobsBalance;
import wiki.creeper.harbor.jobs.content.JobsContent;
import wiki.creeper.harbor.jobs.content.SkillNode;

class JobPanelTest {
    @Test
    void approvedRectanglesUseTheChestSlotGrid() {
        assertEquals(
                54,
                unique(
                        JobPanel.slots(0, 9, 2),
                        JobPanel.slots(18, 3, 2),
                        JobPanel.slots(21, 3, 2),
                        JobPanel.slots(24, 3, 2),
                        JobPanel.slots(36, 9, 1),
                        JobPanel.slots(45, 3, 1),
                        JobPanel.slots(48, 3, 1),
                        JobPanel.slots(51, 3, 1)));
        assertEquals(
                50,
                unique(
                        JobPanel.slots(0, 4, 1),
                        JobPanel.slots(5, 4, 1),
                        JobPanel.slots(10, 4, 3),
                        JobPanel.slots(14, 4, 3),
                        JobPanel.slots(36, 9, 1),
                        JobPanel.slots(45, 3, 1),
                        JobPanel.slots(48, 3, 1),
                        JobPanel.slots(51, 3, 1)));
        assertEquals(
                53,
                unique(
                        JobPanel.slots(0, 9, 2),
                        JobPanel.slots(18, 9, 3),
                        JobPanel.slots(45, 4, 1),
                        JobPanel.slots(50, 4, 1)));
        assertThrows(IllegalArgumentException.class, () -> JobPanel.slots(8, 2, 1));
        assertThrows(IllegalArgumentException.class, () -> JobPanel.slots(45, 1, 2));
    }

    private static int unique(int[]... slots) {
        return (int) Arrays.stream(slots).flatMapToInt(Arrays::stream).distinct().count();
    }

    @Test
    void allShippedTreesFitAndRespectPromotions() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        JobsContent.TYPES.forEach(loader::register);
        var nodes = loader.load(Path.of("../content")).orThrow().all(SkillNode.TYPE).values();
        assertEquals(1, SkillMenu.branches(nodes, null, 1).size());
        Set<String> seen = new HashSet<>();
        for (var line : JobLine.values()) {
            var second = SkillMenu.branches(nodes, line, 2);
            assertEquals(2, second.size());
            assertEquals(line, second.get(1).sample().line());
            var branches = SkillMenu.branches(nodes, line, 3);
            assertEquals(7, branches.size());
            assertEquals(line, branches.get(1).sample().line());
            assertEquals(SkillNode.Kind.CAPSTONE, branches.get(3).sample().kind());
            for (var branch : branches)
                for (int tier = 1; tier <= 3; tier++) {
                    var row = branch.row(tier);
                    assertTrue(row.size() <= 2);
                    for (var node : row) {
                        assertTrue(JobGlyphs.NODES.contains(node.name()));
                        assertTrue(node.maxRank() <= 5);
                        seen.add(node.name());
                        if (node.kind() != SkillNode.Kind.COMMON
                                && node.kind() != SkillNode.Kind.LINE_SECOND)
                            assertEquals(line, node.line());
                    }
                }
        }
        assertEquals(nodes.size(), seen.size());
    }

    @Test
    void levelCapsAndLargeBalances() {
        for (var tier : JobTier.values()) {
            int cap = tier == JobTier.FIRST ? 30 : tier == JobTier.SECOND ? 60 : 70;
            String name =
                    JobGlyphs.JOBS.get(tier == JobTier.FIRST ? 0 : tier == JobTier.SECOND ? 1 : 5);
            var art =
                    JobArt.overview(
                            new JobState(Optional.empty(), tier, cap, 0, 0, cap),
                            name,
                            5,
                            Long.MAX_VALUE,
                            46,
                            200,
                            1000,
                            cap);
            boolean max = tier == JobTier.THIRD;
            assertEquals(!max, contains(art, JobGlyphs.OVERFLOW.first()));
            assertTrue(contains(art, JobGlyphs.BAR.first() + (max ? 116 : 23)));
            assertFalse(contains(art, JobGlyphs.ADMIN.first()));
        }
    }

    private static boolean contains(JobArt art, int glyph) {
        return art.glyphs().indexOf(glyph) >= 0;
    }

    /** Fixture titles are replayed against the packaged font by jobs-check.cjs. */
    @Test
    void renderFixtures() throws IOException {
        var info =
                JobArt.overview(
                        new JobState(
                                Optional.of(JobLine.EXPLORE), JobTier.SECOND, 42, 2635, 4250, 60),
                        "원양 탐험가",
                        4,
                        20,
                        4,
                        0,
                        4250,
                        60);
        var tree = JobArt.tree("공통 기술", "원양 탐험가", false, 0, 20, 2, 22, 30);
        var names = List.of("캐스팅 숙련", "손맛 감각", "미끼 절약", "빠른 손", "행운의 찌", "바다 읽기");
        for (int i = 0; i < 6; i++) {
            int tier = i / 2 + 1;
            if (i % 2 == 0) tree.tier(tier, tier == 3);
            tree.card(
                    tier, i % 2, names.get(i), i == 0 ? 2 : tier == 3 ? 0 : 1, 4 - tier, tier == 3);
        }
        var admin =
                JobArt.admin(
                        Optional.of(35),
                        List.of(
                                new JobsBalance.CatchUp(5, 10, 0.5),
                                new JobsBalance.CatchUp(9, 10, 1)));
        var newbie =
                JobArt.overview(
                        new JobState(Optional.empty(), JobTier.FIRST, 1, 0, 0, 30),
                        "견습 어부",
                        3,
                        1,
                        0,
                        0,
                        0,
                        30);
        var end =
                JobArt.overview(
                        new JobState(Optional.of(JobLine.COLLECT), JobTier.THIRD, 70, 0, 0, 70),
                        "전설의 강태공",
                        5,
                        135,
                        12,
                        0,
                        0,
                        70);
        var ultimate = JobArt.tree("공통 기술", "궁극기", true, 0, 100, 3, 60, 60);
        ultimate.tier(1, false);
        ultimate.card(1, 0, "미개척 해역 일시 개방", 1, 1, false);
        var path = Path.of("build/job-panels");
        Files.createDirectories(path);
        for (var art : List.of(info, tree, admin, newbie, end, ultimate))
            assertTrue(art.glyphs().length() < 256);
        Files.write(
                path.resolve("titles.txt"),
                List.of(
                        info.glyphs(),
                        tree.glyphs(),
                        admin.glyphs(),
                        newbie.glyphs(),
                        end.glyphs(),
                        ultimate.glyphs()));
    }
}
