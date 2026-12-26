package wiki.creeper.harbor.quest.service;

import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.economy.api.event.AuctionSoldEvent;
import wiki.creeper.harbor.economy.api.event.FishSoldEvent;
import wiki.creeper.harbor.economy.api.event.InnOrderDeliveredEvent;
import wiki.creeper.harbor.economy.api.event.ItemCraftedEvent;
import wiki.creeper.harbor.quest.logic.Matchers;

/** Only loaded on the gameplay server with Economy. No inventory or currency writes here. */
public record EconomyObjectives(QuestEngine engine, FirstVoyage guide) implements Listener {
    @EventHandler(priority = EventPriority.MONITOR)
    public void crafted(ItemCraftedEvent event) {
        HarborId result = event.result().id();
        count(
                event.player(),
                result.hasPrefix("item/food/") ? "cook" : "craft",
                result,
                event.amount());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void ordered(InnOrderDeliveredEvent event) {
        count(event.player(), "inn_order", event.dish().id(), 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void purchased(wiki.creeper.harbor.economy.api.event.ShopPurchaseEvent event) {
        Player player = Bukkit.getPlayer(event.player());
        if (player != null && event.amount() > 0 && event.item() != null)
            engine.progress(player, "practice", o -> o.target().raw().equals("purchase"), 1, false);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void sold(FishSoldEvent event) {
        // Count receipts, not stacks. A multi-stack sale is still one visit to the market.
        if (!event.lines().isEmpty() && event.total() > 0) {
            count(event.player(), "sell", null, 1);
            guide.sale(event.player());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void bought(AuctionSoldEvent event) {
        if (!event.held() && !event.buyer().equals(event.seller()))
            count(event.buyer(), "auction_buy", null, 1);
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void listed(wiki.creeper.harbor.economy.api.event.AuctionListedEvent event) {
        count(event.seller(), "activity", HarborId.parse("activity/list"), 1);
    }

    private void count(
            UUID uuid,
            String type,
            @org.jspecify.annotations.Nullable HarborId target,
            int amount) {
        Player player = Bukkit.getPlayer(uuid);
        if (player != null && amount > 0)
            engine.progress(player, type, o -> Matchers.matchesId(o, target), amount, false);
    }
}
