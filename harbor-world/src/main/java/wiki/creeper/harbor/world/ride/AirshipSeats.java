package wiki.creeper.harbor.world.ride;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.bukkit.entity.Entity;
import org.bukkit.entity.HappyGhast;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.world.WorldKit;

/**
 * A nonliving direct mount keeps the vanilla food HUD and prevents a passenger from steering the
 * ghast. The empty displays occupy the ghast's normal passenger attachment points.
 */
final class AirshipSeats {
    private final Map<Player, ItemDisplay> seats = new HashMap<>();

    boolean board(HappyGhast ghast, Player player) {
        ItemDisplay seat =
                ghast.getWorld()
                        .spawn(
                                WorldKit.loc(ghast),
                                ItemDisplay.class,
                                s -> {
                                    s.setPersistent(false);
                                    s.setGravity(false);
                                    s.setInvulnerable(true);
                                });
        if (!ghast.addPassenger(seat) || !seat.addPassenger(player)) {
            seat.remove();
            return false;
        }
        seats.put(player, seat);
        return true;
    }

    boolean carries(Player player) {
        return seats.containsKey(player);
    }

    boolean owns(Entity vehicle) {
        return seats.containsValue(vehicle);
    }

    boolean empty() {
        return seats.isEmpty();
    }

    void release(Player player) {
        ItemDisplay seat = seats.remove(player);
        if (seat != null) {
            seat.removePassenger(player);
            seat.remove();
        }
    }

    List<Player> releaseAll() {
        List<Player> riders = List.copyOf(seats.keySet());
        riders.forEach(this::release);
        return riders;
    }
}
