package wiki.creeper.harbor.core.chat;

import io.papermc.paper.command.brigadier.Commands;
import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextColor;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.QuickMenu;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.PartyService.Party;
import wiki.creeper.harbor.core.api.QuickMenuButton;
import wiki.creeper.harbor.core.api.event.FleetChatEnabledEvent;
import wiki.creeper.harbor.core.fleet.Fleet;
import wiki.creeper.harbor.core.group.NetworkRoster;
import wiki.creeper.harbor.core.task.Tasks;

/** Session destinations supplement the persistent fleet and Sora channels. */
public final class ChatModes implements Listener {
    public interface Sora {
        boolean active(Player player);

        void toggleOn(Player player);

        void openMenu(Player player);

        void silence(Player player);
    }

    public interface Table {
        int seat(UUID player);

        void send(Player player, int expected, Component message);
    }

    record Choice(String label, @Nullable Party party, @Nullable PlayerRef target, int table) {}

    enum Route {
        DEFAULT,
        BLOCK,
        TABLE,
        PARTY,
        WHISPER,
        SERVER,
        GLOBAL
    }

    static Route route(boolean loading, @Nullable Choice choice) {
        if (loading) return Route.BLOCK;
        if (choice == null) return Route.DEFAULT;
        if (choice.table() != 0) return Route.TABLE;
        if (choice.party() != null) return Route.PARTY;
        if (choice.target() != null) return Route.WHISPER;
        return switch (choice.label()) {
            case "서버" -> Route.SERVER;
            case "전체" -> Route.GLOBAL;
            default -> Route.BLOCK;
        };
    }

    private final Map<UUID, Choice> choices = new ConcurrentHashMap<>();
    private final Map<UUID, Object> requests = new ConcurrentHashMap<>();
    private final HarborApi api;
    private final Tasks tasks;
    private final Fleet fleet;
    private final ChatBridge chat;
    private final NetworkRoster roster;

    public ChatModes(
            HarborApi api, Tasks tasks, Fleet fleet, ChatBridge chat, NetworkRoster roster) {
        this.api = api;
        this.tasks = tasks;
        this.fleet = fleet;
        this.chat = chat;
        this.roster = roster;
    }

    static String canonical(String input) {
        return switch (input) {
            case "일반", "전체" -> "전체";
            case "선단", "길드" -> "길드";
            case "톡", "소라톡" -> "소라톡";
            case "귓", "귓속말" -> "귓속말";
            case "서버", "파티", "마작" -> input;
            default -> "";
        };
    }

    public void register(Commands registrar) {
        var root =
                Commands.literal("채팅")
                        .requires(src -> src.getSender() instanceof Player)
                        .executes(ctx -> show((Player) ctx.getSource().getSender()));
        for (String name :
                List.of("전체", "일반", "서버", "길드", "선단", "파티", "소라톡", "톡", "마작", "귓속말", "귓")) {
            String mode = canonical(name);
            var child =
                    Commands.literal(name)
                            .executes(
                                    ctx -> choose((Player) ctx.getSource().getSender(), mode, ""));
            if (mode.equals("귓속말"))
                child.then(
                        Commands.argument(
                                        "대상",
                                        com.mojang.brigadier.arguments.StringArgumentType.word())
                                .suggests(
                                        (ctx, b) -> {
                                            if (!(ctx.getSource().getSender()
                                                    instanceof Player sender))
                                                return b.buildFuture();
                                            for (var ref : roster.online())
                                                if (!ref.uuid().equals(sender.getUniqueId())
                                                        && ref.name()
                                                                .regionMatches(
                                                                        true,
                                                                        0,
                                                                        b.getRemaining(),
                                                                        0,
                                                                        b.getRemaining().length()))
                                                    b.suggest(ref.name());
                                            return b.buildFuture();
                                        })
                                .executes(
                                        ctx ->
                                                choose(
                                                        (Player) ctx.getSource().getSender(),
                                                        mode,
                                                        ctx.getArgument("대상", String.class))));
            root.then(child);
        }
        registrar.register(root.build(), "채팅 모드 확인 및 변경");
    }

    private int show(Player p) {
        UUID id = p.getUniqueId();
        Choice choice = choices.get(id);
        String current = "전체";
        if (table(id) != 0) current = "마작";
        if (api.service(Sora.class).filter(s -> s.active(p)).isPresent()) current = "소라톡";
        if (choice != null) current = choice.label();
        if (fleet.chatSelected(id)) current = "길드";
        if (requests.containsKey(id) || fleet.chatPending(id)) current = "전환 중";
        DialogMenu menu = new DialogMenu(api, p);
        for (String name : List.of("전체", "서버", "길드", "파티", "소라톡", "귓속말", "마작")) {
            if (name.equals("마작") && table(id) == 0) continue;
            if (name.equals("소라톡") && api.service(Sora.class).isEmpty()) continue;
            menu.add(
                    channelButton(name, current),
                    Component.text(hint(name)),
                    () -> {
                        if (name.equals("귓속말")) recipients(p, 0);
                        else if (name.equals("소라톡")) {
                            if (!p.hasPermission("harbor.social")) warn(p, "소라톡을 사용할 권한이 없어요.");
                            else api.service(Sora.class).ifPresent(sora -> sora.openMenu(p));
                        } else choose(p, name, "");
                    });
        }
        // The client centers an incomplete last row. Keep Close with the grid, not at screen
        // bottom.
        menu.add(channelButton("닫기", current), () -> {});
        menu.show(
                Component.text("채팅 모드"),
                List.of(
                        Component.text("현재 채팅 · " + current, NamedTextColor.AQUA),
                        Component.text("메시지를 보낼 채널을 선택하세요.", NamedTextColor.GRAY)),
                2,
                QuickMenu.COMPACT_WIDTH);
        return 1;
    }

    static Component channelButton(String name, String current) {
        String icon =
                switch (name) {
                    case "전체" -> "map";
                    case "서버" -> "pier";
                    case "길드" -> "fleet";
                    case "파티" -> "party";
                    case "소라톡" -> "nautilus";
                    case "귓속말" -> "mail";
                    case "마작" -> "paper";
                    case "닫기" -> "exit";
                    default -> throw new IllegalArgumentException("Unknown chat button " + name);
                };
        boolean selected = current.equals(name) || current.startsWith(name + " · ");
        boolean close = name.equals("닫기");
        String skin = close ? "slate" : selected ? "green" : "beige";
        // Explicit font preserves the caption ink through the default parchment dialog style.
        Component text = Component.text(name).font(Key.key("minecraft:default"));
        if (close) text = text.color(TextColor.color(0x343140));
        return QuickMenuButton.render(text, QuickMenu.COMPACT_WIDTH, skin, icon);
    }

    private static String hint(String name) {
        return switch (name) {
            case "전체" -> "모든 서버의 플레이어에게 보냅니다.";
            case "서버" -> "지금 접속한 서버에만 보냅니다.";
            case "길드" -> "같은 선단의 길드원에게만 보냅니다.";
            case "파티" -> "현재 파티원에게만 보냅니다.";
            case "소라톡" -> "대화방을 선택합니다.";
            case "귓속말" -> "접속 중인 상대 한 명을 선택합니다.";
            default -> "같은 마작 탁자에 앉은 사람에게만 보냅니다.";
        };
    }

    private void recipients(Player p, int requested) {
        var list =
                roster.online().stream()
                        .filter(ref -> !ref.uuid().equals(p.getUniqueId()))
                        .sorted(
                                java.util.Comparator.comparing(
                                        PlayerRef::name, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        int pages = Math.max(1, Math.ceilDiv(list.size(), 7));
        int page = Math.clamp(requested, 0, pages - 1);
        DialogMenu menu = new DialogMenu(api, p);
        for (var ref : list.subList(page * 7, Math.min(list.size(), page * 7 + 7))) {
            menu.add(
                    Component.text(ref.name()),
                    () -> {
                        if (roster.byName(ref.name())
                                .filter(r -> r.uuid().equals(ref.uuid()))
                                .isPresent()) choose(p, "귓속말", ref.name());
                        else warn(p, "상대가 접속을 종료했어요. 다른 상대를 선택해 주세요.");
                    });
        }
        if (page > 0) menu.add(Component.text("이전"), () -> recipients(p, page - 1));
        if (page + 1 < pages) menu.add(Component.text("다음"), () -> recipients(p, page + 1));
        menu.add(Component.text("돌아가기"), () -> show(p));
        menu.show(
                Component.text("귓속말 상대 선택"),
                List.of(
                        Component.text(
                                list.isEmpty()
                                        ? "접속 중인 다른 플레이어가 없어요."
                                        : "접속 중 · " + (page + 1) + "/" + pages)),
                1);
    }

    private int table(UUID id) {
        return api.service(Table.class).map(t -> t.seat(id)).orElse(0);
    }

    private static int warn(Player p, String message) {
        p.sendMessage(Component.text(message, NamedTextColor.YELLOW));
        return 0;
    }

    private int choose(Player p, String mode, String name) {
        UUID id = p.getUniqueId();
        if (api.players().frozen(id) || fleet.chatPending(id))
            return warn(p, "전환 중이에요. 잠시 후 다시 시도해 주세요.");
        if ((mode.equals("길드") || mode.equals("소라톡")) && !p.hasPermission("harbor.social"))
            return warn(p, "이 채팅을 사용할 권한이 없어요.");
        Party party = null;
        PlayerRef target = null;
        int seat = 0;
        switch (mode) {
            case "길드" -> {
                requests.remove(id);
                return fleet.enableChat(p);
            }
            case "소라톡" -> {
                var sora = api.service(Sora.class).orElse(null);
                if (sora == null) return warn(p, "이 서버에서는 소라톡을 사용할 수 없어요.");
                sora.toggleOn(p);
                return 1;
            }
            case "파티" -> {
                if (!p.hasPermission("harbor.party")) return warn(p, "파티 채팅을 사용할 권한이 없어요.");
                party = api.parties().flatMap(service -> service.partyOf(id)).orElse(null);
                if (party == null) return warn(p, "파티에 먼저 가입해 주세요.");
            }
            case "귓속말" -> {
                if (name.isEmpty()) {
                    recipients(p, 0);
                    return 1;
                }
                target = roster.byName(name).orElse(null);
                if (target == null || target.uuid().equals(id))
                    return warn(p, "접속 중인 다른 플레이어를 선택해 주세요.");
            }
            case "마작" -> {
                seat = table(id);
                if (seat == 0) return warn(p, "마작 탁자에 앉은 뒤 사용할 수 있어요.");
            }
            case "서버", "전체" -> {}
            default -> {
                return show(p);
            }
        }
        Choice next =
                new Choice(
                        target == null ? mode : mode + " · " + target.name(), party, target, seat);
        requests.remove(id);
        fleet.releaseChat(
                p,
                () -> {
                    choices.put(id, next);
                    api.service(Sora.class).ifPresent(s -> s.silence(p));
                    p.sendMessage(Component.text("채팅 모드 · " + next.label(), NamedTextColor.AQUA));
                });
        return 1;
    }

    public Object beginTalk(Player p) {
        Object ticket = new Object();
        UUID id = p.getUniqueId();
        requests.put(id, ticket);
        var _ =
                tasks.later(
                        200,
                        () -> {
                            if (requests.remove(id, ticket) && p.isOnline())
                                warn(p, "소라톡 연결 시간이 초과됐어요. /채팅으로 현재 모드를 확인해 주세요.");
                        });
        return ticket;
    }

    public boolean waiting(Player p, Object ticket) {
        return p.isOnline() && ticket.equals(requests.get(p.getUniqueId()));
    }

    public void cancelTalk(Player p) {
        requests.remove(p.getUniqueId());
    }

    public void publicLine(Player player, String body) {
        tasks.main()
                .execute(
                        () -> {
                            if (player.isOnline() && !body.isBlank())
                                chat.broadcast(player, body, false);
                        });
    }

    public void enterTalk(Player p, Object ticket, Runnable open) {
        UUID id = p.getUniqueId();
        if (!waiting(p, ticket) || api.players().frozen(id)) return;
        if (fleet.chatPending(id)) {
            requests.remove(id, ticket);
            warn(p, "길드 채팅 전환을 마친 뒤 다시 시도해 주세요.");
            return;
        }
        fleet.releaseChat(
                p,
                () -> {
                    if (!waiting(p, ticket)) return;
                    open.run();
                    choices.remove(id);
                    requests.remove(id, ticket);
                });
    }

    @EventHandler
    public void onFleet(FleetChatEnabledEvent event) {
        clear(event.getPlayer().getUniqueId());
    }

    @EventHandler
    public void quit(PlayerQuitEvent event) {
        clear(event.getPlayer().getUniqueId());
    }

    private void clear(UUID id) {
        requests.remove(id);
        choices.remove(id);
    }

    // Registered after the ! and @ one-shot handlers and the fleet's pending/private guard.
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void intercept(AsyncChatEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        boolean loading = requests.containsKey(id);
        Choice choice = choices.get(id);
        Route route = route(loading, choice);
        if (route == Route.DEFAULT) return;
        event.setCancelled(true);
        Component message = event.message();
        tasks.main()
                .execute(
                        () -> {
                            if (!p.isOnline()) return;
                            if (route == Route.BLOCK || choice == null) {
                                warn(p, "소라톡 연결 중이라 보내지 않았어요. 연결 후 다시 입력해 주세요.");
                                return;
                            }
                            String body =
                                    PlainTextComponentSerializer.plainText().serialize(message);
                            if (choice.table() != 0) {
                                var service = api.service(Table.class).orElse(null);
                                if (service == null || service.seat(id) != choice.table())
                                    warn(p, "탁자가 바뀌어 보내지 않았어요. /채팅으로 다시 선택해 주세요.");
                                else service.send(p, choice.table(), message);
                            } else if (choice.party() != null) chat.party(p, body, choice.party());
                            else if (choice.target() != null)
                                chat.whisper(p, body, choice.target().uuid());
                            else chat.broadcast(p, body, route == Route.SERVER);
                        });
    }
}
