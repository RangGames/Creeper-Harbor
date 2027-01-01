package wiki.creeper.harbor.core.api.mail;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.task.Tasks;

final class PostOffice {
    private final MailManager mail;
    private final Tasks tasks;
    private final Logger log;
    private final HarborApi api;
    private final MailMenu gifts;
    private final LetterMenu inbox;
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("uuuu.MM.dd HH:mm");

    static String date(HarborApi api, Instant time) {
        return DATE.format(time.atZone(api.time().zone()));
    }

    PostOffice(MailManager mail, Tasks tasks, Logger log) {
        this.mail = mail;
        this.tasks = tasks;
        this.log = log;
        api = mail.api();
        gifts = new MailMenu(mail);
        inbox = new LetterMenu(this, api);
    }

    private static Player user(CommandContext<CommandSourceStack> ctx) {
        return (Player) ctx.getSource().getSender();
    }

    boolean friendMailEnabled() {
        return FriendPost.dailyLimit(api.content().snapshot().single(Balance.TYPE)) > 0;
    }

    boolean canWrite(Player p) {
        return p.isOnline()
                && p.hasPermission("harbor.economy.mail")
                && !api.players().frozen(p.getUniqueId())
                && friendMailEnabled();
    }

    void write(Player p, @Nullable String target, boolean archive, int page) {
        if (canWrite(p)) new FriendLetterDialog(this, api, p, archive, page).open(target);
    }

    void contacts(Player p, Consumer<FriendPost.Contacts> show) {
        if (!canWrite(p)) return;
        var current = api.dialogs().reserve(p);
        UUID owner = p.getUniqueId();
        var day = api.time().gameDay();
        finish(
                p,
                api.database().async(db -> FriendPost.contacts(db, owner, day)),
                contacts -> {
                    if (current.getAsBoolean() && canWrite(p)) show.accept(contacts);
                });
    }

    void receive(Player p, boolean enabled, Consumer<Component> result) {
        if (!canWrite(p)) return;
        UUID owner = p.getUniqueId();
        finish(
                p,
                api.database().asyncVoid(db -> FriendPost.accept(db, owner, enabled)),
                _ ->
                        result.accept(
                                api.messages()
                                        .get(
                                                enabled
                                                        ? "harbor_trade.allow"
                                                        : "harbor_trade.deny")));
    }

    void register(Commands commands) {
        var root =
                Commands.literal("우편함")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender()
                                                        .hasPermission("harbor.economy.mail"))
                        .executes(
                                c -> {
                                    open(user(c));
                                    return 1;
                                })
                        .then(
                                Commands.literal("편지")
                                        .executes(
                                                c -> {
                                                    letters(user(c), false, 0);
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("보관함")
                                        .executes(
                                                c -> {
                                                    letters(user(c), true, 0);
                                                    return 1;
                                                }))
                        .then(
                                Commands.literal("읽기")
                                        .then(
                                                Commands.literal("all")
                                                        .executes(
                                                                c -> {
                                                                    mark(user(c), 0);
                                                                    return 1;
                                                                }))
                                        .then(
                                                Commands.argument("id", LongArgumentType.longArg(1))
                                                        .executes(
                                                                c -> {
                                                                    mark(
                                                                            user(c),
                                                                            LongArgumentType
                                                                                    .getLong(
                                                                                            c,
                                                                                            "id"));
                                                                    return 1;
                                                                })));
        var recipient =
                Commands.argument("친구", StringArgumentType.word())
                        .executes(
                                c -> {
                                    write(user(c), StringArgumentType.getString(c, "친구"), false, 0);
                                    return 1;
                                })
                        .then(
                                Commands.argument("편지", StringArgumentType.greedyString())
                                        .executes(
                                                c -> {
                                                    Player p = user(c);
                                                    greet(
                                                            p,
                                                            StringArgumentType.getString(c, "친구"),
                                                            StringArgumentType.getString(c, "편지"),
                                                            null,
                                                            (_, message) -> p.sendMessage(message));
                                                    return 1;
                                                }));
        root.then(
                Commands.literal("안부")
                        .requires(s -> friendMailEnabled())
                        .executes(
                                c -> {
                                    write(user(c), null, false, 0);
                                    return 1;
                                })
                        .then(recipient));
        for (boolean enabled : List.of(true, false)) {
            root.then(
                    Commands.literal(enabled ? "안부허용" : "안부거절")
                            .requires(s -> friendMailEnabled())
                            .executes(
                                    c -> {
                                        Player p = user(c);
                                        receive(p, enabled, p::sendMessage);
                                        return 1;
                                    }));
        }
        commands.register(root.build(), "우편함", List.of("메일함"));
    }

    LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        var role = api.infra().role();
        var root =
                Commands.literal("post")
                        .requires(
                                src ->
                                        src.getSender() instanceof Player
                                                && src.getSender()
                                                        .hasPermission("harbor.economy.mail")
                                                && src.getSender()
                                                        .hasPermission("harbor.admin.mail")
                                                && role
                                                        != wiki.creeper.harbor.common.config
                                                                .ServerRole.INSTANCE);
        root.then(sendCommand("전송"));
        if (role == wiki.creeper.harbor.common.config.ServerRole.MAIN) {
            root.then(sendCommand("지급"));
            root.then(sendCommand("골드"));
        }
        return root;
    }

    private LiteralArgumentBuilder<CommandSourceStack> sendCommand(String action) {
        var text =
                Commands.argument("내용", StringArgumentType.greedyString())
                        .executes(
                                c -> {
                                    send(
                                            user(c),
                                            StringArgumentType.getString(c, "대상"),
                                            action,
                                            action.equals("전송")
                                                    ? 0
                                                    : IntegerArgumentType.getInteger(c, "일수"),
                                            action.equals("골드")
                                                    ? LongArgumentType.getLong(c, "금액")
                                                    : 0,
                                            StringArgumentType.getString(c, "내용"));
                                    return 1;
                                });
        var target = Commands.argument("대상", StringArgumentType.word());
        if (action.equals("전송")) target.then(text);
        else {
            var days = Commands.argument("일수", IntegerArgumentType.integer(0, 3650)).then(text);
            if (action.equals("골드"))
                target.then(Commands.argument("금액", LongArgumentType.longArg(1)).then(days));
            else target.then(days);
        }
        return Commands.literal(action)
                .requires(
                        s ->
                                s.getSender().hasPermission("harbor.admin")
                                        && s.getSender().hasPermission("harbor.admin.mail"))
                .then(target);
    }

    private <T> void finish(Player p, CompletableFuture<T> future, Consumer<T> done) {
        var _ =
                future.thenAcceptAsync(
                                result -> {
                                    if (p.isOnline()) done.accept(result);
                                },
                                tasks.main())
                        .exceptionallyAsync(
                                error -> {
                                    log.warn("우편 처리 실패", error);
                                    if (p.isOnline()) api.messages().send(p, "economy.mail.error");
                                    return null;
                                },
                                tasks.main());
    }

    void greet(
            Player p,
            String target,
            String input,
            @Nullable UUID expected,
            BiConsumer<Boolean, Component> result) {
        if (!canWrite(p)) return;
        String body = LetterText.normalize(input);
        var balance = api.content().snapshot().single(Balance.TYPE);
        int limit = FriendPost.dailyLimit(balance);
        int length = FriendPost.maxLength(balance);
        if (!FriendPost.valid(body, length)) {
            result.accept(
                    false,
                    api.messages()
                            .get(
                                    "harbor_trade.invalid",
                                    Placeholder.unparsed("n", Integer.toString(length))));
            return;
        }
        UUID sender = p.getUniqueId();
        String name = p.getName();
        var date = api.time().gameDay();
        int season = api.infra().season().value();
        finish(
                p,
                api.database()
                        .async(
                                db ->
                                        FriendPost.deliver(
                                                db, sender, name, target, body, season, date, limit,
                                                expected))
                        .thenApply(
                                found -> {
                                    found.ifPresent(mail::notifyArrived);
                                    return found.isPresent();
                                }),
                ok ->
                        result.accept(
                                ok,
                                api.messages()
                                        .get(
                                                ok ? "economy.mail.sent" : "harbor_trade.denied",
                                                Placeholder.unparsed("name", target),
                                                Placeholder.unparsed(
                                                        "n", Integer.toString(limit)))));
    }

    private void send(Player p, String target, String action, int days, long gold, String input) {
        String body = LetterText.normalize(input);
        if (!LetterText.valid(body)) {
            api.messages().send(p, "economy.mail.invalid");
            return;
        }
        var held = p.getInventory().getItemInMainHand();
        if (action.equals("지급") && held.getType().isAir()) {
            api.messages().send(p, "economy.mail.no_item");
            return;
        }
        byte @Nullable [] data = action.equals("지급") ? held.serializeAsBytes() : null;
        String kind = data != null ? "item" : gold > 0 ? "gold" : "letter";
        String sender = p.getName();
        int season = api.infra().season().value();
        var result =
                api.database()
                        .async(
                                c -> {
                                    UUID owner;
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT uuid FROM players WHERE name=? ORDER BY last_join DESC LIMIT 1")) {
                                        ps.setString(1, target);
                                        try (var rs = ps.executeQuery()) {
                                            if (!rs.next()) return Optional.<UUID>empty();
                                            owner = UUID.fromString(rs.getString(1));
                                        }
                                    }
                                    LetterStore.deliver(
                                            c, owner, season, kind, data, gold, sender, body, days);
                                    return Optional.of(owner);
                                })
                        .thenApply(
                                found -> {
                                    found.ifPresent(
                                            owner -> {
                                                log.info(
                                                        "운영 우편 발송 {} -> {} ({} {}G, {}일)",
                                                        sender,
                                                        owner,
                                                        kind,
                                                        gold,
                                                        days);
                                                mail.notifyArrived(owner);
                                                if (!kind.equals("letter"))
                                                    MailLog.received(
                                                            owner, kind, data, gold, "admin", null,
                                                            false);
                                            });
                                    return found.isPresent();
                                });
        finish(
                p,
                result,
                ok ->
                        api.messages()
                                .send(
                                        p,
                                        ok ? "economy.mail.sent" : "economy.mail.unknown",
                                        Placeholder.unparsed("name", target)));
    }

    private CompletableFuture<Long> unread(UUID owner) {
        return api.database()
                .async(
                        c -> {
                            try (var ps =
                                    c.prepareStatement(
                                            "SELECT COUNT(*) FROM mailbox WHERE uuid=? AND letter_body IS NOT NULL AND read_at IS NULL")) {
                                ps.setString(1, owner.toString());
                                try (var rs = ps.executeQuery()) {
                                    rs.next();
                                    return rs.getLong(1);
                                }
                            }
                        });
    }

    void remind(Player p) {
        UUID owner = p.getUniqueId();
        finish(
                p,
                unread(owner)
                        .thenCombine(mail.unclaimed(owner), (letters, items) -> letters + items),
                count -> {
                    if (count > 0) api.messages().send(p, "economy.mail.waiting");
                });
    }

    static MailManager.Mail read(ResultSet rs) throws SQLException {
        byte[] data = rs.getBytes(3);
        long holdMillis = rs.getLong(8);
        Instant hold = rs.wasNull() ? null : Instant.ofEpochMilli(holdMillis);
        long expiryMillis = rs.getLong(9);
        Instant expires = rs.wasNull() ? null : Instant.ofEpochMilli(expiryMillis);
        return new MailManager.Mail(
                rs.getLong(1),
                rs.getString(2),
                data == null ? null : Base64.getEncoder().encodeToString(data),
                rs.getLong(4),
                rs.getString(5),
                Instant.ofEpochMilli(rs.getLong(6)),
                "HELD".equals(rs.getString(7)),
                hold,
                expires,
                rs.getString(10),
                rs.getString(11));
    }

    void open(Player p) {
        var current = api.dialogs().reserve(p);
        UUID owner = p.getUniqueId();
        finish(
                p,
                load(owner).thenCombine(unread(owner), Bundle::new),
                b -> {
                    if (current.getAsBoolean()) gifts.show(p, b.gifts(), b.unread(), 0);
                });
    }

    record Bundle(List<MailManager.Mail> gifts, long unread) {}

    CompletableFuture<List<MailManager.Mail>> load(UUID owner) {
        return api.database()
                .async(
                        c -> {
                            List<MailManager.Mail> rows = new ArrayList<>();
                            try (var ps =
                                    c.prepareStatement(
                                            MailManager.SELECT
                                                    + " WHERE uuid=? AND state IN ('UNCLAIMED','HELD')"
                                                    + LetterStore.LIVE
                                                    + " ORDER BY id LIMIT 270")) {
                                ps.setString(1, owner.toString());
                                try (var rs = ps.executeQuery()) {
                                    while (rs.next()) rows.add(read(rs));
                                }
                            }
                            return rows;
                        })
                .thenApplyAsync(rows -> rows, tasks.main());
    }

    record Letter(
            long id,
            String sender,
            String body,
            String source,
            Instant date,
            String kind,
            String state,
            @Nullable Instant expires) {}

    void letters(Player p, boolean archive, int page) {
        var current = api.dialogs().reserve(p);
        UUID owner = p.getUniqueId();
        finish(
                p,
                api.database()
                        .async(
                                c -> {
                                    List<Letter> rows = new ArrayList<>();
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT id,letter_sender,letter_body,created_at,kind,state,expires_at,source FROM mailbox WHERE uuid=? AND letter_body IS NOT NULL AND read_at IS "
                                                            + (archive ? "NOT NULL" : "NULL")
                                                            + " ORDER BY id DESC LIMIT 29 OFFSET ?")) {
                                        ps.setString(1, owner.toString());
                                        ps.setInt(2, page * 28);
                                        try (var rs = ps.executeQuery()) {
                                            while (rs.next()) {
                                                var expires = rs.getTimestamp(7);
                                                rows.add(
                                                        new Letter(
                                                                rs.getLong(1),
                                                                rs.getString(2),
                                                                rs.getString(3),
                                                                rs.getString(8),
                                                                rs.getTimestamp(4).toInstant(),
                                                                rs.getString(5),
                                                                rs.getString(6),
                                                                expires == null
                                                                        ? null
                                                                        : expires.toInstant()));
                                            }
                                        }
                                    }
                                    return rows;
                                }),
                rows -> {
                    if (current.getAsBoolean()) inbox.show(p, rows, archive, page);
                });
    }

    void mark(Player p, long id) {
        var current = api.dialogs().reserve(p);
        UUID owner = p.getUniqueId();
        finish(
                p,
                api.database().async(c -> LetterStore.markRead(c, owner, id)),
                count -> {
                    api.messages()
                            .send(
                                    p,
                                    "economy.mail.marked",
                                    Placeholder.unparsed("count", count.toString()));
                    if (current.getAsBoolean()) letters(p, false, 0);
                });
    }
}
