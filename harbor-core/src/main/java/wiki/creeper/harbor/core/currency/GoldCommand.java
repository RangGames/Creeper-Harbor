package wiki.creeper.harbor.core.currency;

import com.mojang.brigadier.Command;
import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Predicate;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.admin.AdminLog;
import wiki.creeper.harbor.core.api.BalanceRank;
import wiki.creeper.harbor.core.api.CurrencyService;
import wiki.creeper.harbor.core.api.DialogMenu;
import wiki.creeper.harbor.core.api.DialogPage;
import wiki.creeper.harbor.core.api.Harbor;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.PlayerService;

/**
 * /골드 (gold): balance, ranking and admin grants (similar to CMI economy, proposed). The balance is
 * the current season's gold, and every change goes through the ledger.
 *
 * <pre>
 * /골드                              own balance and rank          (harbor.gold)
 * /골드 순위 [page]                  season gold ranking (10 per page) (harbor.gold)
 * /골드 &lt;player&gt;                    another player's balance      (harbor.admin.gold)
 * /골드 지급|회수|설정 &lt;player&gt; &lt;amount&gt;  give/take/set, including offline players and players on other servers (harbor.admin.gold, logged to admin_log)
 * </pre>
 */
public final class GoldCommand {

    static final String PERM = "harbor.gold";
    static final String PERM_ADMIN = "harbor.admin.gold";

    private static final int PAGE_SIZE = 10;
    private static final int MAX_PAGE = CurrencyService.TOP_CACHED / PAGE_SIZE;

    private final CurrencyManager currency;
    private final PlayerService players;
    private final MessageService messages;
    private final AdminLog adminLog;

    public GoldCommand(
            CurrencyService currency,
            PlayerService players,
            MessageService messages,
            AdminLog adminLog) {
        this.currency = (CurrencyManager) currency;
        this.players = players;
        this.messages = messages;
        this.adminLog = adminLog;
    }

    private enum Op {
        GIVE,
        TAKE,
        SET
    }

    /** Registered in LifecycleEvents.COMMANDS. */
    public void register(Commands commands) {
        LiteralArgumentBuilder<CommandSourceStack> root =
                Commands.literal("골드")
                        .requires(src -> src.getSender().hasPermission(PERM))
                        .executes(this::self)
                        .then(
                                Commands.literal("순위")
                                        .executes(ctx -> top(ctx, 1))
                                        .then(
                                                Commands.argument(
                                                                "page",
                                                                IntegerArgumentType.integer(
                                                                        1, MAX_PAGE))
                                                        .executes(
                                                                ctx ->
                                                                        top(
                                                                                ctx,
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                ctx,
                                                                                                "page")))));
        commands.register(root.build(), "골드 잔액·순위", List.of());
    }

    public LiteralArgumentBuilder<CommandSourceStack> adminCommand() {
        Predicate<CommandSourceStack> admin =
                src ->
                        src.getSender().hasPermission(PERM_ADMIN)
                                && src.getSender().hasPermission(PERM);
        return Commands.literal("gold")
                .requires(admin)
                .then(adminOp("give", Op.GIVE, admin))
                .then(adminOp("take", Op.TAKE, admin))
                .then(adminOp("set", Op.SET, admin))
                .then(playerArg().requires(admin).executes(this::other));
    }

    private LiteralArgumentBuilder<CommandSourceStack> adminOp(
            String name, Op op, Predicate<CommandSourceStack> admin) {
        return Commands.literal(name)
                .requires(admin)
                .then(
                        playerArg()
                                .then(
                                        Commands.argument("amount", StringArgumentType.word())
                                                .executes(ctx -> change(ctx, op))));
    }

    private static RequiredArgumentBuilder<CommandSourceStack, String> playerArg() {
        return Commands.argument("player", StringArgumentType.word())
                .suggests(
                        (ctx, b) -> {
                            String typed = b.getRemaining().toLowerCase(Locale.ROOT);
                            for (Player p : Bukkit.getOnlinePlayers()) {
                                if (p.getName().toLowerCase(Locale.ROOT).startsWith(typed)) {
                                    b.suggest(p.getName());
                                }
                            }
                            return b.buildFuture();
                        });
    }

    // ------------------------------------------------------------------ Subcommands

    private int self(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        if (!(sender instanceof Player player)) {
            messages.send(sender, "gold.players_only");
            return 0;
        }
        showBalance(sender, new PlayerRef(player.getUniqueId(), player.getName()), true);
        return Command.SINGLE_SUCCESS;
    }

    private int other(CommandContext<CommandSourceStack> ctx) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        var _ =
                players.find(name)
                        .thenAccept(
                                ref -> {
                                    if (ref.isEmpty()) {
                                        messages.send(
                                                sender,
                                                "gold.unknown_player",
                                                Placeholder.unparsed("player", name));
                                        return;
                                    }
                                    showBalance(sender, ref.get(), false);
                                });
        return Command.SINGLE_SUCCESS;
    }

    private void showBalance(CommandSender sender, PlayerRef who, boolean mine) {
        UUID id = who.uuid();
        var _ =
                currency.exactGold(id)
                        .thenCompose(
                                gold ->
                                        currency.rank(id, Currency.GOLD)
                                                .thenAccept(
                                                        rank -> {
                                                            messages.send(
                                                                    sender,
                                                                    mine
                                                                            ? "gold.balance.mine"
                                                                            : "gold.balance.other",
                                                                    Placeholder.unparsed(
                                                                            "player", who.name()),
                                                                    Placeholder.unparsed(
                                                                            "balance", fmt(gold)),
                                                                    Placeholder.unparsed(
                                                                            "rank",
                                                                            rank.map(
                                                                                            String
                                                                                                    ::valueOf)
                                                                                    .orElse("-")));
                                                            if (mine
                                                                    && sender
                                                                            instanceof
                                                                            Player player)
                                                                Harbor.api()
                                                                        .guide(
                                                                                player,
                                                                                GuideTopic.GOLD);
                                                        }));
    }

    private int top(CommandContext<CommandSourceStack> ctx, int page) {
        CommandSender sender = ctx.getSource().getSender();
        if (sender instanceof Player player) {
            rankings(player, page - 1);
        } else {
            var _ =
                    currency.top(Currency.GOLD, (page - 1) * PAGE_SIZE, PAGE_SIZE)
                            .thenAccept(
                                    rows -> {
                                        if (rows.isEmpty()) {
                                            messages.send(sender, "gold.top.empty");
                                            return;
                                        }
                                        messages.send(
                                                sender,
                                                "gold.top.header",
                                                Placeholder.unparsed("page", String.valueOf(page)));
                                        for (BalanceRank row : rows)
                                            sender.sendMessage(rankLine(row));
                                    });
        }
        return Command.SINGLE_SUCCESS;
    }

    private Component rankLine(BalanceRank row) {
        return messages.get(
                row.rank() <= 3 ? "gold.top.line_top" : "gold.top.line",
                Placeholder.unparsed("rank", String.valueOf(row.rank())),
                Placeholder.unparsed("player", row.player().name()),
                Placeholder.unparsed(
                        "balance",
                        wiki.creeper.harbor.common.ledger.Gold.format(row.balance(), row.cents())));
    }

    private void rankings(Player player, int index) {
        if (!player.hasPermission(PERM)) return;
        var api = Harbor.api();
        var pending = api.dialogs().reserve(player);
        // Use the same cached top 100 as the command, so no empty last page is offered.
        var _ =
                currency.top(Currency.GOLD, 0, CurrencyService.TOP_CACHED)
                        .thenAccept(
                                rows -> {
                                    if (!pending.getAsBoolean()) return;
                                    var page = DialogPage.of(rows, index, PAGE_SIZE);
                                    var menu =
                                            new DialogMenu(api, player, PERM)
                                                    .guide(GuideTopic.GOLD);
                                    page.navigation(menu, messages, next -> rankings(player, next));
                                    menu.add(
                                                    messages.get("dialog_menu.refresh"),
                                                    () -> rankings(player, page.index()))
                                            .add(messages.get("dialog_menu.close"), () -> {})
                                            .show(
                                                    page.title(
                                                            messages,
                                                            messages.get("gold.top.title")),
                                                    rows.isEmpty()
                                                            ? List.of(
                                                                    messages.get("gold.top.empty"))
                                                            : page.items().stream()
                                                                    .map(this::rankLine)
                                                                    .toList(),
                                                    2);
                                });
    }

    private int change(CommandContext<CommandSourceStack> ctx, Op op) {
        CommandSender sender = ctx.getSource().getSender();
        String name = StringArgumentType.getString(ctx, "player");
        String raw = StringArgumentType.getString(ctx, "amount");
        java.math.BigDecimal amount;
        try {
            if (!raw.matches("[0-9]{1,19}([.][0-9]{1,2})?")) throw new NumberFormatException();
            amount = new java.math.BigDecimal(raw);
            amount.toBigInteger().longValueExact();
            if (op != Op.SET && amount.signum() == 0) throw new NumberFormatException();
        } catch (ArithmeticException | NumberFormatException ex) {
            sender.sendMessage("골드 금액은 소수 둘째 자리까지 입력하세요. 지급과 회수는 0보다 커야 합니다.");
            return 0;
        }
        var _ =
                players.find(name)
                        .thenAccept(
                                ref -> {
                                    if (ref.isEmpty()) {
                                        messages.send(
                                                sender,
                                                "gold.unknown_player",
                                                Placeholder.unparsed("player", name));
                                        return;
                                    }
                                    apply(sender, ref.get(), op, amount);
                                });
        return Command.SINGLE_SUCCESS;
    }

    private void apply(CommandSender sender, PlayerRef target, Op op, java.math.BigDecimal amount) {
        UUID id = target.uuid();
        adminLog.record(
                sender,
                switch (op) {
                    case GIVE -> "gold.give";
                    case TAKE -> "gold.take";
                    case SET -> "gold.set";
                },
                id.toString(),
                String.valueOf(amount));
        long units = amount.longValue();
        int cents = amount.remainder(java.math.BigDecimal.ONE).movePointRight(2).intValueExact();
        CompletableFuture<Result<Long, LedgerError>> result;
        if (op == Op.SET) result = currency.setExact(id, Currency.GOLD, units, null, cents);
        else {
            boolean give = op == Op.GIVE;
            var entry =
                    new wiki.creeper.harbor.common.ledger.LedgerEntry(
                            id,
                            Currency.GOLD,
                            give ? units : -units,
                            give ? LedgerReason.ADMIN_GRANT : LedgerReason.ADMIN_TAKE,
                            null,
                            give ? cents : -cents);
            result =
                    currency.atomic(java.util.List.of(entry), null)
                            .thenApply(
                                    r ->
                                            switch (r) {
                                                case Result.Ok<java.util.List<Long>, LedgerError>(
                                                                var balances) ->
                                                        Result.ok(balances.getFirst());
                                                case Result.Err<java.util.List<Long>, LedgerError>(
                                                                var error) ->
                                                        Result.err(error);
                                            });
        }
        var _ =
                result.thenAccept(
                        r -> {
                            switch (r) {
                                case Result.Ok<Long, LedgerError>(Long ignored) -> {
                                    var _ =
                                            currency.exactGold(id)
                                                    .thenAccept(
                                                            balance -> {
                                                                messages.send(
                                                                        sender,
                                                                        switch (op) {
                                                                            case GIVE ->
                                                                                    "gold.admin.given";
                                                                            case TAKE ->
                                                                                    "gold.admin.taken";
                                                                            case SET ->
                                                                                    "gold.admin.set";
                                                                        },
                                                                        Placeholder.unparsed(
                                                                                "player",
                                                                                target.name()),
                                                                        Placeholder.unparsed(
                                                                                "amount",
                                                                                fmt(amount)),
                                                                        Placeholder.unparsed(
                                                                                "balance",
                                                                                fmt(balance)));
                                                                Player online =
                                                                        Bukkit.getPlayer(id);
                                                                if (online != null
                                                                        && op == Op.GIVE
                                                                        && !online.equals(sender)) {
                                                                    messages.send(
                                                                            online,
                                                                            "gold.received",
                                                                            Placeholder.unparsed(
                                                                                    "amount",
                                                                                    fmt(amount)),
                                                                            Placeholder.unparsed(
                                                                                    "balance",
                                                                                    fmt(balance)));
                                                                }
                                                            });
                                }
                                case Result.Err<Long, LedgerError>(LedgerError error) ->
                                        messages.send(
                                                sender,
                                                error == LedgerError.INSUFFICIENT_FUNDS
                                                        ? "gold.admin.insufficient"
                                                        : "gold.admin.failed",
                                                Placeholder.unparsed("player", target.name()),
                                                Placeholder.unparsed("error", error.name()));
                            }
                        });
    }

    static String fmt(java.math.BigDecimal gold) {
        return wiki.creeper.harbor.common.ledger.Gold.format(
                gold.longValue(),
                gold.remainder(java.math.BigDecimal.ONE).movePointRight(2).intValue());
    }

    static String fmt(long gold) {
        return String.format(Locale.ROOT, "%,d", gold);
    }
}
