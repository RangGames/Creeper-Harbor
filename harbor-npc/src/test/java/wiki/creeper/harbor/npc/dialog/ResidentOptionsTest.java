package wiki.creeper.harbor.npc.dialog;

import static org.junit.jupiter.api.Assertions.*;

import java.nio.file.Path;
import java.util.List;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.CoreContent;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.npc.content.DialogDef;
import wiki.creeper.harbor.npc.content.NpcContent;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.content.ResidentDef;

class ResidentOptionsTest {
    @Test
    void allResidentsHaveStoriesAndOneGiftOptionWithoutChangingFirstMeetings() {
        ContentLoader loader = new ContentLoader();
        CoreContent.register(loader);
        NpcContent.TYPES.forEach(loader::register);
        loader.addCheck(NpcDef.TYPE, NpcContent.NPC_MESSAGES);
        var content = loader.load(Path.of("../content")).orThrow();
        var messages = content.single(Messages.TYPE);
        // The published snapshot filters owners that reference unreleased species.
        assertEquals(content.all(NpcDef.TYPE).keySet(), content.all(ResidentDef.TYPE).keySet());
        int menus = 0;
        for (ResidentDef resident : content.all(ResidentDef.TYPE).values()) {
            NpcDef npc = content.get(NpcDef.TYPE, resident.id()).orElseThrow();
            var base = content.get(DialogDef.TYPE, npc.dialog()).orElseThrow();
            var updated = ResidentOptions.attach(base);
            assertEquals(updated, ResidentOptions.attach(updated));
            for (var e : base.entries()) {
                var original = base.nodes().get(e.node());
                var now = updated.nodes().get(e.node());
                if (e.node().equals("first_meet")) {
                    assertEquals(original, now);
                    continue;
                }
                assertEquals(original.pages(), now.pages());
                assertEquals(original.options().getFirst(), now.options().getFirst());
                assertEquals(original.options().getLast(), now.options().getLast());
                for (String key : List.of("gift:open", "resident:talk", "resident:book")) {
                    assertEquals(
                            1,
                            now.options().stream()
                                    .flatMap(o -> o.actions().stream())
                                    .filter(r -> r.key().equals(key))
                                    .count(),
                            resident.id() + " " + e.node() + " " + key);
                }
                for (var option : now.options())
                    assertTrue(messages.get(option.label()).isPresent());
                menus++;
            }
        }
        assertTrue(menus >= 14);
        var hansol = content.get(ResidentDef.TYPE, HarborId.parse("npc/hansol")).orElseThrow();
        assertEquals(15, hansol.gifts().get(HarborId.parse("fish/lighthouse_hairtail")));
    }
}
