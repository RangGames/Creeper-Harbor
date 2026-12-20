package wiki.creeper.harbor.world.command;

import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.housing.HousingManager;
import wiki.creeper.harbor.world.region.RegionManager;

final class FieldHelp {
    private final WorldKit kit;
    private final RegionManager regions;
    private final HousingManager housing;
    private final java.util.Map<java.util.UUID, Long> last = new java.util.HashMap<>();

    FieldHelp(WorldKit kit, RegionManager regions, HousingManager housing) {
        this.kit = kit;
        this.regions = regions;
        this.housing = housing;
    }

    private boolean available(Player p) {
        var id = p.getUniqueId();
        var fishing =
                org.bukkit.Bukkit.getServicesManager()
                        .load(wiki.creeper.harbor.fishing.api.FishingService.class);
        if (kit.api().players().get(id).isEmpty()
                || kit.api().players().frozen(id)
                || p.isDead()
                || (p.getGameMode() != org.bukkit.GameMode.SURVIVAL
                        && p.getGameMode() != org.bukkit.GameMode.ADVENTURE)
                || p.isInsideVehicle()
                || p.getNoDamageTicks() > 0
                || (fishing != null && fishing.isFishing(id))
                || !p.getItemOnCursor().isEmpty()) {
            p.sendMessage("탑승·낚시·피격·이동 중에는 이용할 수 없어요.");
            return false;
        }
        return true;
    }

    void bag(Player p) {
        if (!available(p)) return;
        if (p.getGameMode() != org.bukkit.GameMode.SURVIVAL
                || DockBag.active(p)
                || regions.entryAt(WorldKit.loc(p)).isEmpty()) {
            p.sendMessage("일반 해역에서 개인 가방을 열어 주세요.");
            return;
        }
        p.openInventory(p.getEnderChest());
    }

    void escape(Player p) {
        if (!available(p)) return;
        long now = System.currentTimeMillis();
        var id = p.getUniqueId();
        if (now - last.getOrDefault(id, 0L) < 60000L) {
            p.sendMessage("탈출은 1분마다 사용할 수 있어요.");
            return;
        }
        last.values().removeIf(t -> now - t >= 60000L);
        var at = WorldKit.loc(p);
        if (housing.plotAt(at).isPresent()) {
            last.put(id, now);
            housing.leave(p);
            return;
        }
        var here = regions.entryAt(at);
        if (here.isEmpty()
                || DockBag.active(p)
                || !regions.unlockStatus(p, here.get().id()).allowed()) {
            p.sendMessage("이곳에서는 탈출할 수 없어요.");
            return;
        }
        if (regions.travel(p, here.get().id(), "escape")) last.put(id, now);
    }
}
