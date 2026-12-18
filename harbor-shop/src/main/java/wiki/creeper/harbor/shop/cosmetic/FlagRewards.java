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

    private static final Set<String> ANNOUNCED_ELSEWHERE = Set.of("CHEST", "PASS", "GIFT");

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
        if (event.flag().equals("tutorial/reo_met") && Bukkit.getPlayer(event.player()) != null) {
            rememberOutfit(event.player());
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
                                    rememberOutfit(uuid);
                                    for (Map.Entry<String, HarborId> e :
                                            rt.settings().flagRewards().entrySet()) {
                                        if (rt.api().flags().hasPlayer(uuid, e.getKey())
                                                && !cosmetics.owns(uuid, e.getValue())) {
                                            grant(uuid, e.getKey(), e.getValue());
                                        }
                                    }
                                });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onEquip(wiki.creeper.harbor.shop.api.event.CosmeticEquipEvent event) {
        if (event.current() != null) rememberOutfit(event.getPlayer().getUniqueId());
    }

    // Only committed wardrobe slots count. A preview, a purchase or an unequip is not an equip.
    private void rememberOutfit(UUID uuid) {
        var flags = rt.api().flags();
        if (!flags.hasPlayer(uuid, "tutorial/reo_met")
                || flags.hasPlayer(uuid, "tutorial/reo_equipped")
                || rt.profile(uuid).equipped().isEmpty()) return;
        var _ =
                flags.setPlayer(
                                uuid,
                                wiki.creeper.harbor.core.api.FlagService.Scope.PERM,
                                "tutorial/reo_equipped")
                        .exceptionally(
                                error -> {
                                    rt.log()
                                            .warn(
                                                    "Could not save the wardrobe milestone for {}",
                                                    uuid,
                                                    error);
                                    return null;
                                });
    }

    @EventHandler
    public void onGranted(CosmeticGrantedEvent event) {
        if (ANNOUNCED_ELSEWHERE.contains(event.source())) {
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
