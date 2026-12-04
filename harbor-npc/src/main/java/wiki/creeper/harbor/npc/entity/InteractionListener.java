package wiki.creeper.harbor.npc.entity;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractAtEntityEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.affinity.AffinityManager;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;
import wiki.creeper.harbor.npc.content.NpcBalance;
import wiki.creeper.harbor.npc.content.NpcDef;
import wiki.creeper.harbor.npc.dialog.DialogManager;
import wiki.creeper.harbor.npc.editor.NpcSelection;

/**
 * NPC click (docs 20 5.4 interaction steps 1-4): ignore duplicate clicks within 10 ticks →
 * interact_radius and state checks → NpcInteractEvent → first-talk-of-the-day affinity → open
 * dialog.
 */
public final class InteractionListener implements Listener {

    private final HarborApi api;
    private final NpcManager npcs;
    private final DialogManager dialogs;
    private final AffinityManager affinity;
    private final Map<UUID, Integer> lastClick = new HashMap<>();
    private final BiConsumer<Player, NpcId> adminSelect;

    /**
     * @param adminSelect selects the NPC for placement editing (Shift + left-click by an admin with
     *     {@value NpcSelection#PERMISSION})
     */
    public InteractionListener(
            HarborApi api,
            NpcManager npcs,
            DialogManager dialogs,
            AffinityManager affinity,
            BiConsumer<Player, NpcId> adminSelect) {
        this.adminSelect = adminSelect;
        this.api = api;
        this.npcs = npcs;
        this.dialogs = dialogs;
        this.affinity = affinity;
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        Optional<NpcId> npc = npcs.npcOf(event.getRightClicked());
        if (npc.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            click(event.getPlayer(), npc.get(), true);
        }
    }

    /**
     * Armor-stand-style precise clicks also count as the same NPC click (duplicates are filtered by
     * the 10-tick limit).
     */
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteractAt(PlayerInteractAtEntityEvent event) {
        if (npcs.npcOf(event.getRightClicked()).isPresent()) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Optional<NpcId> npc = npcs.npcOf(event.getAttacked());
        if (npc.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        Player player = event.getPlayer();
        if (player.isSneaking() && player.hasPermission(NpcSelection.PERMISSION)) {
            adminSelect.accept(player, npc.get());
            return;
        }
        click(player, npc.get(), false);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        lastClick.remove(event.getPlayer().getUniqueId());
    }

    private void click(Player player, NpcId id, boolean right) {
        Optional<NpcDef> def = npcs.def(id);
        if (def.isEmpty()) {
            return;
        }
        NpcBalance balance = npcs.balance();
        int tick = Bukkit.getCurrentTick();
        Integer last = lastClick.get(player.getUniqueId());
        if (last != null && tick - last < balance.clickCooldownTicks()) {
            return;
        }
        lastClick.put(player.getUniqueId(), tick);
        Location home = npcs.home(id);
        double r = def.get().interactRadius();
        if (home == null
                || !home.getWorld().equals(player.getWorld())
                || home.distanceSquared(Worlds.loc(player)) > r * r) {
            return;
        }
        Optional<String> busy = npcs.busyReason(player);
        if (busy.isPresent()) {
            String key = "npc.busy." + busy.get();
            api.messages().send(player, api.messages().has(key) ? key : "npc.busy.default");
            return;
        }
        if (right && dialogs.advance(player, id)) {
            return; // Re-click during a speech bubble/chat dialog = next page (does not open a new
            // dialog)
        }
        NpcInteractEvent event = new NpcInteractEvent(player, id, right);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }
        affinity.greet(player, def.get());
        String quick = def.get().click();
        if (right && quick != null && !player.isSneaking() && dialogs.quick(player, id, quick)) {
            api.ui().actionBar(player, api.messages().get("npc.quick_hint"));
            return;
        }
        if (def.get().dialog() != null && !dialogs.open(player, id)) {
            api.messages().send(player, "npc.dialog.nothing");
        }
    }
}
