package wiki.creeper.harbor.economy.service;

import com.mojang.brigadier.arguments.IntegerArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import io.papermc.paper.command.brigadier.CommandSourceStack;
import io.papermc.paper.command.brigadier.Commands;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.slf4j.Logger;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.core.gui.MenuGrid;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.economy.content.AuctionRefs;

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

    private static Player owner(CommandContext<CommandSourceStack> c) {
        return (Player) c.getSource().getSender();
    }

    LiteralArgumentBuilder<CommandSourceStack> command(boolean lobby) {
        var sub =
                Commands.literal("주문")
                        .requires(
                                s ->
                                        s.getSender() instanceof Player
                                                && s.getSender()
                                                        .hasPermission("harbor.economy.auction"))
                        .executes(
                                c -> {
                                    open(owner(c), lobby, 0);
                                    return 1;
                                });
        if (!lobby) {
            sub.then(
                    Commands.literal("취소")
                            .executes(
                                    c -> {
                                        cancel(owner(c));
                                        return 1;
                                    }));
            sub.then(
                    Commands.literal("등록")
                            .then(
                                    Commands.argument("수량", IntegerArgumentType.integer(1, 64))
                                            .then(
                                                    Commands.argument(
                                                                    "품목",
                                                                    StringArgumentType
                                                                            .greedyString())
                                                            .executes(
                                                                    c -> {
                                                                        publish(
                                                                                owner(c),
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

    private boolean supported(String name) {
        if (name.isEmpty() || name.length() > 128) return false;
        var snapshot = api.content().snapshot();
        for (FishDef f : snapshot.all(FishDef.TYPE).values())
            if (!f.releaseOnly() && f.name().equals(name)) return true;
        for (ItemDef i : snapshot.all(ItemDef.TYPE).values()) {
            if (i.name().equals(name)
                    && i.tradeable()
                    && i.type() == ItemDef.Type.MATERIAL
                    && AuctionMath.itemRef(
                                    i.sellPrice(),
                                    i.buyPrice(),
                                    snapshot.single(AuctionRefs.TYPE).of(i.id()))
                            .isPresent()) return true;
        }
        return false;
    }

    private <T> void result(Player p, CompletableFuture<T> future, Consumer<T> done) {
        var _ =
                future.thenAcceptAsync(
                                value -> {
                                    if (p.isOnline()) done.accept(value);
                                },
                                tasks.main())
                        .exceptionallyAsync(
                                err -> {
                                    log.warn("재료 수배 처리 실패", err);
                                    if (p.isOnline()) api.messages().send(p, "harbor_trade.error");
                                    return null;
                                },
                                tasks.main());
    }

    private void publish(Player p, int amount, String name) {
        if (!supported(name)) {
            api.messages().send(p, "harbor_trade.invalid_item");
            return;
        }
        UUID id = p.getUniqueId();
        LocalDate day = api.time().gameDay();
        result(
                p,
                api.database()
                        .asyncVoid(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "INSERT INTO economy_wanted(uuid,item_name,quantity,game_day) VALUES (?,?,?,?) ON DUPLICATE KEY UPDATE item_name=VALUES(item_name),quantity=VALUES(quantity),game_day=VALUES(game_day)")) {
                                        ps.setString(1, id.toString());
                                        ps.setString(2, name);
                                        ps.setInt(3, amount);
                                        ps.setObject(4, day);
                                        ps.executeUpdate();
                                    }
                                }),
                _ -> {
                    api.messages().send(p, "harbor_trade.published");
                    open(p, false, 0);
                });
    }

    private void cancel(Player p) {
        UUID id = p.getUniqueId();
        result(
                p,
                api.database()
                        .asyncVoid(
                                c -> {
                                    try (var ps =
                                            c.prepareStatement(
                                                    "DELETE FROM economy_wanted WHERE uuid=?")) {
                                        ps.setString(1, id.toString());
                                        ps.executeUpdate();
                                    }
                                }),
                _ -> open(p, false, 0));
    }

    private record Notice(String item, long amount, int mine) {}

    void open(Player p, boolean lobby, int page) {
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
                rows -> show(p, lobby, page, rows));
    }

    private Component text(String key) {
        return api.messages().get("harbor_trade." + key);
    }

    private void show(Player p, boolean lobby, int page, List<Notice> rows) {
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
                    e -> auction.open(p, "all", row.item(), false, 0));
        }
        if (page > 0)
            menu.button(
                    45,
                    MenuIcons.of(
                            Material.ARROW, api.messages().get("economy.mail.previous"), List.of()),
                    e -> open(p, lobby, page - 1));
        if (rows.size() > 28)
            menu.button(
                    53,
                    MenuIcons.of(
                            Material.ARROW, api.messages().get("economy.mail.next"), List.of()),
                    e -> open(p, lobby, page + 1));
        menu.button(
                49,
                MenuIcons.of(Material.CHEST, text("auction"), List.of()),
                e -> auction.open(p, "all", null, false, 0));
        if (!lobby) {
            menu.button(
                    47,
                    MenuIcons.of(
                            Material.WRITABLE_BOOK,
                            text("publish"),
                            List.of(text("usage"), text("notice"))),
                    e ->
                            menu.afterClick(
                                    p,
                                    () -> {
                                        p.closeInventory();
                                        p.sendMessage(
                                                text("usage")
                                                        .clickEvent(
                                                                ClickEvent.suggestCommand(
                                                                        "/경매 주문 등록 1 ")));
                                    }));
            if (rows.stream().anyMatch(n -> n.mine() > 0))
                menu.button(
                        51,
                        MenuIcons.of(Material.BARRIER, text("cancel"), List.of()),
                        e -> cancel(p));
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
