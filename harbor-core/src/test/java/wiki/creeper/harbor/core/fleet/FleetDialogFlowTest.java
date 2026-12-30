package wiki.creeper.harbor.core.fleet;

import static org.junit.jupiter.api.Assertions.*;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.yaml.snakeyaml.Yaml;
import wiki.creeper.harbor.common.content.type.Messages;
import wiki.creeper.harbor.core.api.*;
import wiki.creeper.harbor.core.message.MessageManager;

/** Render the real Korean dialog tree and follow navigation without a Bukkit server or chat. */
class FleetDialogFlowTest {
    private final UUID viewer = UUID.randomUUID();
    private final List<String> commands = new ArrayList<>();
    private boolean frozen;
    private boolean permitted = true;
    private String title;
    private List<String> body;
    private List<String> labels;
    private Consumer<Integer> select;
    private Consumer<Boolean> confirm;
    private Player player;
    private HarborApi api;

    private static <T> T proxy(Class<T> type, InvocationHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }

    private static String plain(Component text) {
        return PlainTextComponentSerializer.plainText().serialize(text);
    }

    @BeforeAll
    static void readLabels() throws Exception {
        Map<String, Object> data =
                new Yaml().load(Files.readString(Path.of("../content/messages_ko.yml")));
        Map<String, String> labels = new HashMap<>();
        ((Map<?, ?>) data.get("fleet")).forEach((k, v) -> labels.put("fleet." + k, v.toString()));
        messages =
                new MessageManager(
                        () -> Messages.of(labels),
                        TagResolver::empty,
                        LoggerFactory.getLogger("FleetDialogFlowTest"));
    }

    private static MessageManager messages;

    @BeforeEach
    @SuppressWarnings("unchecked")
    void setup() {
        player =
                proxy(
                        Player.class,
                        (_, method, args) ->
                                switch (method.getName()) {
                                    case "isOnline" -> true;
                                    case "getUniqueId" -> viewer;
                                    case "hasPermission" ->
                                            permitted && "harbor.social".equals(args[0]);
                                    case "performCommand" -> commands.add((String) args[0]);
                                    default -> throw new AssertionError(method);
                                });
        var players =
                proxy(
                        PlayerService.class,
                        (_, method, _) -> {
                            if (method.getName().equals("frozen")) return frozen;
                            throw new AssertionError(method);
                        });
        var dialogs =
                proxy(
                        Dialogs.class,
                        (self, method, args) -> {
                            if (method.getName().equals("afterRegistration")
                                    || method.getName().equals("onShown")) return self;
                            title = plain((Component) args[1]);
                            body =
                                    ((List<Component>) args[2])
                                            .stream().map(FleetDialogFlowTest::plain).toList();
                            switch (method.getName()) {
                                case "choose" -> {
                                    labels =
                                            ((List<Dialogs.Choice>) args[3])
                                                    .stream().map(c -> plain(c.label())).toList();
                                    select = (Consumer<Integer>) args[args.length - 1];
                                }
                                case "confirm" -> {
                                    labels =
                                            List.of(
                                                    plain((Component) args[3]),
                                                    plain((Component) args[4]));
                                    confirm = (Consumer<Boolean>) args[5];
                                }
                                default -> throw new AssertionError(method);
                            }
                            return null;
                        });
        api =
                proxy(
                        HarborApi.class,
                        (_, method, _) ->
                                switch (method.getName()) {
                                    case "players" -> players;
                                    case "dialogs" -> dialogs;
                                    case "messages" -> messages;
                                    default -> throw new AssertionError(method);
                                });
        Harbor.install(api);
    }

    @AfterEach
    void reset() {
        Harbor.install(null);
    }

    @Test
    void aDayLongInvitationUsesHoursAndShortRequestsKeepMinutes() {
        assertEquals("약 24시간 남음", plain(FleetScreen.duration(86_400_000)));
        assertEquals("약 1시간 1분 남음", plain(FleetScreen.duration(3_600_001)));
        assertEquals("약 1분 남음", plain(FleetScreen.duration(1)));
        assertFalse(plain(FleetScreen.duration(0)).contains("남음"));
    }

    private void inbox(long expiry) {
        var action =
                new FleetStore.Action(
                        viewer,
                        "초대장",
                        "2",
                        "",
                        null,
                        10,
                        System.currentTimeMillis(),
                        new FleetStore.Params(250, 24, 40, 5, 20, 20));
        var view =
                FleetViews.View.choices(
                        null,
                        List.of(
                                new FleetRequests.Request(
                                        "물결", UUID.randomUUID(), viewer, expiry, "SeaBreeze")));
        new FleetScreen(api, null, null, null).display(player, action, view);
    }

    @Test
    void invitationNamesTheFleetAndCaptainAndReturnsToItsOwnPage() {
        inbox(System.currentTimeMillis() + 600000L);
        assertTrue(title.contains("초대장"));
        assertTrue(labels.contains("이전 페이지"));
        select.accept(labels.indexOf("물결"));
        assertTrue(body.stream().anyMatch(t -> t.contains("물결")));
        assertTrue(body.stream().anyMatch(t -> t.contains("SeaBreeze")));
        assertEquals(List.of("수락", "거절", "목록으로", "선단으로"), labels);
        assertTrue(commands.isEmpty());
        select.accept(labels.indexOf("목록으로"));
        assertEquals(List.of("선단 초대장 2"), commands);
    }

    @Test
    void expiredInvitationOffersOnlySafeNavigation() {
        inbox(1L);
        select.accept(labels.indexOf("물결"));
        assertEquals(List.of("목록으로", "선단으로"), labels);
        assertTrue(commands.isEmpty());
        select.accept(labels.indexOf("선단으로"));
        assertEquals(List.of("선단"), commands);
    }

    @Test
    void permissionAndTransferStateAreCheckedAgainOnClick() {
        inbox(System.currentTimeMillis() + 60000L);
        int refresh = labels.indexOf("새로 고침");
        assertTrue(refresh >= 0);
        frozen = true;
        select.accept(refresh);
        frozen = false;
        permitted = false;
        select.accept(refresh);
        assertTrue(commands.isEmpty());
    }

    @Test
    void creationShowsTheExactCostAndDoesNotPayOnCancel() {
        new FleetForms(api, player, null).found("물결", 20000);
        assertTrue(body.stream().anyMatch(t -> t.contains("물결")));
        assertTrue(body.stream().anyMatch(t -> t.contains("20,000골드")));
        assertTrue(commands.isEmpty());
        confirm.accept(false);
        assertEquals(List.of("선단 생성"), commands);
    }

    @Test
    void shopPricesMatchTheChargeAndCancelReturnsToTheShop() {
        FleetRewards.show(api, player, "증표", List.of(), null, null);
        assertTrue(labels.contains("깃발 · 30 주화"));
        assertTrue(labels.contains("액자 · 20 주화"));
        assertTrue(labels.contains("야광 미끼 10개 · 50 증표"));
        assertTrue(labels.contains("부두 가로등 · Lv.7"));
        select.accept(labels.indexOf("미끼 · 5 주화"));
        assertEquals(List.of("미끼 · " + FleetRewards.coins("미끼") + " 주화"), body);
        assertTrue(commands.isEmpty());
        confirm.accept(false);
        assertEquals(List.of("선단 상점"), commands);
    }

    @Test
    void typedFleetNameStillRequiresAnExplicitDecisionOnTheCurrentPolicy() {
        var action =
                new FleetStore.Action(
                        viewer,
                        "가입 검토",
                        "물결",
                        "",
                        null,
                        10,
                        System.currentTimeMillis(),
                        new FleetStore.Params(250, 24, 40, 5, 20, 20));
        for (String policy : List.of("자유", "승인", "초대")) {
            var view =
                    FleetViews.View.choices(
                            null,
                            List.of(
                                    new FleetViews.Listing(
                                            UUID.randomUUID(),
                                            "물결",
                                            policy,
                                            true,
                                            false,
                                            "소개",
                                            0)));
            new FleetScreen(api, null, null, null).display(player, action, view);
            assertEquals(policy.equals("자유"), labels.contains("바로 가입"));
            assertEquals(policy.equals("승인"), labels.contains("가입 신청"));
            assertEquals(policy.equals("초대"), labels.contains("받은 초대"));
            assertTrue(commands.isEmpty());
        }
    }

    @Test
    void editorTextIsDarkEvenWhenTheTranslationHighlightsSave() {
        for (int i = 0; i < 8; i++) {
            Component tool = FleetBadge.toolLabel(i);
            assertEquals(
                    i == 6 ? 0x0A4536 : 0x402A1D, Objects.requireNonNull(tool.color()).value());
            assertTrue(tool.children().isEmpty());
            assertFalse(plain(tool).isBlank());
        }
        assertEquals("저장", plain(FleetBadge.toolLabel(6)));
    }

    @Test
    void helpNavigationDoesNotDirectlyAcceptAnOffer() {
        FleetText.help(player, "");
        select.accept(labels.indexOf("시작"));
        select.accept(labels.indexOf("수락 선단명"));
        assertEquals(List.of("선단 초대장"), commands);
    }
}
