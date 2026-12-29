package wiki.creeper.harbor.economy.service;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.task.Tasks;

/** Anonymous daily requests only. All purchases and item custody stay in the auction house. */
final class WantedBoard {
    private final HarborApi api;
    private final Tasks tasks;
    private final Logger log;
    private final AuctionHouse auction;

    WantedBoard(HarborApi api, Tasks tasks, Logger log, AuctionHouse auction) {
        this.api = api;
        this.tasks = tasks;
        this.log = log;
        this.auction = auction;
    }

    record View(boolean lobby, int page, AuctionMenu.View market) {
        View at(int next) {
            return new View(lobby, next, market);
        }
    }

    private static Player owner(CommandContext<CommandSourceStack> c) {
        return (Player) c.getSource().getSender();
    }

    LiteralArgumentBuilder<CommandSourceStack> command(boolean lobby) {
        var view = new View(lobby, 0, AuctionMenu.ALL);
        var sub =
                Commands.literal("주문")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender()
                                                        .hasPermission(AuctionDialogs.PERMISSION))
                        .executes(
                                c -> {
                                    open(owner(c), view);
                                    return 1;
                                });
        if (!lobby) {
            sub.then(
                    Commands.literal("취소")
                            .executes(
                                    c -> {
                                        cancel(owner(c), view, api.time().gameDay(), null);
                                        return 1;
                                    }));
            sub.then(
                    Commands.literal("등록")
                            .executes(
                                    c -> {
                                        new WantedEditor(api, this, owner(c), view).start(1);
                                        return 1;
                                    })
                            .then(
                                    Commands.argument("수량", IntegerArgumentType.integer(1, 64))
                                            .executes(
                                                    c -> {
                                                        new WantedEditor(api, this, owner(c), view)
                                                                .start(
                                                                        IntegerArgumentType
                                                                                .getInteger(
                                                                                        c, "수량"));
                                                        return 1;
                                                    })
                                            .then(
                                                    Commands.argument(
                                                                    "품목",
                                                                    StringArgumentType
                                                                            .greedyString())
                                                            .executes(
                                                                    c -> {
                                                                        publish(
                                                                                owner(c),
                                                                                view,
                                                                                IntegerArgumentType
                                                                                        .getInteger(
                                                                                                c,
                                                                                                "수량"),
                                                                                StringArgumentType
                                                                                        .getString(
                                                                                                c,
                                                                                                "품목")
                                                                                        .strip());
                                                                        return 1;
                                                                    }))));
        }
        return sub;
    }

    boolean editable(Player player, View view) {
        return !view.lobby() && AuctionDialogs.available(api, player) && !auction.refuse(player);
    }

    private <T> void result(Player p, CompletableFuture<T> future, Consumer<T> done) {
        var current = AuctionDialogs.reserve(api, p);
        var _ =
                future.thenAcceptAsync(
                                value -> {
                                    if (current.getAsBoolean()) done.accept(value);
                                },
                                tasks.main())
                        .exceptionallyAsync(
                                err -> {
                                    log.warn("재료 수배 처리 실패", err);
                                    if (current.getAsBoolean())
                                        api.messages().send(p, "harbor_trade.error");
                                    return null;
                                },
                                tasks.main());
    }

    void publish(Player p, View view, int amount, String name) {
        if (!editable(p, view)) return;
        if (amount < 1
                || amount > 64
                || name.length() > 128
                || !WantedEditor.choices(api.content().snapshot(), "").contains(name)) {
            api.messages().send(p, "harbor_trade.invalid_item");
            return;
        }
        UUID id = p.getUniqueId();
        LocalDate day = api.time().gameDay();
        result(
                p,
                api.database().asyncVoid(c -> save(c, id, day, name, amount)),
                _ -> {
                    api.messages().send(p, "harbor_trade.published");
                    open(p, view.at(0));
                });
    }

    static void save(Connection c, UUID id, LocalDate day, String name, int amount)
            throws SQLException {
        try (var ps =
                c.prepareStatement(
                        "INSERT INTO economy_wanted(uuid,item_name,quantity,game_day) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE item_name=VALUES(item_name),quantity=VALUES(quantity),game_day=VALUES(game_day)")) {
            ps.setString(1, id.toString());
            ps.setString(2, name);
            ps.setInt(3, amount);
            ps.setObject(4, day);
            ps.executeUpdate();
        }
    }

    record Notice(String item, long amount, int mine) {}

    static boolean remove(Connection c, UUID id, LocalDate day, @Nullable Notice shown)
            throws SQLException {
        String sql = "DELETE FROM economy_wanted WHERE uuid=?";
        if (shown != null) sql += " AND game_day=? AND BINARY item_name=? AND quantity=?";
        try (var ps = c.prepareStatement(sql)) {
            ps.setString(1, id.toString());
            if (shown != null) {
                ps.setObject(2, day);
                ps.setString(3, shown.item());
                ps.setInt(4, shown.mine());
            }
            return ps.executeUpdate() > 0;
        }
    }

    private void cancel(Player p, View view, LocalDate day, @Nullable Notice shown) {
        if (!editable(p, view)) return;
        if (shown != null && !day.equals(api.time().gameDay())) {
            api.messages().send(p, "auction_ui.changed");
            open(p, view.at(0));
            return;
        }
        UUID id = p.getUniqueId();
        result(
                p,
                api.database().async(c -> remove(c, id, day, shown)),
                removed -> {
                    if (!removed && shown != null) api.messages().send(p, "auction_ui.changed");
                    open(p, view.at(0));
                });
    }

    private void confirmCancel(Player p, View view, LocalDate day, Notice own) {
        if (!editable(p, view)) return;
        api.dialogs()
                .afterRegistration()
                .confirm(
                        p,
                        text("cancel"),
                        List.of(
                                api.messages()
                                        .get(
                                                "auction_ui.summary",
                                                Placeholder.unparsed("name", own.item()),
                                                Placeholder.unparsed(
                                                        "amount", Integer.toString(own.mine())))),
                        text("cancel"),
                        api.messages().get("economy.auction.no"),
                        answer -> {
                            if (answer) cancel(p, view, day, own);
                            else open(p, view);
                        });
    }

    void open(Player p, View view) {
        if (!AuctionDialogs.available(api, p)) return;
        int page = view.page();
        LocalDate day = api.time().gameDay();
        UUID id = p.getUniqueId();
        result(
                p,
                api.database()
                        .async(
                                c -> {
                                    List<Notice> rows = new ArrayList<>();
                                    try (var ps =
                                            c.prepareStatement(
                                                    "SELECT item_name,SUM(quantity),SUM(IF(uuid=?,quantity,0)) FROM economy_wanted WHERE game_day=? GROUP BY item_name ORDER BY SUM(IF(uuid=?,quantity,0)) DESC,SUM(quantity) DESC,item_name LIMIT 29 OFFSET ?")) {
                                        ps.setString(1, id.toString());
                                        ps.setObject(2, day);
                                        ps.setString(3, id.toString());
                                        ps.setInt(4, page * 28);
                                        try (var rs = ps.executeQuery()) {
                                            while (rs.next())
                                                rows.add(
                                                        new Notice(
                                                                rs.getString(1),
                                                                rs.getLong(2),
                                                                rs.getInt(3)));
                                        }
                                    }
                                    return rows;
                                }),
                rows -> {
                    if (!day.equals(api.time().gameDay()) || (rows.isEmpty() && page > 0))
                        open(p, view.at(0));
                    else show(p, view, day, rows);
                });
    }

    private Component text(String key) {
        return api.messages().get("harbor_trade." + key);
    }

    private void show(Player p, View view, LocalDate day, List<Notice> rows) {
        int page = view.page();
        var menu = new Menu(text("wanted"), 6);
        menu.band(0).band(5);
        menu.button(
                4,
                MenuIcons.of(
                        Material.PAPER,
                        text("wanted"),
                        List.of(text("wanted_hint"), text("notice"))),
                null);
        if (rows.isEmpty())
            menu.button(22, MenuIcons.of(Material.BARREL, text("empty"), List.of()), null);
        for (int i = 0; i < Math.min(rows.size(), 28); i++) {
            Notice row = rows.get(i);
            List<Component> lines = new ArrayList<>();
            if (row.mine() > 0)
                lines.add(
                        api.messages()
                                .get(
                                        "harbor_trade.mine",
                                        Placeholder.unparsed("n", Integer.toString(row.mine()))));
            lines.add(text("lookup"));
            var label =
                    api.messages()
                            .get(
                                    "harbor_trade.row",
                                    Placeholder.unparsed("name", row.item()),
                                    Placeholder.unparsed("n", Long.toString(row.amount())));
            menu.button(
                    MenuGrid.slot(i, rows.size(), 1, 4, 7),
                    MenuIcons.of(Material.MAP, label, lines),
                    e -> menu.afterClick(p, () -> auction.open(p, "all", row.item(), false, 0)));
        }
        if (page > 0)
            menu.button(
                    45,
                    MenuIcons.of(
                            Material.ARROW, api.messages().get("economy.mail.previous"), List.of()),
                    e -> open(p, view.at(page - 1)));
        if (rows.size() > 28)
            menu.button(
                    53,
                    MenuIcons.of(
                            Material.ARROW, api.messages().get("economy.mail.next"), List.of()),
                    e -> open(p, view.at(page + 1)));
        menu.button(
                49,
                MenuIcons.of(Material.CHEST, text("auction"), List.of()),
                e -> menu.afterClick(p, () -> auction.open(p, view.market())));
        if (!view.lobby()) {
            menu.button(
                    47,
                    MenuIcons.of(
                            Material.WRITABLE_BOOK,
                            text("publish"),
                            List.of(api.messages().get("auction_ui.choose"), text("notice"))),
                    e ->
                            menu.afterClick(
                                    p,
                                    () -> {
                                        if (!editable(p, view)) return;
                                        p.closeInventory();
                                        new WantedEditor(api, this, p, view).start(1);
                                    }));
            rows.stream()
                    .filter(row -> row.mine() > 0)
                    .findFirst()
                    .ifPresent(
                            own ->
                                    menu.button(
                                            51,
                                            MenuIcons.of(
                                                    Material.BARRIER, text("cancel"), List.of()),
                                            e ->
                                                    menu.afterClick(
                                                            p,
                                                            () -> {
                                                                p.closeInventory();
                                                                confirmCancel(p, view, day, own);
                                                            })));
        }
        menu.open(p);
        if (menu.equals(p.getOpenInventory().getTopInventory().getHolder())) {
            if (!api.flags().hasPlayer(p.getUniqueId(), "journey/orders")) {
                var _ =
                        api.flags()
                                .setPlayer(
                                        p.getUniqueId(),
                                        wiki.creeper.harbor.core.api.FlagService.Scope.SEASON,
                                        "journey/orders");
            }
        }
    }
}
