package wiki.creeper.harbor.core.jump;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import java.util.UUID;
import java.util.function.Predicate;
import java.util.function.Supplier;
import org.bukkit.GameMode;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.util.Vector;
import wiki.creeper.harbor.common.content.type.Balance;

/** One impulse on a real ground jump. The lobby's fall protection stays in charge of landings. */
public final class LobbySuperJump implements Listener {
    private final UUID plaza;
    private final Predicate<UUID> frozen;
    private final Supplier<Balance> balance;

    public LobbySuperJump(UUID plaza, Predicate<UUID> frozen, Supplier<Balance> balance) {
        this.plaza = plaza;
        this.frozen = frozen;
        this.balance = balance;
    }

    @EventHandler(priority = EventPriority.HIGHEST, ignoreCancelled = true)
    public void onJump(PlayerJumpEvent event) {
        var player = event.getPlayer();
        if (!player.isSneaking()) return;
        // Paper also sees upward motion at a ledge. Require the actual key combination.
        var input = player.getCurrentInput();
        if (!input.isJump()
                || !input.isSneak()
                || !plaza.equals(player.getWorld().getUID())
                || player.isDead()
                || player.getGameMode() == GameMode.SPECTATOR
                || player.isFlying()
                || player.isGliding()
                || player.isInsideVehicle()
                || player.isInWater()
                || player.isSwimming()
                || player.isClimbing()
                || frozen.test(player.getUniqueId())) return;

        player.setFallDistance(0);
        player.setVelocity(velocity(balance.get(), event.getTo().getYaw()));
    }

    static Vector velocity(Balance balance, float yaw) {
        double up = speed(balance, "lobby.super_jump.vertical", 1.31);
        double forward = speed(balance, "lobby.super_jump.forward", .19);
        double angle = Math.toRadians(yaw);
        return new Vector(-Math.sin(angle) * forward, up, Math.cos(angle) * forward);
    }

    private static double speed(Balance balance, String path, double fallback) {
        double speed = balance.number(path, fallback);
        return speed >= 0 && speed <= 3.89 ? speed : fallback;
    }
}
