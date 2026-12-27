package wiki.creeper.harbor.core.jump;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.common.content.type.Balance;

/** Crouch jumps on land and in water. The lobby's fall protection stays in charge of landings. */
public final class LobbySuperJump implements Listener {
    private static final int REARM_TICKS = 8;

    private record Launch(Player player, Vector direction, boolean water) {}

    private final Map<UUID, Launch> pending = new HashMap<>();
    private final Map<UUID, Integer> lastLaunch = new HashMap<>();
    private final UUID plaza;
    private final Predicate<UUID> frozen;
    private final Supplier<Balance> balance;

    public LobbySuperJump(UUID plaza, Predicate<UUID> frozen, Supplier<Balance> balance) {
        this.plaza = plaza;
        this.frozen = frozen;
        this.balance = balance;
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onJump(PlayerJumpEvent event) {
        var player = event.getPlayer();
        if (!player.isSneaking()
                || !combo(player.getCurrentInput())
                || player.isInWater()
                || player.isSwimming()) return;
        queue(player, event.getTo().getDirection(), false);
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        // Swimming has no ground jump event. Paper still exposes the previous input here.
        var player = event.getPlayer();
        if (!combo(event.getInput()) || !player.isInWater() || combo(player.getCurrentInput()))
            return;
        var location = player.getLocation();
        if (location != null) queue(player, location.getDirection(), true);
    }

    private void queue(Player player, Vector direction, boolean water) {
        if (plaza.equals(player.getWorld().getUID())) {
            pending.putIfAbsent(player.getUniqueId(), new Launch(player, direction, water));
        }
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        // Vanilla clamps vertical speed to at least jump power after PlayerJumpEvent returns.
        if (pending.isEmpty()) return;
        for (Launch jump : pending.values()) launch(jump.player(), jump.direction(), jump.water());
        pending.clear();
    }

    private static boolean combo(Input input) {
        return input.isSneak() && input.isJump();
    }

    private void launch(Player player, Vector direction, boolean water) {
        UUID id = player.getUniqueId();
        if (!plaza.equals(player.getWorld().getUID())
                || player.isDead()
                || player.getGameMode() == GameMode.SPECTATOR
                || player.isFlying()
                || player.isGliding()
                || player.isInsideVehicle()
                || player.isClimbing()
                || frozen.test(id)) return;

        // A shallow-water takeoff may also produce a ground jump at the shoreline.
        int now = player.getTicksLived();
        Integer last = lastLaunch.get(id);
        if (last != null && now >= last && now - last < REARM_TICKS) return;
        Vector impulse = velocity(balance.get(), direction);
        if (water && impulse.getY() > 0) {
            // Compensate for drag along the aim vector without pulling shallow dives upward.
            double speed = impulse.length();
            double boosted =
                    waterSpeed(speed, direction.getY(), depth(player), player.isSprinting());
            impulse.multiply(boosted / speed);
        }
        lastLaunch.put(id, now);
        player.setFallDistance(0);
        player.setVelocity(impulse);
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        UUID id = event.getPlayer().getUniqueId();
        pending.remove(id);
        lastLaunch.remove(id);
    }

    private static double depth(Player player) {
        // Stay in the player's column and stop when more depth cannot usefully add lift.
        var world = player.getWorld();
        int x = (int) Math.floor(player.getX()), z = (int) Math.floor(player.getZ());
        double feet = player.getY();
        int top = (int) Math.floor(feet) + 1;
        while (top < world.getMaxHeight()
                && top - feet < 10
                && world.getFluidData(x, top, z).getLevel() > 0) top++;
        return Math.min(10, top - feet);
    }

    static double waterSpeed(double speed, double rise, double depth, boolean sprinting) {
        // Water removes a fraction of speed per block travelled, including the exit tick.
        double loss = sprinting ? .10 : .20;
        return Math.min(3.89, speed + loss * (depth + .85) * rise);
    }

    static Vector velocity(Balance balance, Vector direction) {
        double up = speed(balance, "lobby.super_jump.vertical", 1.31);
        double forward = speed(balance, "lobby.super_jump.forward", 1.31);
        return new Vector(
                direction.getX() * forward, direction.getY() * up, direction.getZ() * forward);
    }

    private static double speed(Balance balance, String path, double fallback) {
        double speed = balance.number(path, fallback);
        return speed >= 0 && speed <= 3.89 ? speed : fallback;
    }
}
