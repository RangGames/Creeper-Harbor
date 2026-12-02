package wiki.creeper.harbor.shop.cosmetic;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.entity.Boat;
import org.bukkit.entity.FishHook;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.vehicle.VehicleDestroyEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleExitEvent;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.common.id.RigId;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.shop.ShopRuntime;
import wiki.creeper.harbor.shop.content.CosmeticDef;
import wiki.creeper.harbor.shop.util.Locs;

/**
 * Ship decorations and bobber effects for {@link PetManager} (docs 20 12.4). A ship decoration
 * mounts its rig on the boat when the player boards and shows it to everyone; bobber effects spawn
 * particles while the bobber is out. Main thread only.
 */
final class ShipDecorations implements Listener {

    private final ShopRuntime rt;
    private final CosmeticManager cosmetics;
    private final Map<UUID, RigInstance> boats = new HashMap<>();

    ShipDecorations(ShopRuntime rt, CosmeticManager cosmetics) {
        this.rt = rt;
        this.cosmetics = cosmetics;
    }

    void stop() {
        boats.values().forEach(RigInstance::remove);
        boats.clear();
    }

    private @Nullable CosmeticDef equippedDef(Player player, CosmeticDef.Category slot) {
        HarborId id = rt.profile(player.getUniqueId()).equipped().get(slot);
        return id == null ? null : rt.cosmetic(id).orElse(null);
    }

    // ------------------------------------------------------------------ ship decorations

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onEnter(VehicleEnterEvent event) {
        if (!(event.getVehicle() instanceof Boat boat)
                || !(event.getEntered() instanceof Player player)
                || boats.containsKey(boat.getUniqueId())) {
            return;
        }
        CosmeticDef def = equippedDef(player, CosmeticDef.Category.BOAT_SKIN);
        RigId rigId = def == null ? null : def.rig();
        if (rigId == null || cosmetics.suppressed(player)) {
            return;
        }
        try {
            RigInstance rig = rt.api().rigs().spawn(rigId, Locs.of(boat));
            rig.mount(boat);
            boats.put(boat.getUniqueId(), rig);
        } catch (IllegalArgumentException e) {
            rt.log().warn("선박 장식 리그가 없습니다: {}", rigId);
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onExit(VehicleExitEvent event) {
        if (event.getVehicle() instanceof Boat boat && boat.getPassengers().size() <= 1) {
            removeBoat(boat.getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDestroy(VehicleDestroyEvent event) {
        removeBoat(event.getVehicle().getUniqueId());
    }

    private void removeBoat(UUID boat) {
        RigInstance rig = boats.remove(boat);
        if (rig != null) {
            rig.remove();
        }
    }

    // ------------------------------------------------------------------ bobber effects

    void lineFx() {
        for (Player player : Bukkit.getOnlinePlayers()) {
            FishHook hook = player.getFishHook();
            if (hook == null) {
                continue;
            }
            CosmeticDef def = equippedDef(player, CosmeticDef.Category.LINE_FX);
            String particle = def == null ? null : def.particle();
            if (def == null || particle == null) {
                continue;
            }
            Fx.spawn(particle, def.particleColor(), Locs.of(hook).add(0, 0.2, 0), 2, 0.05, 32);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        if (event.getPlayer().getVehicle() instanceof Boat boat) {
            removeBoat(boat.getUniqueId());
        }
    }
}
