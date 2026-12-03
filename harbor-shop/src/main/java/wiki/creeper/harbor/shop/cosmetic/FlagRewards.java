package wiki.creeper.harbor.shop.cosmetic;

import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerJoinEvent;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.event.PlayerFlagChangedEvent;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.api.event.CosmeticGrantedEvent;

/**
 * Cosmetics earned in play rather than bought (proposed). shop.yml {@code flag_rewards} maps a
 * player flag to a cosmetic: when the flag turns on (a quest reward such as story/hangyeol_coat)
 * the cosmetic is granted once (reference ID flag:&lt;flag&gt;). Joining re-checks every mapping,
 * so a flag set while this server's Shop was down still pays out. Grants from these sources and
 * from boss loot (source BOSS, Harbor-Boss) are announced to the player.
 */
public final class FlagRewards implements Listener {

    /** Grant source of flag rewards. */
    public static final String SOURCE = "STORY";

    private static final Set<String> ANNOUNCED = Set.of(SOURCE, "BOSS");

    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;

    public FlagRewards(ShopRuntime rt, CosmeticManager cosmetics) {
        this.rt = rt;
        this.cosmetics = cosmetics;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onFlag(PlayerFlagChangedEvent event) {
        if (event.value() == null) {
            return;
        }
        HarborId reward = rt.settings().flagRewards().get(event.flag());
        if (reward != null && !cosmetics.owns(event.player(), reward)) {
            grant(event.player(), event.flag(), reward);
        }
    }

    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        // After the Shop profile and flags are in memory (both load before join; the delay keeps
        // the notice after the join messages)
        var _ =
                rt.tasks()
                        .later(
                                40,
                                () -> {
                                    if (Bukkit.getPlayer(uuid) == null) {
                                        return;
                                    }
                                    for (Map.Entry<String, HarborId> e :
                                            rt.settings().flagRewards().entrySet()) {
                                        if (rt.api().flags().hasPlayer(uuid, e.getKey())
                                                && !cosmetics.owns(uuid, e.getValue())) {
                                            grant(uuid, e.getKey(), e.getValue());
                                        }
                                    }
                                });
    }

    @EventHandler
    public void onGranted(CosmeticGrantedEvent event) {
        if (!ANNOUNCED.contains(event.source())) {
            return;
        }
        Player player = Bukkit.getPlayer(event.player());
        if (player == null) {
            return;
        }
        rt.cosmetic(event.cosmetic())
                .ifPresent(
                        def ->
                                rt.api()
                                        .messages()
                                        .send(
                                                player,
                                                "shop.cosmetic_reward",
                                                Placeholder.unparsed("name", def.name())));
    }

    private void grant(UUID player, String flag, HarborId cosmetic) {
        var _ =
                cosmetics
                        .grant(player, cosmetic, SOURCE, "flag:" + flag)
                        .exceptionally(
                                err -> {
                                    rt.log()
                                            .warn(
                                                    "플래그 보상 치장 지급 실패 {} {}: {}",
                                                    player,
                                                    cosmetic,
                                                    String.valueOf(err.getMessage()));
                                    return false;
                                });
    }
}
