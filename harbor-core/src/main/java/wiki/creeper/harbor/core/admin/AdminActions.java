package wiki.creeper.harbor.core.admin;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.context.CommandContext;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.tree.*;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.argument.resolvers.selector.PlayerSelectorArgumentResolver;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.*;
import java.util.regex.Pattern;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.ledger.LedgerWriter;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.session.*;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.OfflineAdmin;
import wiki.creeper.harbor.core.currency.SeasonBalanceStore;
import wiki.creeper.harbor.core.task.Tasks;

/** Only already-parsed, authorized Harbor player leaves may enter the durable mailbox. */
public final class AdminActions {
    public record Receipt(String actor, String origin, String text) {}

    private static final Channel<Receipt> RECEIPTS =
            new Channel<>("harbor:admin:receipt", Receipt.class);
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final SessionLocks locks;
    private final LedgerWriter ledger;
    private final int season;
    private final String server;
    private final Set<String> routes = new HashSet<>();
    private final Set<UUID> busy = new HashSet<>();
    private boolean polling;
    private final Map<String, CompletableFuture<?>> submissions = new HashMap<>();
    private long nextPollWarning;
    private @Nullable AdminDelivery replay;
    private boolean accepted;

    public AdminActions(HarborApi api, Tasks tasks, Logger log, SeasonBalanceStore balances) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        locks = new SessionLocks(api.redis());
        ledger = new LedgerWriter(Map.of(Currency.MULBINEUL, balances));
        season = api.infra().season().value();
        server = api.infra().serverId();
        api.bus().subscribe(RECEIPTS, e -> tasks.main().execute(() -> receive(e.payload())));
        var _ = tasks.timer(30, 20, this::poll);
    }

    public LiteralCommandNode<CommandSourceStack> wrap(
            LiteralCommandNode<CommandSourceStack> root) {
        routes.clear();
        return (LiteralCommandNode<CommandSourceStack>) copy(root, "");
    }

    private CommandNode<CommandSourceStack> copy(
            CommandNode<CommandSourceStack> node, String parent) {
        String key =
                node instanceof LiteralCommandNode<?> ? node.getName() : "<" + node.getName() + ">";
        String route = parent.isEmpty() ? key : parent + " " + key;
        var builder = node.createBuilder();
        var command = node.getCommand();
        if (command != null) {
            routes.add(route);
            builder.executes(ctx -> execute(ctx, route, command));
        }
        for (var child : node.getChildren()) builder.then(copy(child, route));
        return builder.build();
    }

    private int execute(
            CommandContext<CommandSourceStack> ctx,
            String route,
            Command<CommandSourceStack> command)
            throws CommandSyntaxException {
        var delivery = replay;
        if (delivery != null) {
            if (!delivery.route().equals(route) || accepted) return 0;
            var p = Bukkit.getPlayer(delivery.target());
            if (p == null || !ready(p.getUniqueId())) return 0;
            var value = ctx.getArgument(argument(route), Object.class);
            if (value instanceof PlayerSelectorArgumentResolver selector) {
                var targets = selector.resolve(ctx.getSource());
                if (targets.size() != 1
                        || !targets.getFirst().getUniqueId().equals(delivery.target())) return 0;
            } else if (!p.getName().equals(value)) return 0;
            accepted = command.run(ctx) > 0;
            return accepted ? 1 : 0;
        }
        String key = argument(route);
        if (!route.contains("<" + key + ">") || route.startsWith("harbor admin currency "))
            return command.run(ctx);
        Object value = ctx.getArgument(key, Object.class);
        if (!(value instanceof PlayerSelectorArgumentResolver) && !key.equals("player"))
            return command.run(ctx);
        var nodes = ctx.getNodes();
        var target =
                nodes.stream()
                        .filter(n -> n.getNode().getName().equals(key))
                        .findFirst()
                        .orElseThrow()
                        .getRange();
        String raw = target.get(ctx.getInput());
        if (!NAME.matcher(raw).matches() || Bukkit.getPlayerExact(raw) != null)
            return command.run(ctx);
        var admin =
                nodes.stream()
                        .filter(n -> n.getNode().getName().equals("admin"))
                        .findFirst()
                        .orElseThrow()
                        .getRange();
        String input = ctx.getInput();
        if (input.indexOf((char) 31) >= 0) return 0;
        String template =
                input.substring(admin.getEnd(), target.getStart()).stripLeading()
                        + (char) 31
                        + input.substring(target.getEnd());
        var sender = ctx.getSource().getSender();
        if (template.length() > 2048 || template.indexOf('\n') >= 0 || template.indexOf('\r') >= 0)
            return 0;
        String actor =
                sender instanceof Player player ? player.getUniqueId().toString() : "CONSOLE";
        // Keep Brigadier argument boundaries, including quoted species names.
        var words =
                nodes.stream()
                        .filter(n -> n.getRange().getStart() >= admin.getEnd())
                        .map(n -> n.getRange().get(ctx.getInput()))
                        .toArray(String[]::new);
        var edit = offline(words);
        String account = raw.toLowerCase(Locale.ROOT);
        var previous = submissions.getOrDefault(account, CompletableFuture.completedFuture(null));
        var future =
                previous.handle((ignored, failure) -> 0)
                        .thenCompose(
                                ignored ->
                                        api.database()
                                                .async(
                                                        c ->
                                                                Optional.ofNullable(
                                                                        AdminDelivery.find(
                                                                                c, raw))))
                        .thenApplyAsync(
                                ref ->
                                        ref.map(p -> submit(p, actor, route, template, edit))
                                                .orElse("등록된 닉네임을 하나로 확인할 수 없습니다."),
                                tasks.virtual())
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (error != null)
                                        log.error("Admin target lookup or edit failed", error);
                                    sender.sendMessage(
                                            error == null
                                                    ? result
                                                    : "관리 작업을 확인하지 못했습니다. 기록을 확인해 주세요.");
                                },
                                tasks.main());
        submissions.put(account, future);
        var _ =
                future.whenCompleteAsync(
                        (r, e) -> submissions.remove(account, future), tasks.main());
        return 1;
    }

    private static String argument(String route) {
        return route.equals("harbor admin shop pass exp <player> <amount>") ? "player" : "target";
    }

    private OfflineAdmin.@Nullable Edit offline(String[] words) {
        if (words[0].equals("player")) return AdminActions::summary;
        for (var registration : Bukkit.getServicesManager().getRegistrations(OfflineAdmin.class)) {
            var edit = registration.getProvider().prepare(words);
            if (edit != null) return edit;
        }
        return null;
    }

    private static String summary(java.sql.Connection c, UUID id, int season, LedgerWriter ledger)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "SELECT level,exp,job_tier,gold,mulbineul_earned-mulbineul_spent,reputation FROM player_season WHERE uuid=? AND season=?")) {
            ps.setString(1, id.toString());
            ps.setInt(2, season);
            try (var rs = ps.executeQuery()) {
                if (!rs.next()) return "이번 시즌 기록이 없습니다.";
                return "Lv."
                        + rs.getInt(1)
                        + " EXP "
                        + rs.getLong(2)
                        + " · "
                        + rs.getInt(3)
                        + "차 · 골드 "
                        + rs.getLong(4)
                        + " · 물비늘 "
                        + rs.getLong(5)
                        + " · 평판 "
                        + rs.getLong(6);
            }
        }
    }

    private String submit(
            PlayerRef ref,
            String actor,
            String route,
            String template,
            OfflineAdmin.@Nullable Edit edit) {
        UUID id = ref.uuid();
        String owner = "admin-" + UUID.randomUUID();
        try {
            if (edit != null) {
                var claim = locks.claim(id, owner);
                if (claim == ClaimResult.UNAVAILABLE)
                    throw new IllegalStateException("Session service unavailable");
                if (claim == ClaimResult.CLAIMED) {
                    try {
                        var result =
                                api.database()
                                        .tx(
                                                c -> {
                                                    var text = edit.run(c, id, season, ledger);
                                                    if (locks.refresh(List.of(id), owner) != 1)
                                                        throw new SQLException("Lost session");
                                                    return text;
                                                });
                        api.adminLog().record(actor, "admin.offline", id, template + " " + result);
                        return ref.name() + " · " + result;
                    } finally {
                        locks.release(id, owner);
                    }
                }
            }
            var job = new AdminDelivery(0, id, actor, server, route, template);
            api.database().txVoid(c -> job.enqueue(c, season));
            api.adminLog().record(actor, "admin.queued", id, template);
            return ref.name() + " · 요청을 접수했습니다. 실행 가능한 서버에 접속하면 자동 처리됩니다.";
        } catch (SQLException e) {
            throw new CompletionException(e);
        }
    }

    private boolean ready(UUID id) {
        return api.players().get(id).isPresent() && !api.players().frozen(id);
    }

    private void poll() {
        if (polling) return;
        List<UUID> ids =
                Bukkit.getOnlinePlayers().stream()
                        .map(Player::getUniqueId)
                        .filter(id -> !busy.contains(id) && ready(id))
                        .toList();
        if (ids.isEmpty()) return;
        polling = true;
        var _ =
                api.database()
                        .async(c -> AdminDelivery.pending(c, season, ids))
                        .whenCompleteAsync(
                                (rows, error) -> {
                                    polling = false;
                                    if (error != null) {
                                        if (System.currentTimeMillis() >= nextPollWarning) {
                                            nextPollWarning = System.currentTimeMillis() + 60000;
                                            log.warn("Admin mailbox unavailable", error);
                                        }
                                        return;
                                    }
                                    for (var row : rows)
                                        if (routes.contains(row.route())
                                                && ready(row.target())
                                                && busy.add(row.target())) claim(row);
                                },
                                tasks.main());
    }

    private void claim(AdminDelivery row) {
        var _ =
                api.database()
                        .async(c -> row.transition(c, "pending", "claimed"))
                        .whenCompleteAsync(
                                (won, error) -> {
                                    if (error != null || !Boolean.TRUE.equals(won)) {
                                        busy.remove(row.target());
                                        if (error != null) log.error("Admin claim failed", error);
                                        return;
                                    }
                                    var player = Bukkit.getPlayer(row.target());
                                    if (player == null || !ready(row.target())) {
                                        finish(row, "pending");
                                        return;
                                    }
                                    String name = player.getName();
                                    accepted = false;
                                    try {
                                        if (!NAME.matcher(name).matches())
                                            throw new IllegalStateException("Invalid profile");
                                        var sender =
                                                Bukkit.createCommandSender(
                                                        component ->
                                                                respond(
                                                                        row,
                                                                        PlainTextComponentSerializer
                                                                                .plainText()
                                                                                .serialize(
                                                                                        component)));
                                        replay = row;
                                        boolean dispatched =
                                                Bukkit.dispatchCommand(
                                                        sender,
                                                        "harbor admin "
                                                                + row.arguments()
                                                                        .replace(
                                                                                String.valueOf(
                                                                                        (char) 31),
                                                                                name));
                                        if (!dispatched) accepted = false;
                                    } catch (RuntimeException e) {
                                        log.error("Admin delivery failed: " + row.id(), e);
                                    } finally {
                                        replay = null;
                                    }
                                    if (!accepted)
                                        respond(row, "명령이 처리되지 않았습니다. 대상 서버와 실행 조건을 확인하세요.");
                                    else api.players().saveSoon(row.target());
                                    finish(row, accepted ? "dispatched" : "failed");
                                },
                                tasks.main());
    }

    private void finish(AdminDelivery row, String state) {
        var _ =
                api.database()
                        .async(c -> row.transition(c, "claimed", state))
                        .whenCompleteAsync(
                                (ok, error) -> {
                                    busy.remove(row.target());
                                    if (error != null)
                                        log.error(
                                                "Admin delivery status update failed: " + row.id(),
                                                error);
                                },
                                tasks.main());
    }

    private void respond(AdminDelivery row, String text) {
        var receipt = new Receipt(row.actor(), row.origin(), text);
        tasks.main().execute(() -> receive(receipt));
        var _ = tasks.async(() -> api.bus().publish(RECEIPTS, receipt));
    }

    private void receive(Receipt r) {
        if (r.actor().equals("CONSOLE")) {
            if (server.equals(r.origin())) Bukkit.getConsoleSender().sendMessage(r.text());
        } else {
            var p = Bukkit.getPlayer(UUID.fromString(r.actor()));
            if (p != null && p.hasPermission("harbor.admin")) p.sendMessage(r.text());
        }
    }
}
