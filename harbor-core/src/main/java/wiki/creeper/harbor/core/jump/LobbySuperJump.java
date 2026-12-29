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
    private static final double DASH_SPEED = 1.8;
    private static final int REARM_TICKS = 8;

    // Blend from a normal takeoff to a dive between 30 and 45 degrees below the horizon.
    private static final double DIVE_START = Math.sin(Math.toRadians(30));
    private static final double DIVE_FULL = Math.sin(Math.toRadians(45));

    private record Launch(Player player, Vector direction) {}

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
        // Match -dash.sk at jump time, before vanilla applies its normal takeoff.
        launch(player, event.getTo().getDirection(), false);
    }

    @EventHandler
    public void onInput(PlayerInputEvent event) {
        // Swimming has no ground jump event. Paper still exposes the previous input here.
        var player = event.getPlayer();
        if (!combo(event.getInput()) || !player.isInWater() || combo(player.getCurrentInput()))
            return;
        var location = player.getLocation();
        if (location != null && plaza.equals(player.getWorld().getUID())) {
            pending.putIfAbsent(player.getUniqueId(), new Launch(player, location.getDirection()));
        }
    }

    @EventHandler
    public void onTickEnd(ServerTickEndEvent event) {
        if (pending.isEmpty()) return;
        for (Launch jump : pending.values()) launch(jump.player(), jump.direction(), true);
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
        Vector impulse =
                water
                        ? waterVelocity(balance.get(), direction)
                        : player.getVelocity()
                                .add(direction.clone().normalize().multiply(DASH_SPEED));
        if (water && impulse.getY() > 0) {
            // Only compensate ascent. Depth must not increase forward speed.
            impulse.setY(waterSpeed(impulse.getY(), depth(player), player.isSprinting()));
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

    static double waterSpeed(double lift, double depth, boolean sprinting) {
        // Fade the drag allowance near a dive so a shallow rise stays shallow.
        double loss = sprinting ? .10 : .20;
        return Math.min(3.89, lift + loss * (depth + .85) * Math.clamp(lift, 0, 1));
    }

    static Vector waterVelocity(Balance balance, Vector direction) {
        double up = speed(balance, "lobby.super_jump.vertical", 1.975);
        double level = Math.min(up, speed(balance, "lobby.super_jump.level_lift", 1.665));
        double forward = speed(balance, "lobby.super_jump.forward", 1.31);
        double rise = direction.getY();
        double lift = level + Math.max(0, rise) * (up - level);
        if (rise < -DIVE_START) {
            double dive = Math.min(1, (-rise - DIVE_START) / (DIVE_FULL - DIVE_START));
            lift += (rise * forward - lift) * dive;
        }
        return new Vector(direction.getX() * forward, lift, direction.getZ() * forward);
    }

    private static double speed(Balance balance, String path, double fallback) {
        double speed = balance.number(path, fallback);
        return speed >= 0 && speed <= 3.89 ? speed : fallback;
    }
}
