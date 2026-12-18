package wiki.creeper.harbor.shop.bridge;

import java.util.Objects;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.plugin.Plugin;
import org.bukkit.plugin.ServicePriority;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Grade;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ModuleContext;
import wiki.creeper.harbor.fishing.api.CardSkinProvider;
import wiki.creeper.harbor.fishing.api.CastSkinProvider;
import wiki.creeper.harbor.fishing.api.FishingService;
import wiki.creeper.harbor.fishing.api.event.FishCaughtEvent;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.PetLife;
import wiki.creeper.harbor.shop.cosmetic.CatchFxCommand;
import wiki.creeper.harbor.shop.cosmetic.CatchFxPresenter;
import wiki.creeper.harbor.shop.cosmetic.PetReactions;
import wiki.creeper.harbor.shop.pass.PassManager;

/**
 * Fishing bridge (optional, loaded only when Harbor-Fishing is enabled; the lobby runs Shop without
 * it). Catch effects, bobber landing and card number skins, their admin preview command, and season
 * pass mission progress.
 */
public final class FishingBridge {

    private FishingBridge() {}

    public static void register(
            Plugin plugin,
            ModuleContext ctx,
            ShopRuntime rt,
            PassManager passes,
            PetReactions pets) {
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
        ctx.listen(new MissionProgress(passes));
        ctx.listen(new PetCatch(rt, pets));
    }

    /** The owner's pet reacts to catches; bigger for big ones (proposed). */
    public record PetCatch(ShopRuntime rt, PetReactions pets) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onCatch(FishCaughtEvent event) {
            PetLife.CatchReaction cfg = rt.settings().petLife().reaction();
            if (cfg.enabled()) {
                pets.caught(event.getPlayer(), big(event, cfg));
            }
        }

        static boolean big(FishCaughtEvent event, PetLife.CatchReaction cfg) {
            FishDef fish = event.fish();
            HarborItem.Fish item = event.item();
            if (event.firstCatch()
                    || fish.grade().compareTo(cfg.bigGrade()) >= 0
                    || item.quality().stars() >= cfg.bigStars()) {
                return true;
            }
            double range = fish.sizeMax() - fish.sizeMin();
            return range > 0 && (item.sizeCm() - fish.sizeMin()) / range >= cfg.bigSizeRatio();
        }
    }

    /** All daily and weekly missions count from the first catch, even before opening the menu. */
    public record MissionProgress(PassManager passes) implements Listener {
        @EventHandler(priority = EventPriority.MONITOR)
        public void onCatch(FishCaughtEvent event) {
            passes.caught(event.getPlayer(), event.fish().grade().isAtLeast(Grade.UNCOMMON));
        }
    }
}
