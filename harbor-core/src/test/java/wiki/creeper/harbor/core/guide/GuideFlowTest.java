package wiki.creeper.harbor.core.guide;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import wiki.creeper.harbor.common.content.ContentLoader;
import wiki.creeper.harbor.common.content.ContentSnapshot;
import wiki.creeper.harbor.common.content.type.GuideBook;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.message.MessageManager;

/** Exercise the actual book, translations and dialog callbacks with two independent accounts. */
class GuideFlowTest {
    private static ContentSnapshot snapshot;
    private static MessageManager messages;
    private final UUID first = UUID.randomUUID();
    private final UUID second = UUID.randomUUID();
    private final Map<UUID, Set<String>> saved = new HashMap<>();
    private final List<Component> chat = new ArrayList<>();
    private final List<String> commands = new ArrayList<>();
    private UUID viewer = first;
    private boolean online = true;
    private boolean frozen;
    private boolean current = true;
    private CompletableFuture<Void> write = CompletableFuture.completedFuture(null);
    private String title;
    private List<String> labels;
    private List<Dialogs.Choice> choices;
    private Consumer<Integer> select;
    private Consumer<String> input;
    private Runnable shown;
    private Player player;
    private HarborApi api;
    private GuideService service;
    private GuideMenu menu;

    private static <T> T proxy(Class<T> type, InvocationHandler invocation) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, invocation));
    }

    private static String plain(Component value) {
        return PlainTextComponentSerializer.plainText().serialize(value);
    }

    @BeforeAll
    static void read() {
        var loader = new ContentLoader();
        loader.register(GuideBook.TYPE);
        loader.register(Messages.TYPE);
        snapshot = loader.load(Path.of("../content")).orThrow();
        messages =
                new MessageManager(
                        () -> snapshot.single(Messages.TYPE),
                        TagResolver::empty,
                        LoggerFactory.getLogger("GuideFlowTest"));
    }

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        player =
                proxy(
                        Player.class,
                        (_, method, args) ->
                                switch (method.getName()) {
                                    case "isOnline" -> online;
                                    case "getUniqueId" -> viewer;
                                    case "performCommand" -> commands.add((String) args[0]);
                                    case "sendMessage" -> {
                                        chat.add((Component) args[0]);
                                        yield null;
                                    }
                                    default -> throw new AssertionError(method);
                                });
        var flags =
                proxy(
                        FlagService.class,
                        (_, method, args) -> {
                            Set<String> values =
                                    saved.computeIfAbsent((UUID) args[0], _ -> new HashSet<>());
                            return switch (method.getName()) {
                                case "hasPlayer" -> values.contains(args[1]);
                                case "setPlayer" -> {
                                    assertEquals(FlagService.Scope.PERM, args[1]);
                                    String flag = FlagService.requireName((String) args[2]);
                                    assertTrue(values.add(flag), "duplicate " + flag);
                                    yield write;
                                }
                                case "unsetPlayer" -> {
                                    assertTrue(values.remove(args[1]));
                                    yield write;
                                }
                                default -> throw new AssertionError(method);
                            };
                        });
        var users =
                proxy(
                        PlayerService.class,
                        (_, method, _) -> {
                            if (method.getName().equals("frozen")) return frozen;
                            throw new AssertionError(method);
                        });
        var content =
                proxy(
                        ContentService.class,
                        (_, method, _) -> {
                            if (method.getName().equals("snapshot")) return snapshot;
                            throw new AssertionError(method);
                        });
        var dialogs =
                proxy(
                        Dialogs.class,
                        (self, method, args) ->
                                switch (method.getName()) {
                                    case "afterRegistration" -> self;
                                    case "onShown" -> {
                                        shown = (Runnable) args[0];
                                        yield self;
                                    }
                                    case "reserve" -> (BooleanSupplier) () -> current;
                                    case "choose" -> {
                                        title = plain((Component) args[1]);
                                        choices = (List<Dialogs.Choice>) args[3];
                                        labels =
                                                choices.stream()
                                                        .map(c -> plain(c.label()))
                                                        .toList();
                                        select = (Consumer<Integer>) args[args.length - 1];
                                        yield null;
                                    }
                                    case "input" -> {
                                        input = (Consumer<String>) args[9];
                                        yield null;
                                    }
                                    default -> throw new AssertionError(method);
                                });
        api =
                proxy(
                        HarborApi.class,
                        (_, method, args) ->
                                switch (method.getName()) {
                                    case "players" -> users;
                                    case "content" -> content;
                                    case "messages" -> messages;
                                    case "flags" -> flags;
                                    case "dialogs" -> dialogs;
                                    case "guide" -> {
                                        service.used((Player) args[0], (GuideTopic) args[1]);
                                        yield null;
                                    }
                                    default -> throw new AssertionError(method);
                                });
        service = new GuideService(api, Runnable::run, LoggerFactory.getLogger("GuideFlowTest"));
        menu = new GuideMenu(api, player, Runnable::run);
    }

    private void choose(String label) {
        int index = labels.indexOf(label);
        assertTrue(index >= 0, () -> label + " missing on " + labels);
        select.accept(index);
    }

    @Test
    void firstVisitIsOnlyTwoChatLinesEvenWhileTheWriteIsPending() {
        write = new CompletableFuture<>();
        service.used(player, GuideTopic.AUCTION);
        service.used(player, GuideTopic.AUCTION);
        assertNull(title);
        assertTrue(commands.isEmpty());
        assertEquals(1, chat.size());
        assertEquals(" 경매장을 처음 이용하셨어요!\n여기를 클릭해 경매장 가이드를 확인하세요.", plain(chat.getFirst()));
        var link = chat.getFirst().children().getLast();
        assertEquals(
                ClickEvent.openUrl("https://www.creeper.wiki/contents/auction"), link.clickEvent());
        assertEquals(
                "https://www.creeper.wiki/contents/auction",
                plain((Component) link.hoverEvent().value()));
        write.complete(null);
        service.used(player, GuideTopic.PARTY);
        viewer = second;
        service.used(player, GuideTopic.AUCTION);
        assertEquals(3, chat.size());
        assertEquals(Set.of("guide/seen/auction", "guide/seen/party"), saved.get(first));
        assertEquals(Set.of("guide/seen/auction"), saved.get(second));
    }

    @Test
    void aFailedWriteRetriesSilentlyEvenAfterTheOptimisticFlagRollsBack() {
        write = new CompletableFuture<>();
        service.used(player, GuideTopic.PARTY);
        assertEquals(1, chat.size());
        assertTrue(saved.get(first).remove("guide/seen/party"));
        write.completeExceptionally(new IllegalStateException("storage temporarily unavailable"));
        write = CompletableFuture.completedFuture(null);
        service.used(player, GuideTopic.PARTY);
        assertTrue(saved.get(first).contains("guide/seen/party"));
        assertEquals(1, chat.size());
        assertNull(title);
    }

    @Test
    void noVisitOnTransferOfflineOrSupersededMenu() {
        frozen = true;
        service.used(player, GuideTopic.PARTY);
        frozen = false;
        online = false;
        service.used(player, GuideTopic.PARTY);
        online = true;
        new DialogMenu(api, player)
                .guide(GuideTopic.PARTY)
                .add(Component.text("action"), () -> commands.add("action"))
                .show(Component.text("original"), List.of(), 1);
        assertTrue(chat.isEmpty());
        assertTrue(saved.isEmpty());
        shown.run();
        assertEquals(1, chat.size());
        assertEquals("original", title);
        choose("action");
        assertEquals(List.of("action"), commands);
    }

    @Test
    void everyFirstVisitLinksDirectlyToItsWikiPage() {
        for (GuideTopic topic : GuideTopic.values()) {
            service.used(player, topic);
            var link = chat.getLast().children().getLast();
            assertEquals(
                    ClickEvent.openUrl("https://www.creeper.wiki/contents/" + topic.id()),
                    link.clickEvent());
        }
        assertEquals(GuideTopic.values().length, chat.size());
        assertTrue(commands.isEmpty());
        assertNull(title);
    }

    @Test
    void categoryButtonsOpenWikiWithoutConsumingFirstVisit() {
        menu.open("");
        choose("수집과 기록");
        assertWikiButton("물고기 도감", "collection");
        choose("전체 가이드");
        choose("시장과 제작");
        assertWikiButton("경매장", "auction");
        assertTrue(commands.isEmpty());
        assertTrue(chat.isEmpty());
        assertTrue(saved.isEmpty());
    }

    @Test
    void everyCategoryPageUsesCanonicalWikiUrls() {
        var seen = EnumSet.noneOf(GuideTopic.class);
        for (var section : snapshot.single(GuideBook.TYPE).sections()) {
            menu.open("");
            choose(section.title());
            for (var entry : section.entries()) {
                if (!labels.contains(entry.name())) choose("다음 페이지");
                assertWikiButton(entry.name(), entry.topic().id());
                seen.add(entry.topic());
            }
        }
        assertEquals(EnumSet.allOf(GuideTopic.class), seen);
        assertTrue(saved.isEmpty());
    }

    private void assertWikiButton(String name, String id) {
        var button = choices.get(labels.indexOf(name));
        String url = "https://www.creeper.wiki/contents/" + id;
        assertEquals(ClickEvent.openUrl(url), button.label().clickEvent());
        assertEquals(url, plain(button.tooltip()));
    }

    @Test
    void exactQueriesAndAliasesSendOnlyTheWikiLink() {
        menu.open("물고기 도감");
        menu.open("큰손");
        menu.open("/설정");
        menu.open("auction");
        assertEquals(4, chat.size());
        int i = 0;
        for (String id : List.of("collection", "capstone", "settings", "auction")) {
            var link = chat.get(i++);
            String url = "https://www.creeper.wiki/contents/" + id;
            assertEquals(ClickEvent.openUrl(url), link.clickEvent());
            assertEquals(url, plain((Component) link.hoverEvent().value()));
        }
        assertNull(title);
        assertTrue(commands.isEmpty());
        assertTrue(saved.isEmpty());
    }

    @Test
    void searchResultsUseWikiButtonsAndPreserveNavigation() {
        menu.open("검색 파티 채팅");
        assertWikiButton("파티", "party");
        menu.open("검색");
        input.accept("가");
        choose("다음 페이지");
        assertNotNull(choices.getFirst().label().clickEvent());
        choose("가이드 검색");
        input.accept("<red>없는검색어");
        assertTrue(title.contains("<red>없는검색어"));
        assertEquals(List.of("가이드 검색", "닫기"), labels);
        assertTrue(commands.isEmpty());
    }

    @Test
    void disabledHintsStaySilentAndDoNotCatchUpWhenReenabled() {
        menu.open("설정");
        choose("안내 끄기");
        service.used(player, GuideTopic.FISHING);
        assertTrue(chat.isEmpty());
        choose("안내 켜기");
        service.used(player, GuideTopic.FISHING);
        assertTrue(chat.isEmpty());
        service.used(player, GuideTopic.COLLECTION);
        assertEquals(1, chat.size());
        assertFalse(saved.get(first).contains(GuideService.MUTED));
    }

    @Test
    void slowPreferenceSaveCannotInterruptAnotherScreen() {
        write = new CompletableFuture<>();
        menu.open("설정");
        choose("안내 끄기");
        current = false;
        menu.open("");
        choose("파티와 교류");
        write.complete(null);
        assertTrue(title.startsWith("파티와 교류"));
        assertTrue(chat.isEmpty());
    }
}
