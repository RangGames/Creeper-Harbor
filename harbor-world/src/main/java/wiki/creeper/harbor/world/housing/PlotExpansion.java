package wiki.creeper.harbor.world.housing;

import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.content.WorldBalance;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * Paid plot expansion (proposed): from the base size up to the largest size in steps
 * (world.housing.expand_step, default 4), each step priced by
 * world.housing.expand_price_&lt;size&gt;. Reaching the reputation tier still grants the largest
 * size for free. The ledger entry (HOUSING_EXPAND) and the size update share one transaction; the
 * update only applies if the size is still the one the player saw. Main thread.
 */
final class PlotExpansion {

    private final WorldKit kit;
    private final PlotStore store;
    private final PlotPresence presence;
    private @Nullable Payments payments;

    PlotExpansion(WorldKit kit, PlotStore store, PlotPresence presence) {
        this.kit = kit;
        this.store = store;
        this.presence = presence;
    }

    void usePayments(Payments payments) {
        this.payments = payments;
    }

    /** Next size, or -1 at the largest. */
    int nextSize(int size) {
        WorldBalance b = kit.balance();
        int step = Math.max(1, b.b().integer("world.housing.expand_step", 4));
        if (size >= b.housingLargeSize()) {
            return -1;
        }
        return Math.min(b.housingLargeSize(), size + step);
    }

    long price(int size) {
        return kit.balance().b().integer("world.housing.expand_price_" + size, 25_000 * size / 4);
    }

    /** /부두 확장: confirm, then pay and grow. */
    void ask(Player player) {
        PlotState s = store.ofOwner(player.getUniqueId());
        if (s == null) {
            kit.send(player, "world.housing.no_plot");
            return;
        }
        int from = s.info.size();
        int to = nextSize(from);
        if (to < 0) {
            kit.send(player, "world.housing.expand.max");
            return;
        }
        long price = price(to);
        var msg = kit.api().messages();
        kit.api()
                .dialogs()
                .confirm(
                        player,
                        msg.get("world.housing.expand.title"),
                        List.of(
                                msg.get(
                                        "world.housing.expand.body",
                                        Placeholder.unparsed("from", String.valueOf(from)),
                                        Placeholder.unparsed("to", String.valueOf(to)),
                                        Placeholder.unparsed("price", String.valueOf(price)))),
                        msg.get("world.housing.expand.yes"),
                        msg.get("world.housing.expand.no"),
                        ok -> {
                            if (ok) {
                                buy(player, s, from, to, price);
                            }
                        });
    }

    private void buy(Player player, PlotState s, int from, int to, long price) {
        Payments pay = payments;
        if (pay == null || s.info.size() != from) {
            kit.send(player, "world.pay.rejected");
            return;
        }
        long plotId = s.info.plotId();
        UUID uuid = player.getUniqueId();
        var _ =
                pay.charge(
                                player,
                                price,
                                LedgerReason.HOUSING_EXPAND,
                                "housing_expand:" + plotId + ":" + to + ":" + uuid,
                                c -> ProfileRepository.expand(c, plotId, from, to))
                        .thenAccept(
                                result -> {
                                    if (!result.isOk()) {
                                        kit.send(player, Payments.failKey(result));
                                        return;
                                    }
                                    store.resize(s, to);
                                    store.publishChanged(plotId, false);
                                    presence.recheck(player);
                                    kit.send(
                                            player,
                                            "world.housing.expand.done",
                                            Placeholder.unparsed("size", String.valueOf(to)));
                                    player.playSound(
                                            player, Sound.UI_TOAST_CHALLENGE_COMPLETE, 0.6f, 1.2f);
                                    presence.showBorder(player);
                                });
    }
}
