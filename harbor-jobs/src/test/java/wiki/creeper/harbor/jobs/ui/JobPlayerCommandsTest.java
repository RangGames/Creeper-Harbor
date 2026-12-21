package wiki.creeper.harbor.jobs.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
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
}
