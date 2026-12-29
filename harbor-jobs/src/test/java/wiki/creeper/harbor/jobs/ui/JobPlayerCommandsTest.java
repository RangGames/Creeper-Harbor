package wiki.creeper.harbor.jobs.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.jobs.content.JobsContent;
import wiki.creeper.harbor.jobs.content.SkillNode;

class JobPlayerCommandsTest {
    private static Collection<SkillNode> nodes;

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        CoreContent.register(loader);
        JobsContent.TYPES.forEach(loader::register);
        nodes = loader.load(Path.of("../content")).orThrow().all(SkillNode.TYPE).values();
    }

    @Test
    void eachNameSelectsOneNodeEvenWithoutSpaces() {
        assertFalse(nodes.isEmpty());
        for (var node : nodes) {
            var query = node.name().replace(" ", "");
            var found = JobPlayerCommands.matches(nodes, query);
            assertEquals(List.of(node), JobPlayerCommands.exact(found, query));
        }
    }

    @Test
    void partialMatchesAreNotExactAndDuplicateNamesStayAmbiguous() {
        var found = JobPlayerCommands.matches(nodes, "통발");
        assertTrue(found.size() > 1);
        assertTrue(JobPlayerCommands.exact(found, "통발").isEmpty());
        assertTrue(JobPlayerCommands.matches(nodes, ".*").isEmpty());
        var withPrefix = JobPlayerCommands.matches(nodes, "큰손");
        assertTrue(withPrefix.size() > 1);
        var node = JobPlayerCommands.exact(withPrefix, "큰손").getFirst();
        assertEquals("큰손", node.name());
        assertEquals(2, JobPlayerCommands.exact(List.of(node, node), "큰손").size());
    }

    @Test
    void onlyOneExactNameCanLeadToAnInvestmentReview() {
        var matches = JobPlayerCommands.matches(nodes, "큰손");
        var exact = JobPlayerCommands.exact(matches, "큰손").getFirst();
        assertEquals(exact, SkillGuide.single(matches, "큰손", true).orElseThrow());
        assertEquals(exact, SkillGuide.single(List.of(exact), "큰", false).orElseThrow());
        assertTrue(SkillGuide.single(List.of(exact), "큰", true).isEmpty());
        assertTrue(SkillGuide.single(List.of(exact, exact), "큰손", true).isEmpty());
        assertTrue(SkillGuide.single(List.of(exact), " ", true).isEmpty());
        assertTrue(SkillGuide.single(List.of(), "큰손", true).isEmpty());
    }

    @Test
    void everyResultCanBeReachedWithThePageControls() {
        var all = JobPlayerCommands.matches(nodes, "");
        assertTrue(all.size() > 8);
        var visited = new ArrayList<SkillNode>();
        int pages = Math.ceilDiv(all.size(), 8);
        for (int i = 0; i < pages; i++) {
            var page = SkillGuide.page(all, i);
            assertTrue(page.size() <= 8);
            visited.addAll(page);
        }
        assertEquals(all, visited);
        assertEquals(SkillGuide.page(all, 0), SkillGuide.page(all, -1));
        assertEquals(SkillGuide.page(all, pages - 1), SkillGuide.page(all, Integer.MAX_VALUE));
        assertTrue(SkillGuide.page(List.of(), 0).isEmpty());
    }

    @Test
    void techniquesCanOnlyBeOfferedWhileReadyOutsideTheLobby() {
        assertEquals("preview", TechniqueGuide.status(true, 0, 0));
        assertEquals("preview", TechniqueGuide.status(true, 30, 60));
        assertEquals("active", TechniqueGuide.status(false, 10, 60));
        assertEquals("cooling", TechniqueGuide.status(false, 0, 60));
        assertEquals("ready", TechniqueGuide.status(false, 0, 0));
    }
}
