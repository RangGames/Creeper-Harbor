package wiki.creeper.harbor.npc.entity;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.npc.NpcKeys;
import wiki.creeper.harbor.npc.Worlds;
import wiki.creeper.harbor.npc.affinity.AffinityManager;
import wiki.creeper.harbor.npc.api.event.NpcInteractEvent;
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

    // In 26.x precise entity clicks inherit this event's handler list. Register only once.
    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Interaction hit) {
            String owner = NpcKeys.get(hit, NpcKeys.SPEECH);
            if (owner != null) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                if (event.getHand() == EquipmentSlot.HAND
                        && owner.equals(player.getUniqueId().toString())) {
                    dialogs.speaking(player).ifPresent(id -> advance(player, id));
                }
                return;
            }
        }
        Optional<NpcId> npc = npcs.npcOf(event.getRightClicked());
        if (npc.isEmpty()) {
            return;
        }
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) {
            click(event.getPlayer(), npc.get(), true);
        }
    }

    /** Air use may already be cancelled by the server. Ignore unrelated item use outside speech. */
    @EventHandler(priority = EventPriority.LOW)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        var speaker = dialogs.speaking(player);
        if (speaker.isEmpty()) return;
        event.setCancelled(true);
        if (event.getHand() == EquipmentSlot.HAND) advance(player, speaker.get());
    }

    private boolean debounce(Player player, int cooldown) {
        int tick = Bukkit.getCurrentTick();
        Integer last = lastClick.get(player.getUniqueId());
        if (last != null && tick - last < cooldown) return true;
        lastClick.put(player.getUniqueId(), tick);
        return false;
    }

    private void advance(Player player, NpcId id) {
        // Proposed short duplicate packet guard for page turns. New NPC interactions retain the
        // configured cooldown.
        if (debounce(player, 2)
                || player.isDead()
                || api.players().frozen(player.getUniqueId())
                || npcs.busyReason(player).isPresent()) return;
        dialogs.advance(player, id);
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
        if (right && dialogs.speaking(player).filter(id::equals).isPresent()) {
            advance(player, id);
            return;
        }
        if (debounce(player, npcs.balance().clickCooldownTicks())) return;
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
