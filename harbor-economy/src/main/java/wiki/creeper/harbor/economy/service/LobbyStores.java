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
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.core.api.DockDelivery;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.core.gui.MenuIcons;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.economy.api.ShopService;
import wiki.creeper.harbor.economy.content.LobbyDecor;
import wiki.creeper.harbor.npc.api.ActionResult;
import wiki.creeper.harbor.npc.api.DialogService;
import wiki.creeper.harbor.npc.api.ReputationService;

/** Lobby counters. Furniture goes straight to the inactive dock bag. */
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
                        msg.get("world.decor.delivery_title"),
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
        var stack = api.furniture().furnitureItem(d.furniture().orElseThrow()).orElse(null);
        if (stack == null || player.isDead()) {
            api.messages().send(player, "world.pay.rejected");
            return;
        }
        stack.setData(
                io.papermc.paper.datacomponent.DataComponentTypes.ITEM_NAME,
                Component.text(d.name()));
        stack.setAmount(d.amount());
        stack.editPersistentDataContainer(
                data ->
                        data.set(
                                new org.bukkit.NamespacedKey("harbor-world", "decor"),
                                org.bukkit.persistence.PersistentDataType.STRING,
                                d.id().toString()));
        if (!DockBag.fits(player, stack)) {
            api.messages().send(player, "world.decor.no_space");
            return;
        }
        var work = shops.charge(player, d.price(), LedgerReason.HOUSING_DECOR, ref, null);
        var delivery =
                work.thenCompose(
                        result ->
                                result.isOk()
                                        ? DockDelivery.paid(api, player, d.id(), stack)
                                        : java.util.concurrent.CompletableFuture
                                                .<Void>completedFuture(null));
        api.players().holdSession(uuid, delivery);
        var _ =
                delivery.whenComplete(
                        (_, error) -> {
                            if (error != null) {
                                org.bukkit.Bukkit.getLogger()
                                        .log(
                                                java.util.logging.Level.SEVERE,
                                                "Lobby decor delivery failed: " + ref,
                                                error);
                                return;
                            }
                            if (!player.isOnline() || api.players().frozen(uuid)) return;
                            var result = work.join();
                            if (result
                                    instanceof Result.Err<Long, LedgerError>(LedgerError failure)) {
                                api.messages()
                                        .send(
                                                player,
                                                switch (failure) {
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
