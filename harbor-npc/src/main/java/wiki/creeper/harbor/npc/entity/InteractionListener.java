package wiki.creeper.harbor.npc.entity;

import io.papermc.paper.event.player.PrePlayerAttackEntityEvent;
import java.util.Optional;
import java.util.function.BiConsumer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemHeldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerSwapHandItemsEvent;
import wiki.creeper.harbor.common.id.NpcId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.FxOption;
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
    private final ConversationClicks clicks = new ConversationClicks();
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
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onInteract(PlayerInteractEntityEvent event) {
        if (event.getRightClicked() instanceof Interaction hit) {
            String owner = NpcKeys.get(hit, NpcKeys.SPEECH);
            if (owner != null) {
                event.setCancelled(true);
                Player player = event.getPlayer();
                if (owner.equals(player.getUniqueId().toString())) {
                    clicks.markUse(player.getUniqueId(), Bukkit.getCurrentTick());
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
        Player player = event.getPlayer();
        clicks.markUse(player.getUniqueId(), Bukkit.getCurrentTick());
        click(player, npc.get(), true);
    }

    /** Air use may already be cancelled by the server. Ignore unrelated item use outside speech. */
    @EventHandler(priority = EventPriority.LOWEST)
    public void onUse(PlayerInteractEvent event) {
        if (event.getAction() != Action.RIGHT_CLICK_AIR
                && event.getAction() != Action.RIGHT_CLICK_BLOCK
                && event.getAction() != Action.LEFT_CLICK_AIR
                && event.getAction() != Action.LEFT_CLICK_BLOCK) return;
        Player player = event.getPlayer();
        var speaker = dialogs.speaking(player);
        if (!clicks.captureUse(
                player.getUniqueId(), Bukkit.getCurrentTick(), speaker.isPresent())) {
            return;
        }
        DialogClicks.consume(event);
        speaker.ifPresent(id -> advance(player, id));
    }

    // The private speech hitbox can be in front of a second resident. Honor the actual aim
    // even when the client reports that hitbox or only sends the trailing hand-use event.
    private Optional<NpcId> aimedNpc(Player player) {
        Location eye = player.getEyeLocation();
        var hit =
                player.getWorld()
                        .rayTraceEntities(
                                eye,
                                eye.getDirection(),
                                npcs.balance().optionDistance(),
                                e ->
                                        e instanceof Interaction
                                                && NpcKeys.get(e, NpcKeys.NPC) != null);
        return hit == null
                ? Optional.empty()
                : Optional.ofNullable(hit.getHitEntity()).flatMap(npcs::npcOf);
    }

    private boolean blocked(Player player, NpcId speaker, Optional<NpcId> target) {
        if (target.isEmpty() || target.get().equals(speaker)) return false;
        if (clicks.reject(player.getUniqueId(), Bukkit.getCurrentTick())
                && !player.isDead()
                && api.fx().enabled(player, FxOption.CAMERA)) {
            // Client-only tilt, with no damage, knockback or position change.
            player.sendHurtAnimation(90f);
        }
        return true;
    }

    private void advance(Player player, NpcId id) {
        if (!blocked(player, id, aimedNpc(player))) turnPage(player, id);
    }

    private void turnPage(Player player, NpcId id) {
        if (!clicks.turn(player.getUniqueId(), Bukkit.getCurrentTick())
                || player.isDead()
                || api.players().frozen(player.getUniqueId())
                || npcs.busyReason(player).isPresent()) return;
        dialogs.advance(player, id);
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onAttack(PrePlayerAttackEntityEvent event) {
        Player attacker = event.getPlayer();
        var speaker = dialogs.speaking(attacker);
        if (speaker.isPresent()) {
            event.setCancelled(true);
            clicks.markUse(attacker.getUniqueId(), Bukkit.getCurrentTick());
            var target = npcs.npcOf(event.getAttacked()).or(() -> aimedNpc(attacker));
            if (!blocked(attacker, speaker.get(), target)) turnPage(attacker, speaker.get());
            return;
        }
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

    @EventHandler(priority = EventPriority.LOWEST)
    public void onHeld(PlayerItemHeldEvent event) {
        Player p = event.getPlayer();
        if (dialogs.speaking(p).isEmpty()) return;
        event.setCancelled(true);
        if (p.isDead() || api.players().frozen(p.getUniqueId()) || npcs.busyReason(p).isPresent())
            return;
        dialogs.held(p, event.getPreviousSlot(), event.getNewSlot());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onMovement(PlayerInputEvent event) {
        var keys = event.getInput();
        if (keys.isForward()
                || keys.isBackward()
                || keys.isLeft()
                || keys.isRight()
                || keys.isSneak()
                || keys.isJump()) dialogs.moved(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onSwap(PlayerSwapHandItemsEvent event) {
        if (dialogs.dismiss(event.getPlayer())) event.setCancelled(true);
    }

    @EventHandler
    public void onDeath(PlayerDeathEvent event) {
        dialogs.close(event.getEntity());
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        clicks.forget(event.getPlayer().getUniqueId());
    }

    private void click(Player player, NpcId id, boolean right) {
        Optional<NpcDef> def = npcs.def(id);
        if (def.isEmpty()) {
            return;
        }
        var speaker = dialogs.speaking(player);
        if (speaker.isPresent()) {
            if (!blocked(player, speaker.get(), Optional.of(id))) turnPage(player, id);
            return;
        }
        if (player.isDead()
                || api.players().frozen(player.getUniqueId())
                || clicks.duplicate(
                        player.getUniqueId(),
                        Bukkit.getCurrentTick(),
                        npcs.balance().clickCooldownTicks())) return;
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
        // Quest turn-ins consume this click but are still a meeting.
        affinity.greet(player, def.get());
        NpcInteractEvent event = new NpcInteractEvent(player, id, right);
        Bukkit.getPluginManager().callEvent(event);
        if (event.isCancelled()) {
            return;
        }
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
