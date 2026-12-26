package wiki.creeper.harbor.core.group;

import io.papermc.paper.connection.PlayerGameConnection;
import io.papermc.paper.event.player.PlayerCustomClickEvent;
import java.time.Duration;
import java.util.*;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * A just-sent link must work before the next Paper callback registration tick. Only the section and
 * opaque reference travel to the client. The target command rechecks permissions, membership and
 * request tokens. Old links from a different server cannot execute locally.
 */
public final class GroupButtons implements Listener {
    private static final String PREFIX = "group/";

    // Only the section is portable. A stale ID can offer a fresh read-only view, never replay
    // membership changes, chat, payments or travel from the previous backend.
    private enum Section {
        PARTY("파티"),
        INVITES("파티 초대목록"),
        BOARD("동행"),
        FLEET("선단"),
        MEMBERS("선단 명단"),
        INBOX("선단 초대장"),
        OUTBOX("선단 보낸초대"),
        REQUESTS("선단 신청"),
        TRIP("선단 원정대");

        final String menu;
        final String prefix;

        Section(String menu) {
            this.menu = menu;
            this.prefix = PREFIX + name().toLowerCase(Locale.ROOT) + "/";
        }

        static Section of(String line) {
            String[] parts = line.split(" ", 3);
            String cmd = parts.length > 1 ? parts[1] : "";
            return switch (parts[0]) {
                case "동행" -> BOARD;
                case "파티" ->
                        switch (cmd) {
                            case "초대취소", "초대목록" -> INVITES;
                            case "모집" -> BOARD;
                            default -> PARTY;
                        };
                case "선단" ->
                        switch (cmd) {
                            case "초대장", "수락", "초대거절" -> INBOX;
                            case "보낸초대", "초대취소" -> OUTBOX;
                            case "승인", "거절", "신청" -> REQUESTS;
                            case "명단", "직책", "추방", "위임" -> MEMBERS;
                            case "원정", "원정대" -> TRIP;
                            default -> FLEET;
                        };
                case "출항", "로비" -> PARTY;
                default -> throw new IllegalArgumentException("Invalid group button");
            };
        }
    }

    static @Nullable String reopen(String key) {
        for (Section s : Section.values())
            if (key.startsWith(s.prefix) && key.length() == s.prefix.length() + 36) return s.menu;
        return null;
    }

    // Expiry and memory bound for clickable actions (proposed values).
    private static final Duration LIFETIME = Duration.ofMinutes(15);
    private static final int LIMIT = 32768;
    private static final LinkedHashMap<String, Button> LINKS = new LinkedHashMap<>();

    private record Button(String line, long expires) {}

    private final HarborApi api;
    private final Tasks tasks;

    public GroupButtons(HarborApi api, Tasks tasks) {
        this.api = api;
        this.tasks = tasks;
    }

    static synchronized String register(String command, long now) {
        String line = command.startsWith("/") ? command.substring(1) : command;
        if (line.chars().anyMatch(Character::isISOControl))
            throw new IllegalArgumentException("Invalid group button");
        Section section = Section.of(line);
        while (!LINKS.isEmpty()
                && (LINKS.size() >= LIMIT || LINKS.firstEntry().getValue().expires() <= now))
            LINKS.pollFirstEntry();
        String id = section.prefix + UUID.randomUUID();
        LINKS.put(id, new Button(line, now + LIFETIME.toMillis()));
        return id;
    }

    static synchronized @Nullable String resolve(String key, long now) {
        Button button = LINKS.get(key);
        if (button == null || button.expires() <= now) return null;
        return button.line();
    }

    public static ClickEvent<?> run(String command) {
        return ClickEvent.custom(Key.key("harbor", register(command, System.currentTimeMillis())));
    }

    @EventHandler
    public void click(PlayerCustomClickEvent event) {
        Key id = event.getIdentifier();
        if (!id.namespace().equals("harbor")
                || !id.value().startsWith(PREFIX)
                || (id.value().length() != PREFIX.length() + 36 && reopen(id.value()) == null)
                || !(event.getCommonConnection() instanceof PlayerGameConnection game)) return;
        var player = game.getPlayer();
        tasks.main()
                .execute(
                        () -> {
                            if (!player.isOnline()) return;
                            var uuid = player.getUniqueId();
                            if (api.players().frozen(uuid)) {
                                api.messages().send(player, "group.moving");
                                return;
                            }
                            String line = resolve(id.value(), System.currentTimeMillis());
                            if (line == null) {
                                String menu = reopen(id.value());
                                if (menu == null) api.messages().send(player, "group.old_button");
                                else
                                    player.sendMessage(
                                            api.messages()
                                                    .get("group.reopen")
                                                    .append(
                                                            api.messages()
                                                                    .get("group.reopen_button")
                                                                    .clickEvent(run(menu))));
                                return;
                            }
                            switch (line) {
                                case "출항" -> {
                                    api.messages().send(player, "group.depart");
                                    api.proxy().requestDepart(uuid);
                                }
                                case "로비" -> {
                                    api.messages().send(player, "group.returning");
                                    var _ =
                                            api.proxy()
                                                    .requestLobby(uuid, "chat")
                                                    .whenCompleteAsync(
                                                            (move, error) -> {
                                                                if (player.isOnline()
                                                                        && (error != null
                                                                                || move == null
                                                                                || !move.ok()))
                                                                    api.messages()
                                                                            .send(
                                                                                    player,
                                                                                    "group.move_failed");
                                                            },
                                                            tasks.main());
                                }
                                default -> player.performCommand(line);
                            }
                        });
    }
}
