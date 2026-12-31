package wiki.creeper.harbor.core.consent;

import io.papermc.paper.connection.PlayerConfigurationConnection;
import io.papermc.paper.dialog.Dialog;
import io.papermc.paper.event.connection.configuration.AsyncPlayerConnectionConfigureEvent;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import io.papermc.paper.registry.data.dialog.ActionButton;
import io.papermc.paper.registry.data.dialog.DialogBase;
import io.papermc.paper.registry.data.dialog.action.DialogAction;
import io.papermc.paper.registry.data.dialog.body.DialogBody;
import io.papermc.paper.registry.data.dialog.type.DialogType;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.TimeUnit;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.core.api.DialogHeader;
import wiki.creeper.harbor.core.consent.ConsentForm.Choice;

/**
 * Runs before pack delivery and world entry on every backend. No JDBC connection is held while
 * reading.
 */
@SuppressWarnings("UnstableApiUsage")
public final class ConsentGate implements Listener {
    public static final long TIMEOUT_SECONDS = 300; // Proposed reading time.
    private static final String FAILURE = "동의 기록을 확인할 수 없습니다. 잠시 후 다시 접속해 주세요.";
    private final Database db;
    private final Logger log;
    private final Map<PlayerConfigurationConnection, Prompt> prompts = new ConcurrentHashMap<>();

    public ConsentGate(Database db, Logger log) {
        this.db = db;
        this.log = log;
    }

    private static boolean current(Connection c, UUID id) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT terms_version, privacy_version, age_confirmed FROM player_consent WHERE uuid = ?")) {
            ps.setString(1, id.toString());
            try (var rows = ps.executeQuery()) {
                return rows.next()
                        && ConsentForm.current(
                                rows.getObject(1, LocalDate.class),
                                rows.getObject(2, LocalDate.class),
                                rows.getBoolean(3));
            }
        }
    }

    private static void save(Connection c, UUID id) throws SQLException {
        try (var ps =
                c.prepareStatement(
                        """
                INSERT INTO player_consent (uuid, terms_version, privacy_version, age_confirmed)
                VALUES (?, ?, ?, TRUE)
                ON DUPLICATE KEY UPDATE terms_version = VALUES(terms_version),
                    privacy_version = VALUES(privacy_version), age_confirmed = TRUE,
                    accepted_at = CURRENT_TIMESTAMP(3)
                """)) {
            ps.setString(1, id.toString());
            ps.setObject(2, ConsentForm.TERMS);
            ps.setObject(3, ConsentForm.PRIVACY);
            ps.executeUpdate();
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void configure(AsyncPlayerConnectionConfigureEvent event) {
        var connection = event.getConnection();
        boolean passed = false;
        String reason = FAILURE;
        try {
            UUID id = connection.getProfile().getId();
            if (id == null) return;
            if (db.tx(c -> current(c, id))) {
                passed = true;
                return;
            }
            var form = new ConsentForm();
            long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(TIMEOUT_SECONDS);
            while (connection.isConnected() && System.nanoTime() < deadline) {
                Prompt prompt = new Prompt();
                prompts.put(connection, prompt);
                connection.getAudience().showDialog(prompt.dialog(form));
                String action;
                do {
                    action = prompt.actions.poll(1, TimeUnit.SECONDS);
                    if (!connection.isConnected()) return;
                    if (System.nanoTime() >= deadline) {
                        reason = "동의 시간이 지났습니다. 다시 접속해 주세요.";
                        return;
                    }
                } while (action == null);
                switch (action) {
                    case "leave" -> {
                        reason = "동의하지 않아 입장을 취소했습니다. 다시 접속하면 안내를 볼 수 있습니다.";
                        return;
                    }
                    case "age" -> form.toggle(Choice.AGE);
                    case "terms" -> form.toggle(Choice.TERMS);
                    case "privacy" -> form.toggle(Choice.PRIVACY);
                    case "accept" -> {
                        if (form.ready()) {
                            db.txVoid(c -> save(c, id));
                            log.info(
                                    "게임 이용 동의 저장 완료 (이용약관 {}, 개인정보처리방침 {})",
                                    ConsentForm.TERMS,
                                    ConsentForm.PRIVACY);
                            connection.getAudience().closeDialog();
                            passed = true;
                            return;
                        }
                    }
                    default -> {}
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (SQLException | RuntimeException e) {
            log.error("접속 동의 처리 실패", e);
        } finally {
            prompts.remove(connection);
            if (!passed && connection.isConnected()) connection.disconnect(Component.text(reason));
        }
    }

    @EventHandler
    public void click(PlayerCustomClickEvent event) {
        if (!(event.getCommonConnection() instanceof PlayerConfigurationConnection connection))
            return;
        Prompt prompt = prompts.get(connection);
        Key key = event.getIdentifier();
        if (prompt != null
                && key.namespace().equals("harbor")
                && key.value().startsWith(prompt.prefix)) {
            prompt.actions.offer(key.value().substring(prompt.prefix.length()));
        }
    }

    // Bind each click to the issuing connection and the exact revision of the displayed form.
    private static final class Prompt {
        private final String prefix = "consent/" + UUID.randomUUID() + "/";
        private final ArrayBlockingQueue<String> actions = new ArrayBlockingQueue<>(1);

        private ActionButton button(Component label, String action) {
            if (action.equals("disabled")) return ActionButton.builder(label).width(250).build();
            return ActionButton.builder(label)
                    .width(250)
                    .action(DialogAction.customClick(Key.key("harbor", prefix + action), null))
                    .build();
        }

        private ActionButton check(boolean selected, String label, String action) {
            return button(
                    Component.text(
                                    selected ? "[✓] " : "[  ] ",
                                    selected ? NamedTextColor.GREEN : NamedTextColor.GRAY)
                            .append(Component.text(label, NamedTextColor.WHITE)),
                    action);
        }

        private static Component link(String title, String path) {
            return Component.text(title, NamedTextColor.AQUA)
                    .decorate(TextDecoration.UNDERLINED)
                    .clickEvent(ClickEvent.openUrl("https://www.creeper.wiki/" + path));
        }

        Dialog dialog(ConsentForm form) {
            var body =
                    List.of(
                            DialogBody.plainMessage(
                                    Component.text("크리퍼 랜드  ◆  첫 접속", NamedTextColor.AQUA)),
                            DialogBody.plainMessage(
                                    link("이용약관 보기 ↗", "terms")
                                            .append(
                                                    Component.text("     ")
                                                            .decoration(
                                                                    TextDecoration.UNDERLINED,
                                                                    false))
                                            .append(link("개인정보처리방침 보기 ↗", "privacy"))),
                            DialogBody.plainMessage(
                                    Component.text(
                                            "계정 확인과 게임 진행 저장을 위해 UUID, 닉네임, 플레이 기록을 사용합니다. 동의한 문서 버전과 시각, 만 14세 이상 확인 여부도 기록합니다.",
                                            NamedTextColor.GRAY),
                                    280),
                            DialogBody.plainMessage(
                                    Component.text(
                                            "동의 기록은 삭제 요청 시, 게임 데이터는 삭제 요청 또는 서비스 종료 시 삭제합니다.",
                                            NamedTextColor.GRAY),
                                    280),
                            DialogBody.plainMessage(
                                    Component.text(
                                            "시행일  이용약관 "
                                                    + ConsentForm.TERMS
                                                    + "  /  처리방침 "
                                                    + ConsentForm.PRIVACY,
                                            NamedTextColor.GRAY),
                                    280),
                            DialogBody.plainMessage(
                                    Component.text(
                                            "동의를 거부할 수 있습니다. 세 항목을 모두 확인해야 입장할 수 있습니다.",
                                            NamedTextColor.YELLOW),
                                    280));
            var buttons =
                    List.of(
                            check(form.checked(Choice.AGE), "만 14세 이상입니다.", "age"),
                            check(form.checked(Choice.TERMS), "이용약관에 동의합니다.", "terms"),
                            check(form.checked(Choice.PRIVACY), "개인정보 수집·이용에 동의합니다.", "privacy"),
                            button(
                                    Component.text(
                                            "동의하고 입장하기",
                                            form.ready()
                                                    ? NamedTextColor.GREEN
                                                    : NamedTextColor.DARK_GRAY),
                                    form.ready() ? "accept" : "disabled"));
            var exit = button(Component.text("나가기"), "leave");
            return Dialog.create(
                    factory ->
                            factory.empty()
                                    .base(
                                            DialogHeader.builder(
                                                            Component.text("크리퍼랜드에 오신 걸 환영합니다!"))
                                                    .canCloseWithEscape(false)
                                                    .pause(false)
                                                    .afterAction(DialogBase.DialogAfterAction.NONE)
                                                    .body(body)
                                                    .build())
                                    .type(DialogType.multiAction(buttons, exit, 1)));
        }
    }
}
