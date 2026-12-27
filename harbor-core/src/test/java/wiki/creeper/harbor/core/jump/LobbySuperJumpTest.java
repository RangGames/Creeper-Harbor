package wiki.creeper.harbor.core.jump;

import static org.junit.jupiter.api.Assertions.*;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.bukkit.GameMode;
import org.bukkit.Input;
import org.bukkit.Location;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.util.Vector;
import org.junit.jupiter.api.Test;
import wiki.creeper.harbor.common.content.type.Balance;

class LobbySuperJumpTest {
    private static final Balance DEFAULTS = Balance.of(Map.of());

    @Test
    void reachesThePlazaHeightWithASmallForwardPush() {
        var v = LobbySuperJump.velocity(DEFAULTS, 0);
        // The first vanilla jump step is already on its way when the server sees takeoff.
        double y = .42, peak = y, z = 0, dy = v.getY(), dz = v.getZ();
        for (int i = 0; i < 100 && y > 0; i++) {
            y += dy;
            z += dz;
            peak = Math.max(peak, y);
            dy = (dy - .08) * .98;
            dz *= .91;
        }
        assertTrue(y <= 0);
        assertEquals(10, peak, .1);
        assertEquals(2, z, .05);
    }

    @Test
    void followsYawAndKeepsTheSameLiftInEveryDirection() {
        var custom =
                Balance.of(
                        Map.of(
                                "lobby.super_jump.vertical",
                                "1.1",
                                "lobby.super_jump.forward",
                                "0.5"));
        for (int yaw = -360; yaw <= 360; yaw += 15) {
            var v = LobbySuperJump.velocity(custom, yaw);
            assertEquals(1.1, v.getY(), 1e-9);
            assertEquals(.5, Math.hypot(v.getX(), v.getZ()), 1e-9);
        }
        assertEquals(-.5, LobbySuperJump.velocity(custom, 90).getX(), 1e-9);
        assertEquals(.5, LobbySuperJump.velocity(custom, -90).getX(), 1e-9);
        assertEquals(-.5, LobbySuperJump.velocity(custom, 180).getZ(), 1e-9);
    }

    @Test
    void rejectsNonFiniteAndOutOfRangeVelocities() {
        for (String invalid : new String[] {"NaN", "Infinity", "-0.01", "4", "bad"}) {
            var data =
                    Balance.of(
                            Map.of(
                                    "lobby.super_jump.vertical",
                                    invalid,
                                    "lobby.super_jump.forward",
                                    invalid));
            assertEquals(LobbySuperJump.velocity(DEFAULTS, 40), LobbySuperJump.velocity(data, 40));
        }
    }

    @Test
    void onlyAcceptedGroundJumpsWithBothKeysInThePlazaGetAnImpulse() {
        UUID plaza = UUID.randomUUID();
        var balance = Balance.of(Map.of());
        var handler = new LobbySuperJump(plaza, id -> false, () -> balance);
        var frozen = new LobbySuperJump(plaza, id -> true, () -> balance);
        var impulses = new java.util.ArrayList<Vector>();

        jump(handler, plaza, true, false, impulses);
        jump(handler, plaza, false, true, impulses);
        jump(handler, UUID.randomUUID(), true, true, impulses);
        jump(frozen, plaza, true, true, impulses);
        assertTrue(impulses.isEmpty());

        jump(handler, plaza, true, true, impulses);
        assertEquals(List.of(LobbySuperJump.velocity(balance, 90)), impulses);
    }

    private static void jump(
            LobbySuperJump handler,
            UUID world,
            boolean sneak,
            boolean jump,
            List<Vector> impulses) {
        World level = stub(World.class, (o, method, args) -> world);
        Input input =
                stub(
                        Input.class,
                        (o, method, args) ->
                                switch (method.getName()) {
                                    case "isJump" -> jump;
                                    case "isSneak" -> sneak;
                                    default -> throw new AssertionError(method);
                                });
        Player player =
                stub(
                        Player.class,
                        (o, method, args) ->
                                switch (method.getName()) {
                                    case "getCurrentInput" -> input;
                                    case "getWorld" -> level;
                                    case "isSneaking" -> sneak;
                                    case "getUniqueId" -> UUID.randomUUID();
                                    case "getGameMode" -> GameMode.SURVIVAL;
                                    case "isDead",
                                            "isFlying",
                                            "isGliding",
                                            "isInsideVehicle",
                                            "isInWater",
                                            "isSwimming",
                                            "isClimbing" ->
                                            false;
                                    case "setFallDistance" -> null;
                                    case "setVelocity" -> {
                                        impulses.add((Vector) args[0]);
                                        yield null;
                                    }
                                    default -> throw new AssertionError(method);
                                });
        var from = new Location(level, 0, 100, 0);
        var to = new Location(level, 0, 100.42, 0, 90, 90);
        handler.onJump(new PlayerJumpEvent(player, from, to));
    }

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
