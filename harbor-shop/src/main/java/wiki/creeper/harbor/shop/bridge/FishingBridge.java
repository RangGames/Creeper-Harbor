package wiki.creeper.harbor.shop.bridge;

import java.util.Objects;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.fishing.api.CardSkinProvider;
import wiki.creeper.harbor.fishing.api.CastSkinProvider;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.cosmetic.CatchFxCommand;
import wiki.creeper.harbor.shop.cosmetic.CatchFxPresenter;
import wiki.creeper.harbor.shop.pass.PassManager;
import wiki.creeper.harbor.shop.pass.PassMath;

/**
 * Fishing bridge (optional, loaded only when Harbor-Fishing is enabled; the lobby runs Shop without
 * it). Catch effects, bobber landing and card number skins, their admin preview command, and season
 * pass exp from catches.
 */
public final class FishingBridge {

    private FishingBridge() {}

    public static void register(
            Plugin plugin, ModuleContext ctx, ShopRuntime rt, PassManager passes) {
        CatchFxPresenter catchFx = new CatchFxPresenter(rt);
        ctx.listen(catchFx);
        Objects.requireNonNull(
                        plugin.getServer().getServicesManager().load(FishingService.class),
                        "Harbor-Fishing이 켜져 있어야 합니다")
                .registerPresentation(catchFx);
        ctx.adminCommand(new CatchFxCommand(rt, catchFx).build());
        var services = plugin.getServer().getServicesManager();
        services.register(CastSkinProvider.class, catchFx, plugin, ServicePriority.Normal);
        services.register(CardSkinProvider.class, catchFx, plugin, ServicePriority.Normal);
        ctx.listen(new CatchExp(passes));
    }

    /** Built-in season pass source: catch (per grade). */
    public record CatchExp(PassManager passes) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onCatch(FishCaughtEvent event) {
            passes.addExp(
                    event.getPlayer().getUniqueId(), PassMath.catchSource(event.fish().grade()), 1);
        }
    }
}
