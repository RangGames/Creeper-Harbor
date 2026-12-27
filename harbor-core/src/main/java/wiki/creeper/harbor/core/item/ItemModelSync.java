package wiki.creeper.harbor.core.item;

import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerItemBreakEvent;
import org.bukkit.event.player.PlayerItemDamageEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.StarterTools;

/**
 * On login, aligns Harbor item models in the inventory and ender chest with the items.custom_models
 * setting (switching before/after the resource pack rollout).
 */
public final class ItemModelSync implements Listener {

    private final ItemManager items;

    private final HarborApi api;

    public ItemModelSync(ItemManager items, HarborApi api) {
        this.api = api;
        this.items = items;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onDamage(PlayerItemDamageEvent event) {
        if (event.getDamage() <= 0
                || !(items.read(event.getItem()).orElse(null) instanceof HarborItem.Plain item)
                || (!StarterTools.isStarter(item.id())
                        && !RpgWeapon.isNet(item.id())
                        && event.getItem().getType() != org.bukkit.Material.FISHING_ROD)) return;
        int allowed = StarterTools.limit(event.getItem(), event.getDamage());
        if (allowed == 0) event.setCancelled(true);
        else event.setDamage(allowed);
        if (allowed == StarterTools.limit(event.getItem(), Integer.MAX_VALUE))
            StarterTools.warn(api, event.getPlayer(), item.id());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onBreak(PlayerItemBreakEvent event) {
        if (!(items.read(event.getBrokenItem()).orElse(null) instanceof HarborItem.Plain item))
            return;
        if ((!StarterTools.isStarter(item.id()) && !RpgWeapon.isNet(item.id()))) return;
        api.content()
                .snapshot()
                .get(ItemDef.TYPE, item.id().id())
                .ifPresent(
                        def ->
                                api.messages()
                                        .send(
                                                event.getPlayer(),
                                                "starter_tools.broken",
                                                Placeholder.unparsed("tool", def.name())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        items.syncModels(player.getInventory());
        items.syncModels(player.getEnderChest());
    }
}
