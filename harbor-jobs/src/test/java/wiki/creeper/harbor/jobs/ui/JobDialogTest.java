package wiki.creeper.harbor.jobs.ui;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.message.MessageManager;

class JobDialogTest {
    private final UUID id = UUID.randomUUID();
    private final List<String> commands = new ArrayList<>();
    private boolean frozen;
    private List<String> labels;
    private Consumer<Integer> click;
    private Consumer<String> input;
    private Runnable cancel;
    private Player player;
    private HarborApi api;
    private static MessageManager messages;

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    @Test
    void firstLevelGuideKeepsTheIconAndFreeComparisonAction() {
        var guide = messages.get("jobs.level_up.guide");
        var plain = PlainTextComponentSerializer.plainText();
        assertTrue(plain.serialize(guide).contains("\ue355 물비늘은 스킬을 배우고 강화하는 포인트예요!"));
        boolean link = false;
        for (var part :
                guide.iterable(net.kyori.adventure.text.ComponentIteratorType.DEPTH_FIRST)) {
            if (part.clickEvent() != null && plain.serialize(part).contains("[스킬 살펴보기]"))
                link = true;
        }
        assertTrue(link);
        assertEquals(
                "Lv.1 → Lv.4 물비늘 +3",
                plain.serialize(
                        messages.get(
                                        "jobs.level_up.range",
                                        JobDialog.value("before", 1),
                                        JobDialog.value("level", 4))
                                .appendSpace()
                                .append(
                                        messages.get(
                                                "jobs.level_up.subtitle",
                                                JobDialog.value("amount", 3)))));
    }

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        loader.register(Messages.TYPE);
        var data = loader.load(Path.of("../content")).orThrow().single(Messages.TYPE);
        assertTrue(
                data.get("jobs.level_up.guide")
                        .orElseThrow()
                        .contains("<click:run_command:'/스킬 비교'>"));
        messages =
                new MessageManager(
                        () -> data, TagResolver::empty, LoggerFactory.getLogger("JobDialogTest"));
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        player =
                proxy(
                        Player.class,
                        (_, m, a) ->
                                switch (m.getName()) {
                                    case "isOnline" -> true;
                                    case "getUniqueId" -> id;
                                    case "performCommand" -> commands.add((String) a[0]);
                                    default -> throw new AssertionError(m);
                                });
        var dialogs =
                proxy(
                        Dialogs.class,
                        (self, m, a) -> {
                            switch (m.getName()) {
                                case "afterRegistration", "onShown" -> {
                                    return self;
                                }
                                case "choose" -> {
                                    labels =
                                            ((List<Dialogs.Choice>) a[3])
                                                    .stream().map(c -> plain(c.label())).toList();
                                    click = (Consumer<Integer>) a[a.length - 1];
                                }
                                case "input" -> {
                                    labels =
                                            List.of(
                                                    plain((Component) a[7]),
                                                    plain((Component) a[8]));
                                    input = (Consumer<String>) a[9];
                                    cancel = (Runnable) a[10];
                                }
                                default -> throw new AssertionError(m);
                            }
                            return null;
                        });
        var players =
                proxy(
                        PlayerService.class,
                        (_, m, _) -> {
                            if (m.getName().equals("frozen")) return frozen;
                            throw new AssertionError(m);
                        });
        api =
                proxy(
                        HarborApi.class,
                        (_, m, _) ->
                                switch (m.getName()) {
                                    case "dialogs" -> dialogs;
                                    case "players" -> players;
                                    case "messages" -> messages;
                                    default -> throw new AssertionError(m);
                                });
    }

    @Test
    void helpOffersReadOnlyLocationsAndNeverActivatesOrPurchases() {
        var guide = new JobPlayerCommands(api, null, null, null);
        for (var entry :
                Map.of(
                                "기술과 숙련",
                                "기술",
                                "공통 스킬 비교",
                                "스킬 비교",
                                "스킬 검색",
                                "스킬 검색",
                                "보유 스킬",
                                "스킬 보유",
                                "궁극기 확인",
                                "궁극기 확인")
                        .entrySet()) {
            guide.help(player);
            assertTrue(labels.contains(entry.getKey()));
            click.accept(labels.indexOf(entry.getKey()));
            assertEquals(entry.getValue(), commands.getLast());
        }
        assertEquals(5, commands.size());
        frozen = true;
        click.accept(0);
        assertEquals(5, commands.size());
    }

    @Test
    void invalidInputAndCancelCannotDispatchACommand() {
        var guide = new SkillGuide(api, null, null);
        guide.prompt(player, true, "", () -> commands.add("돌아감"));
        assertEquals(List.of("스킬 검색", "돌아가기"), labels);
        input.accept("가나다\n/스킬 투자");
        input.accept("   ");
        input.accept("가".repeat(49));
        assertTrue(commands.isEmpty());
        cancel.run();
        assertEquals(List.of("돌아감"), commands);
    }
}
