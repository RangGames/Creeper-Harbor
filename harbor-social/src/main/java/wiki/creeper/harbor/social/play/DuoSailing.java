package wiki.creeper.harbor.social.play;

import java.util.*;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.social.Pair;
import wiki.creeper.harbor.world.api.ShipService;

/** Count a voyage only after moving on the same registered ship. */
final class DuoSailing {
    record Start(long ship, UUID world, double x, double z, long time) {}

    private final Map<Pair, Start> starts = new HashMap<>();
    private final Companions hub;

    DuoSailing(Companions hub) {
        this.hub = hub;
    }

    void reset(UUID id) {
        starts.keySet().removeIf(pair -> pair.a().equals(id) || pair.b().equals(id));
    }

    void tick() {
        var ships = Bukkit.getServicesManager().load(ShipService.class);
        if (ships == null) return;
        long now = System.currentTimeMillis();
        for (Player a : Bukkit.getOnlinePlayers()) {
            var id = a.getUniqueId();
            var other = hub.pairs.partner(id);
            if (other == null || id.compareTo(other) > 0) continue;
            var key = Pair.of(id, other);
            var b = Bukkit.getPlayer(other);
            if (b == null || !hub.allowed(a, b, 20)) {
                starts.remove(key);
                continue;
            }
            var ship = ships.aboard(a).orElse(null);
            if (ship == null
                    || ships.aboard(b)
                            .map(
                                    s ->
                                            s.shipId() != ship.shipId()
                                                    || !s.owner().equals(ship.owner()))
                            .orElse(true)) {
                starts.remove(key);
                continue;
            }
            var start = starts.get(key);
            UUID world = a.getWorld().getUID();
            if (start == null || start.ship != ship.shipId() || !start.world.equals(world)) {
                starts.put(key, new Start(ship.shipId(), world, a.getX(), a.getZ(), now));
                continue;
            }
            if (now - start.time >= 30000
                    && Math.hypot(a.getX() - start.x, a.getZ() - start.z) >= 96) {
                hub.credit(a, b, "항해", "같은 배로 96블록 항해");
                starts.remove(key);
            }
        }
    }
}
