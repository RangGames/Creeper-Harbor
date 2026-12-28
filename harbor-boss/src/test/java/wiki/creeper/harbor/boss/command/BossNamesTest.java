package wiki.creeper.harbor.boss.command;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import com.mojang.brigadier.suggestion.SuggestionsBuilder;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.boss.api.BossService;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.api.WorldBossService;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.common.id.HarborId;

class BossNamesTest {
    @Test
    void allVisibleBossNamesCanBeEnteredAndSuggested() throws Exception {
        var loader = new ContentLoader();
        loader.register(BossDef.TYPE);
        loader.register(Messages.TYPE);
        var data = loader.load(Path.of("..", "content")).orThrow();
        var bosses = data.all(BossDef.TYPE);
        assertFalse(bosses.isEmpty());
        var builder = new SuggestionsBuilder("", 0);
        bosses.forEach(
                (id, def) -> {
                    String name = EntryNames.plain(def.name());
                    assertTrue(EntryNames.matches(name, id, def.name()), name);
                    assertTrue(EntryNames.matches(name.replace(" ", ""), id, def.name()), name);
                    assertTrue(EntryNames.matches(id.name(), id, def.name()));
                    assertTrue(EntryNames.matches(id.toString(), id, def.name()));
                    assertEquals(name, EntryNames.recordName(name + " 전체"));
                    EntryNames.suggest(builder, id, def.name(), false);
                });
        var list = builder.build().getList();
        assertEquals(bosses.size(), list.size());
        list.forEach(
                x -> assertTrue(x.getText().matches(".*[가-힣].*") && !x.getText().contains("_")));
        var messages = data.single(Messages.TYPE);
        for (var state : EncounterState.values()) {
            assertTrue(messages.get("boss.admin.state." + state.key()).isPresent(), state.name());
        }
        for (var result : BossService.StartResult.values()) {
            assertTrue(
                    messages.get("boss.start." + result.name().toLowerCase(Locale.ROOT))
                            .isPresent(),
                    result.name());
        }
        for (var result : WorldBossService.StartResult.values()) {
            assertTrue(messages.get(BossLabels.worldResultKey(result)).isPresent(), result.name());
        }
        String help = messages.get("boss.cmd.usage").orElseThrow();
        assertTrue(help.contains("/보스 정보 그놈"));
        assertTrue(help.contains("/보스 기록 그놈 전체"));
        assertFalse(help.contains("swamp_catfish"));
        assertTrue(messages.get("boss.cmd.unknown_leader").isPresent());
    }

    @Test
    void aliasAndAllTimeSuffixStayScoped() {
        var id = HarborId.parse("boss/swamp_catfish");
        String title = "<dark_green>늪지의 주인 '그놈'";
        for (String input :
                List.of("그놈", "늪지의 주인 그놈", "늪지의주인‘그놈’", "boss/swamp_catfish", "swamp_catfish")) {
            assertTrue(EntryNames.matches(EntryNames.recordName(input + "  전체  "), id, title));
        }
        assertFalse(EntryNames.matches("그놈", HarborId.parse("boss/other"), "다른 보스"));
        assertFalse(EntryNames.matches("<red>그놈", id, title));
        assertEquals("그놈전체", EntryNames.recordName("그놈전체"));
        var b = new SuggestionsBuilder("그놈 전", 0);
        EntryNames.suggest(b, id, title, true);
        assertEquals("늪지의 주인 '그놈' 전체", b.build().getList().getFirst().getText());
    }
}
