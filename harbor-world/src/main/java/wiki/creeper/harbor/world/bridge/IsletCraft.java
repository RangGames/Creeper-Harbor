package wiki.creeper.harbor.world.bridge;

import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.economy.api.CraftService;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.world.WorldKit;

/** Uses the same transaction, return-on-failure and mailbox handling as the guild workshop. */
public final class IsletCraft {
    private IsletCraft() {}

    public static void make(WorldKit kit, Player p, String output) {
        var service = kit.api().service(CraftService.class).orElse(null);
        if (service == null) {
            kit.send(p, "islet.unavailable");
            return;
        }
        var _ =
                service.craft(p, HarborId.parse("recipe/islet_" + output))
                        .whenCompleteAsync(
                                (result, error) -> {
                                    if (error != null)
                                        kit.log()
                                                .error("Island workshop transaction failed", error);
                                    if (p.isOnline()
                                            && (error != null
                                                    || result.status() == TradeResult.Status.UNKNOWN
                                                    || result.status() == TradeResult.Status.BUSY))
                                        kit.send(p, "islet.unavailable");
                                },
                                kit.tasks().main());
    }
}
