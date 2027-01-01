package wiki.creeper.harbor.shop.ui;

import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Material;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.gui.PagedMenu;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.data.ShopRepository;
import wiki.creeper.harbor.shop.pearl.PearlManager;
import wiki.creeper.harbor.shop.pearl.PearlTx;
import wiki.creeper.harbor.shop.pearl.ShopReject;

/**
 * Temporary vanilla item offer. Commit a recoverable delivery in the same transaction as payment.
 */
final class SlimeBallSale {
    private static final int PRICE = 1;
    private static final String SOURCE = "shop_item";
    private final ShopRuntime rt;
    private final PearlManager pearls;
    private final MenuSupport ui;

    SlimeBallSale(ShopRuntime rt, PearlManager pearls, MenuSupport ui) {
        this.rt = rt;
        this.pearls = pearls;
        this.ui = ui;
    }

    PagedMenu.Entry entry(Player player, UUID order) {
        var msg = ui.msg();
        String name = ui.plain("shop.slime.name");
        var notice = msg.get("shop.slime.notice");
        ItemStack icon =
                MenuSupport.icon(
                        "minecraft:slime_ball",
                        null,
                        msg.get("shop.slime.name"),
                        List.of(
                                msg.get(
                                        "shop.menu.price",
                                        Placeholder.unparsed("price", Integer.toString(PRICE))),
                                notice,
                                msg.get("shop.menu.buy_hint")));
        return new PagedMenu.Entry(
                icon,
                e ->
                        ui.confirm(
                                player,
                                name,
                                PRICE,
                                notice,
                                () -> ui.report(player, buy(player, order))));
    }

    private CompletableFuture<Optional<String>> buy(Player player, UUID order) {
        var service = rt.api().mail();
        if (service.isEmpty())
            return CompletableFuture.completedFuture(Optional.of("shop.error.failed"));
        var mail = service.get();
        UUID owner = player.getUniqueId();
        String ref = order.toString();
        SqlConsumer delivery =
                mail.sendItemInTx(owner, ItemStack.of(Material.SLIME_BALL, 1), SOURCE, ref);
        return pearls.transact(
                        tx -> {
                            checkout(tx, owner, order, delivery);
                            return true;
                        })
                .thenApply(
                        outcome -> {
                            var error = MenuSupport.errorKey(outcome.result());
                            if (error.isEmpty()) {
                                var _ =
                                        mail.autoClaimItem(player, SOURCE, ref)
                                                .whenCompleteAsync(
                                                        (claimed, failure) -> {
                                                            if (!Boolean.TRUE.equals(claimed))
                                                                mail.notifyArrived(owner);
                                                        },
                                                        rt.tasks().main());
                            }
                            return error;
                        });
    }

    static void checkout(PearlTx tx, UUID owner, UUID order, SqlConsumer delivery)
            throws SQLException {
        var c = tx.connection();
        ShopRepository.lockWallet(c, owner);
        tx.requireUnlocked(owner);
        if (!ShopRepository.insertOrder(
                c, order, owner, "ITEM", "minecraft:slime_ball", PRICE, null))
            throw new ShopReject("shop.error.duplicate");
        tx.purchase(owner, order, PRICE);
        delivery.accept(c);
    }
}
