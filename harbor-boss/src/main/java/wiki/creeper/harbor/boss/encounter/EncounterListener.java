package wiki.creeper.harbor.boss.encounter;

import com.destroystokyo.paper.event.player.PlayerStopSpectatingEntityEvent;
import java.util.Optional;
import java.util.UUID;
import org.bukkit.Location;
import org.bukkit.entity.Player;
import org.bukkit.entity.Trident;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.Action;
import org.bukkit.event.entity.EntityDamageByEntityEvent;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityRegainHealthEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.entity.ProjectileLaunchEvent;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerInteractEvent;
import org.bukkit.event.player.PlayerItemConsumeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.BossService.StartResult;
import wiki.creeper.harbor.boss.content.BossDef;
import wiki.creeper.harbor.boss.logic.Qte;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.id.ItemId;
import wiki.creeper.harbor.core.api.DialogClicks;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.event.ContentReloadedEvent;

/**
 * Encounter listener: harpoon throws, summon bait and repair kits, clicks, input and supply,
 * falling into water and death protection, leave blocking, join/quit, reload. Main thread only.
 */
public final class EncounterListener implements Listener {

    private final EncounterManager mgr;
    private final HarborApi api;

    EncounterListener(EncounterManager mgr) {
        this.mgr = mgr;
        this.api = mgr.api();
    }

    private @Nullable Encounter of(UUID player) {
        return mgr.encounterOfPlayer(player).orElse(null);
    }

    // ------------------------------------------------------------ Harpoon trajectory hit detection

    @EventHandler(ignoreCancelled = true)
    public void onLaunch(ProjectileLaunchEvent event) {
        if (!(event.getEntity() instanceof Trident trident)
                || !(trident.getShooter() instanceof Player player)) {
            return;
        }
        mgr.harpoons().launched(trident, player);
    }

    // ------------------------------------------------------------------ Listeners

    // Empty-handed use in open air is not always sent by the client.
    @EventHandler
    public void swing(io.papermc.paper.event.player.PlayerArmSwingEvent event) {
        if (event.getHand() != EquipmentSlot.HAND) return;
        Player player = event.getPlayer();
        Encounter current = of(player.getUniqueId());
        if (current != null && current.catfish.enabled()) current.catfish.interact(player, null);
    }

    /** Summon bait use (right-click) · repair kit on a deck without repair spots. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onInteract(PlayerInteractEvent event) {
        if (DialogClicks.consumed(event)) return;
        if (event.getHand() != EquipmentSlot.HAND
                || (event.getAction() != Action.RIGHT_CLICK_AIR
                        && event.getAction() != Action.RIGHT_CLICK_BLOCK)) {
            return;
        }
        Player p = event.getPlayer();
        ItemStack hand = event.getItem();
        Encounter current = of(p.getUniqueId());
        if (current != null
                && current.catfish.enabled()
                && current.catfish.interact(p, event.getClickedBlock())) {
            event.setCancelled(true);
            return;
        }
        // Signature mechanics (proposed): scraping mud, re-laying ice
        if (current != null && current.mechanic.click(p, event.getClickedBlock(), hand)) {
            event.setCancelled(true);
            return;
        }
        Optional<ItemId> id = mgr.items().idOf(hand);
        if (id.isEmpty()) {
            return;
        }
        if (current != null && current.roles.isLureItem(id.get())) {
            if (current.roles.throwLure(p)) {
                event.setCancelled(true);
            }
            return;
        }
        if (current != null && mgr.items().isRepairKit(hand)) {
            if (current.freeRepair(p)) {
                event.setCancelled(true);
            }
            return;
        }
        for (BossDef def : mgr.definitions()) {
            BossDef.Summon summon = def.summon();
            if (summon == null || !summon.item().equals(id.get())) {
                continue;
            }
            event.setCancelled(true);
            StartResult r = mgr.trySummon(p, def);
            if (r != StartResult.STARTED) {
                api.messages().send(p, "boss.start." + r.name().toLowerCase(java.util.Locale.ROOT));
            }
            return;
        }
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onInteractEntity(PlayerInteractEntityEvent event) {
        EncounterManager.Click c = mgr.click(event.getRightClicked().getUniqueId());
        if (c == null || event.getHand() != EquipmentSlot.HAND) {
            return;
        }
        event.setCancelled(true);
        c.encounter().click(event.getPlayer(), c.kind(), c.index());
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        Encounter e = of(event.getPlayer().getUniqueId());
        if (e == null) {
            return;
        }
        var in = event.getInput();
        e.input(
                event.getPlayer(),
                new Qte.InputState(
                        in.isForward(),
                        in.isBackward(),
                        in.isLeft(),
                        in.isRight(),
                        in.isJump(),
                        in.isSneak()));
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onConsume(PlayerItemConsumeEvent event) {
        Encounter e = of(event.getPlayer().getUniqueId());
        if (e == null) {
            return;
        }
        mgr.items()
                .defOf(event.getItem())
                .filter(d -> d.type() == ItemDef.Type.FOOD)
                .ifPresent(d -> e.supply(event.getPlayer()));
    }

    @EventHandler(ignoreCancelled = true)
    public void onRegen(EntityRegainHealthEvent event) {
        if (!(event.getEntity() instanceof Player p)
                || (event.getRegainReason() != EntityRegainHealthEvent.RegainReason.SATIATED
                        && event.getRegainReason() != EntityRegainHealthEvent.RegainReason.REGEN))
            return;
        Encounter e = of(p.getUniqueId());
        if (e != null
                && e.catfish.enabled()
                && e.fight.state().fighting()
                && !e.catfish.closing()
                && e.inArena(BossItems.loc(p))) event.setCancelled(true);
    }

    /** Inside the arena, 'falling into the water' instead of dying. */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (!(event.getEntity() instanceof Player p)) {
            return;
        }
        Encounter e = of(p.getUniqueId());
        if (event instanceof EntityDamageByEntityEvent hit
                && hit.getDamager() instanceof Trident trident
                && mgr.harpoons().hitsBystander(trident, p, e)) {
            event.setCancelled(true);
            return;
        }
        if (e == null || e.finished() || !e.inArena(BossItems.loc(p))) return;
        Member m = e.members.get(p.getUniqueId());
        if (m == null || !m.present()) return;
        if (m.fallen(mgr.now()) || (!e.def.isWorld() && !e.fight.state().fighting())) {
            event.setCancelled(true);
            return;
        }
        if (e.fight.state().fighting() && event.getFinalDamage() >= p.getHealth()) {
            event.setCancelled(true);
            e.fall(m, p);
        }
    }

    /** Items are kept even on death from other causes (during a boss fight). */
    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onDeath(PlayerDeathEvent event) {
        Player p = event.getPlayer();
        Encounter e = of(p.getUniqueId());
        if (e != null && !e.finished() && e.inArena(BossItems.loc(p))) {
            Member m = e.members.get(p.getUniqueId());
            if (m == null || !m.present()) return;
            if (!e.def.isWorld()) {
                m.awaitingRespawn = true;
                m.input = Qte.InputState.NONE;
                e.anchors.close(m);
                e.downs.standUp(m, null);
            }
            event.setKeepInventory(true);
            event.getDrops().clear();
            event.setKeepLevel(true);
            event.setDroppedExp(0);
        }
    }

    /** Death commands and direct health changes can bypass EntityDamageEvent. */
    @EventHandler(priority = EventPriority.HIGH)
    public void onRespawn(PlayerRespawnEvent event) {
        Player p = event.getPlayer();
        UUID id = p.getUniqueId();
        Encounter e = of(id);
        if (e == null || e.finished() || e.def.isWorld()) return;
        Member m = e.members.get(id);
        if (m == null || m.dropped || !m.awaitingRespawn) return;
        event.setRespawnLocation(e.ground.landing(id));
        m.awaitingRespawn = false;
        m.absentSince = -1;
        var _ =
                mgr.tasks()
                        .later(
                                1,
                                () -> {
                                    if (e.finished()
                                            || of(id) != e
                                            || !p.isOnline()
                                            || p.isDead()
                                            || !m.present()
                                            || !e.inArena(BossItems.loc(p))) return;
                                    e.roster.enter(p, m, false);
                                    if (e.fight.state().fighting()) e.downs.knockDown(m, p);
                                    else if (!e.launching && !m.ready()) e.roster.askRole(p);
                                });
    }

    @EventHandler(ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        Encounter e = of(event.getPlayer().getUniqueId());
        if (!RaftSea.allowed(e, event.getTo())) {
            event.setCancelled(true);
            return;
        }
        if (e == null || e.def.isWorld() || !e.fight.state().fighting()) {
            return;
        }
        Location to = event.getTo();
        if (e.inArena(to)) {
            return;
        }
        var cause = event.getCause();
        if (cause == PlayerTeleportEvent.TeleportCause.ENDER_PEARL
                || cause == PlayerTeleportEvent.TeleportCause.CONSUMABLE_EFFECT) {
            event.setCancelled(true);
            api.messages().send(event.getPlayer(), "boss.leave.blocked");
        }
    }

    @EventHandler(ignoreCancelled = true)
    public void onMove(org.bukkit.event.player.PlayerMoveEvent event) {
        if (!event.hasChangedBlock() || !RaftSea.inside(event.getTo())) return;
        if (!RaftSea.allowed(of(event.getPlayer().getUniqueId()), event.getTo()))
            event.setCancelled(true);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID uuid = event.getPlayer().getUniqueId();
        Encounter e = of(uuid);
        if (e != null) {
            // The last winch click secured the catch. Publish the result before Core saves
            // the departing player instead of losing their quest credit during the outro.
            if (e.catfish.closing()) {
                e.catfish.finishCapture();
                return;
            }
            e.quit(event.getPlayer());
            EncounterManager.InstanceHooks hooks = mgr.instanceHooks();
            if (hooks != null && e.def.arena().mode() == BossDef.ArenaMode.INSTANCE) {
                hooks.quit(uuid, e.id);
            }
        }
        // Leaving the party after a quit is handled by Core (only when the player left the
        // whole network, so moving to another server keeps the party)
    }

    /** Shift in spectator would leave a boss camera: keep the view. */
    @EventHandler(ignoreCancelled = true)
    public void onStopSpectating(PlayerStopSpectatingEntityEvent event) {
        Encounter e = of(event.getPlayer().getUniqueId());
        if (e != null && !e.camera.letsGo(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOW, ignoreCancelled = true)
    public void onSpectateTeleport(PlayerTeleportEvent event) {
        if (event.getCause() != PlayerTeleportEvent.TeleportCause.SPECTATE) {
            return;
        }
        Encounter e = of(event.getPlayer().getUniqueId());
        if (e != null && e.camera.watching(event.getPlayer().getUniqueId())) {
            event.setCancelled(true);
        }
    }

    @EventHandler(priority = EventPriority.LOWEST)
    public void onJoinRestore(PlayerJoinEvent event) {
        // A camera shot the server stopped in the middle of
        BossCamera.restoreMarker(event.getPlayer());
        Downs.unfreeze(event.getPlayer());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        Encounter e = of(p.getUniqueId());
        if (e != null && !e.finished()) {
            var _ =
                    mgr.tasks()
                            .later(
                                    5,
                                    () -> {
                                        if (p.isOnline()
                                                && !e.finished()
                                                && of(p.getUniqueId()) == e) {
                                            e.rejoin(p);
                                        }
                                    });
        } else {
            if (!mgr.returnAfterFieldFight(p)) {
                mgr.returnFromRaid(p);
            }
            // A boss shader hold left over from a fight this player dropped out of (crash, kick)
            mgr.api().fx().release(p, BossFx.HOLD);
        }
        var _ =
                mgr.tasks()
                        .later(
                                40,
                                () -> {
                                    if (p.isOnline()) {
                                        mgr.rewards().deliverPending(p, false);
                                    }
                                });
    }

    /**
     * New content: nothing to do, since running encounters keep the definition from their start
     * (new definitions apply from the next encounter).
     */
    @EventHandler
    public void onReload(ContentReloadedEvent event) {
        mgr.decks().reload();
        int running = mgr.active().size();
        if (event.reloadedTypes().contains(BossDef.TYPE.name()) && running > 0) {
            mgr.log().info("보스 정의 리로드: 진행 중 조우 {}개는 기존 정의로 끝까지 진행합니다", running);
        }
    }
}
