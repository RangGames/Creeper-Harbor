package wiki.creeper.harbor.season.command;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.message.MessageManager;
import wiki.creeper.harbor.season.SeasonContentView;
import wiki.creeper.harbor.season.api.*;
import wiki.creeper.harbor.season.content.RankingBoardDef;
import wiki.creeper.harbor.season.ranking.SeasonLeague.Standing;

class SeasonDialogsTest {
    private static MessageManager messages;
    private final UUID id = UUID.randomUUID();
    private final List<String> commands = new ArrayList<>();
    private boolean allowed = true;
    private boolean frozen;
    private List<String> rows;
    private List<String> labels;
    private Consumer<Integer> click;
    private Player player;
    private SeasonDialogs reports;

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private static String plain(Component c) {
        return PlainTextComponentSerializer.plainText().serialize(c);
    }

    @BeforeAll
    static void load() {
        var loader = new ContentLoader();
        loader.register(Messages.TYPE);
        var data = loader.load(Path.of("../content")).orThrow().single(Messages.TYPE);
        messages =
                new MessageManager(
                        () -> data,
                        TagResolver::empty,
                        LoggerFactory.getLogger("SeasonDialogsTest"));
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
                                    case "hasPermission" -> allowed && "harbor.season".equals(a[0]);
                                    case "performCommand" -> commands.add((String) a[0]);
                                    default -> throw new AssertionError(m);
                                });
        var dialogs =
                proxy(
                        Dialogs.class,
                        (self, m, a) -> {
                            if (m.getName().equals("afterRegistration")
                                    || m.getName().equals("onShown")) return self;
                            if (!m.getName().equals("choose")) throw new AssertionError(m);
                            rows =
                                    ((List<Component>) a[2])
                                            .stream().map(SeasonDialogsTest::plain).toList();
                            labels =
                                    ((List<Dialogs.Choice>) a[3])
                                            .stream().map(c -> plain(c.label())).toList();
                            click = (Consumer<Integer>) a[a.length - 1];
                            return null;
                        });
        var players =
                proxy(
                        PlayerService.class,
                        (_, m, _) -> {
                            if (m.getName().equals("frozen")) return frozen;
                            throw new AssertionError(m);
                        });
        var api =
                proxy(
                        HarborApi.class,
                        (_, m, _) ->
                                switch (m.getName()) {
                                    case "dialogs" -> dialogs;
                                    case "players" -> players;
                                    case "messages" -> messages;
                                    default -> throw new AssertionError(m);
                                });
        var clock =
                proxy(
                        SeasonClock.class,
                        (_, m, _) ->
                                switch (m.getName()) {
                                    case "state" -> SeasonPhase.ACTIVE;
                                    case "displayName" -> "파도";
                                    case "week" -> 3;
                                    case "weeks" -> 12;
                                    default -> throw new AssertionError(m);
                                });
        reports = new SeasonDialogs(api, new SeasonContentView(api), clock);
    }

    @Test
    void seasonsShowTheCorrectWindow() {
        assertEquals("planned", SeasonDialogs.phase(SeasonPhase.ACTIVE, 0, 12));
        assertEquals("planned", SeasonDialogs.phase(SeasonPhase.PLANNED, 1, 12));
        assertEquals("running", SeasonDialogs.phase(SeasonPhase.ACTIVE, 12, 12));
        assertEquals("closed", SeasonDialogs.phase(SeasonPhase.ACTIVE, 13, 12));
        assertEquals("closed", SeasonDialogs.phase(SeasonPhase.ARCHIVED, 11, 12));
        assertEquals("settling", SeasonDialogs.phase(SeasonPhase.TRANSITIONING, 13, 12));
    }

    @Test
    void standingsAndRulesUseTheActualThresholds() {
        reports.league(player, new Standing(0, 0, 0, 0, 0));
        assertTrue(rows.getFirst().contains("순위 없음"));
        assertTrue(rows.get(1).contains("실버 승급까지 150점"));
        reports.league(player, new Standing(7, 349, 5, 5, 25));
        assertTrue(rows.getFirst().contains("전체 7위"));
        assertTrue(rows.get(1).contains("골드 승급까지 1점"));
        reports.league(player, new Standing(4, 350, 6, 6, 50));
        assertTrue(rows.get(1).contains("최고 등급"));
        click.accept(labels.indexOf("승급과 보상"));
        assertTrue(rows.getFirst().contains("4~10위 50점"));
        assertTrue(rows.get(1).isBlank());
        assertTrue(rows.get(2).contains("골드 350점"));
        click.accept(labels.indexOf("낚시 리그"));
        assertEquals(List.of("리그"), commands);
    }

    @Test
    void commandsAreBoundToTheDisplayedBoardAndPermissions() {
        var board =
                new RankingBoardDef(
                        "league",
                        "리그",
                        "season_league",
                        null,
                        List.of(League.ALL, League.GOLD),
                        100,
                        1,
                        null);
        reports.chooseLeague(player, board);
        assertEquals(List.of("전체 리그", "골드 리그", "항구 랭킹"), labels);
        allowed = false;
        click.accept(0);
        allowed = true;
        frozen = true;
        click.accept(1);
        frozen = false;
        assertTrue(commands.isEmpty());
        click.accept(1);
        assertEquals(List.of("랭킹 league gold"), commands);
    }

    @Test
    void consoleStillReceivesAReadableReport() {
        List<String> lines = new ArrayList<>();
        var sender =
                proxy(
                        CommandSender.class,
                        (_, m, a) -> {
                            if (!m.getName().equals("sendMessage")) throw new AssertionError(m);
                            lines.add(plain((Component) a[0]));
                            return null;
                        });
        reports.league(sender, null);
        assertTrue(lines.getFirst().contains("파도"));
        assertTrue(lines.stream().anyMatch(row -> row.contains("영구 칭호")));
        assertTrue(commands.isEmpty());
    }
}
