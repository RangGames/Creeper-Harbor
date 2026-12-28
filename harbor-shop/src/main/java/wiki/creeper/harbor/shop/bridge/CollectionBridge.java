package wiki.creeper.harbor.shop.bridge;

import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import wiki.creeper.harbor.collection.api.AquariumThemeOwnership;
import wiki.creeper.harbor.collection.api.CollectionScope;
import wiki.creeper.harbor.collection.api.CollectionService;
import wiki.creeper.harbor.collection.api.event.CollectionMilestoneEvent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.cosmetic.CosmeticManager;
import wiki.creeper.harbor.shop.order.ShopOrders;

/**
 * Collection bridge (optional, loaded only when Harbor-Collection is enabled; the lobby runs Shop
 * without it). Codex milestone cosmetics ('17-2' 4.4), the aquarium theme ownership check
 * (Collection cannot depend on Shop, so it asks through this service) and the "caught it yourself"
 * purchase condition of commemorative skins.
 */
public final class CollectionBridge {

    private CollectionBridge() {}

    public static void register(
            Plugin plugin,
            ModuleContext ctx,
            ShopRuntime rt,
            CosmeticManager cosmetics,
            ShopOrders orders) {
        ctx.listen(new Milestones(rt, cosmetics));
        plugin.getServer()
                .getServicesManager()
                .register(
                        AquariumThemeOwnership.class,
                        cosmetics::owns,
                        plugin,
                        ServicePriority.Normal);
        plugin.getServer()
                .getServicesManager()
                .register(
                        wiki.creeper.harbor.collection.api.AquariumThemeUse.class,
                        wiki.creeper.harbor.shop.pearl.OrderReturns::use,
                        plugin,
                        ServicePriority.Normal);
        orders.setFishCheck(
                (player, fish) ->
                        rt.api()
                                .service(CollectionService.class)
                                .map(c -> c.isRegistered(player, fish, CollectionScope.TOTAL))
                                .orElse(false));
    }

    public record Milestones(ShopRuntime rt, CosmeticManager cosmetics) implements Listener {
        @EventHandler
        public void onMilestone(CollectionMilestoneEvent event) {
            HarborId reward = rt.settings().collectionRewards().get(event.key());
            if (reward != null) {
                var _ = cosmetics.grant(event.player(), reward, "CODEX", "codex:" + event.key());
            }
        }
    }
}
