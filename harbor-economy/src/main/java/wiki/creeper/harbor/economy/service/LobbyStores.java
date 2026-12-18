package wiki.creeper.harbor.economy.service;

import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.economy.api.ShopService;
import wiki.creeper.harbor.economy.content.LobbyDecor;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.ReputationService;

/** Lobby counters. Furniture goes straight to the shared dock palette, never a lobby inventory. */
public final class LobbyStores {
    private final HarborApi api;
    private final ShopService shops;

    private LobbyStores(HarborApi api, ShopService shops) {
        this.api = api;
        this.shops = shops;
    }

    public static void register(ModuleContext ctx, ShopService shops) {
        ctx.contentType(LobbyDecor.TYPE);
        var stores = new LobbyStores(ctx.api(), shops);
        ctx.api()
                .service(DialogService.class)
                .ifPresent(
                        dialogs -> {
                            dialogs.registerAction(
                                    ctx.plugin(),
                                    "lobby:furniture",
                                    (click, args) -> {
                                        stores.open(click.player());
                                        return ActionResult.HANDOFF;
                                    });
                            // Use the player's own permission checks and the existing Harbor-Shop
                            // screens.
                            counter(ctx, dialogs, "lobby:pearl", "상점");
                            counter(ctx, dialogs, "lobby:wardrobe", "보관함");
                            counter(ctx, dialogs, "lobby:pass", "패스");
                        });
    }

    private static void counter(
            ModuleContext ctx, DialogService dialogs, String action, String command) {
        dialogs.registerAction(
                ctx.plugin(),
                action,
                (click, args) ->
                        click.player().performCommand("harbor-shop:" + command)
                                ? ActionResult.HANDOFF
                                : ActionResult.failMessage("npc.dialog.error"));
    }

    private int tier(Player player) {
        return api.service(ReputationService.class)
                .map(rep -> rep.bestTier(player.getUniqueId()))
                .orElse(0);
    }

    private void open(Player player) {
        var entries =
                api.content().snapshot().all(LobbyDecor.TYPE).values().stream()
                        .filter(d -> d.furniture().isPresent())
                        .sorted(
                                Comparator.comparingInt(LobbyDecor::tier)
                                        .thenComparingLong(LobbyDecor::price)
                                        .thenComparing(LobbyDecor::name))
                        .toList();
        int best = tier(player);
        var msg = api.messages();
        var menu =
                new PagedMenu<>(
                        msg.get("plaza.furniture.title"),
                        6,
                        entries,
                        d ->
                                new PagedMenu.Entry(
                                        icon(d, best),
                                        e -> {
                                            if (e.getView().getTopInventory().getHolder(false)
                                                    instanceof PagedMenu<?> shown)
                                                shown.afterClick(player, () -> confirm(player, d));
                                        }),
                        MenuIcons.of(Material.ARROW, msg.get("world.decor.previous"), List.of()),
                        MenuIcons.of(Material.ARROW, msg.get("world.decor.next"), List.of()));
        menu.extra(
                4,
                MenuIcons.of(
                        Material.CHEST,
                        msg.get("world.decor.palette_title"),
                        List.of(msg.get("plaza.furniture.delivery"))),
                e -> {});
        menu.show(player, 0);
    }

    private ItemStack icon(LobbyDecor d, int best) {
        var msg = api.messages();
        var model =
                api.furniture()
                        .furnitureItem(d.furniture().orElseThrow())
                        .orElseGet(() -> ItemStack.of(Material.PAPER));
        var price =
                msg.get(
                        "world.decor.lore.price",
                        Placeholder.unparsed("price", Long.toString(d.price())),
                        Placeholder.unparsed("amount", Integer.toString(d.amount())));
        var hint =
                d.available(best)
                        ? msg.get("world.decor.lore.buy")
                        : msg.get(
                                "world.decor.lore.locked",
                                Placeholder.unparsed("tier", Integer.toString(d.tier())));
        return MenuIcons.of(model, Component.text(d.name()), List.of(price, hint));
    }

    private void confirm(Player player, LobbyDecor d) {
        if (!d.available(tier(player))) {
            api.messages()
                    .send(
                            player,
                            "world.decor.locked",
                            Placeholder.unparsed("tier", Integer.toString(d.tier())));
            return;
        }
        var msg = api.messages();
        String ref = "decor:" + UUID.randomUUID();
        player.closeInventory();
        api.dialogs()
                .confirm(
                        player,
                        msg.get("world.decor.buy_title"),
                        List.of(
                                msg.get(
                                        "world.decor.buy_body",
                                        Placeholder.unparsed("name", d.name()),
                                        Placeholder.unparsed(
                                                "amount", Integer.toString(d.amount())),
                                        Placeholder.unparsed("price", Long.toString(d.price()))),
                                msg.get("plaza.furniture.delivery")),
                        msg.get("world.decor.yes"),
                        msg.get("world.decor.no"),
                        accepted -> {
                            if (!player.isOnline() || api.players().frozen(player.getUniqueId()))
                                return;
                            if (accepted) buy(player, d, ref);
                            else open(player);
                        });
    }

    private void buy(Player player, LobbyDecor d, String ref) {
        if (!d.available(tier(player))
                || api.content()
                        .snapshot()
                        .get(LobbyDecor.TYPE, d.id())
                        .filter(d::equals)
                        .isEmpty()) {
            api.messages().send(player, "world.pay.rejected");
            return;
        }
        UUID uuid = player.getUniqueId();
        // Match HousingRepository.addDecor in the same transaction as the gold debit.
        var work =
                shops.charge(
                        player,
                        d.price(),
                        LedgerReason.HOUSING_DECOR,
                        ref,
                        connection -> {
                            try (var ps =
                                    connection.prepareStatement(
                                            "INSERT INTO housing_decor_owned (uuid, decor_id, count) VALUES (?, ?, ?) ON DUPLICATE KEY UPDATE count = count + VALUES(count)")) {
                                ps.setObject(1, uuid);
                                ps.setString(2, d.id().toString());
                                ps.setInt(3, d.amount());
                                ps.executeUpdate();
                            }
                        });
        api.players().holdSession(uuid, work);
        var _ =
                work.thenAccept(
                        result -> {
                            if (!player.isOnline()) return;
                            if (result
                                    instanceof Result.Err<Long, LedgerError>(LedgerError error)) {
                                api.messages()
                                        .send(
                                                player,
                                                switch (error) {
                                                    case INSUFFICIENT_FUNDS -> "world.pay.no_gold";
                                                    case DUPLICATE, REJECTED ->
                                                            "world.pay.rejected";
                                                    default -> "world.pay.failed";
                                                });
                            } else {
                                api.messages()
                                        .send(
                                                player,
                                                "world.decor.bought",
                                                Placeholder.unparsed("name", d.name()),
                                                Placeholder.unparsed(
                                                        "amount", Integer.toString(d.amount())),
                                                Placeholder.unparsed(
                                                        "price", Long.toString(d.price())));
                            }
                        });
    }
}
