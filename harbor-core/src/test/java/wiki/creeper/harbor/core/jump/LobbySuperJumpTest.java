package wiki.creeper.harbor.core.jump;

import static org.junit.jupiter.api.Assertions.*;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import io.papermc.paper.block.fluid.FluidData;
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
import org.bukkit.event.player.PlayerInputEvent;
import org.bukkit.event.player.PlayerQuitEvent;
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

    @Test
    void waterLiftCompensatesForDragWithoutUnboundedVelocity() {
        for (boolean sprinting : new boolean[] {false, true}) {
            for (int i = 1; i <= 100; i++) {
                double depth = i / 10.0;
                double speed = LobbySuperJump.waterLift(1.31, depth, sprinting);
                assertTrue(speed > 1.31 && speed < 3.9);
                double y = 0;
                while (speed > 0) {
                    boolean wet = y < depth;
                    y += speed;
                    speed = wet ? speed * (sprinting ? .90 : .80) - .005 : (speed - .08) * .98;
                }
                assertEquals(10, y - depth, 2);
            }
        }
        assertEquals(0, LobbySuperJump.waterLift(0, 10, false));
        assertEquals(3.89, LobbySuperJump.waterLift(3.8, 10, false));
    }

    @Test
    void waterUsesTheNewCombinationOnceIncludingWhenSneakIsPressedLast() {
        var swim = new Swimmer();
        var handler = new LobbySuperJump(swim.world, id -> false, () -> DEFAULTS);
        swim.press(handler, false, true);
        assertTrue(swim.impulses.isEmpty());
        swim.press(handler, true, true);
        assertEquals(1, swim.impulses.size());
        assertTrue(swim.impulses.getFirst().getY() > 1.31);
        swim.wet = false;
        swim.ground(handler);
        assertEquals(1, swim.impulses.size());
        swim.wet = true;
        swim.tick += 20;
        swim.press(handler, true, true);
        assertEquals(1, swim.impulses.size());
        swim.press(handler, true, false);
        swim.feet = 95;
        swim.press(handler, true, true);
        assertEquals(2, swim.impulses.size());
        assertTrue(swim.impulses.getLast().getY() > swim.impulses.getFirst().getY());
        swim.press(handler, true, false);
        swim.press(handler, true, true);
        assertEquals(2, swim.impulses.size());
        handler.onQuit(
                new PlayerQuitEvent(
                        swim.player,
                        (net.kyori.adventure.text.Component) null,
                        PlayerQuitEvent.QuitReason.DISCONNECTED));
        swim.press(handler, true, false);
        swim.press(handler, true, true);
        assertEquals(3, swim.impulses.size());
    }

    @Test
    void waterPathCannotTriggerOnLandInOtherWorldsOrDuringHandoff() {
        var swim = new Swimmer();
        swim.press(new LobbySuperJump(UUID.randomUUID(), id -> false, () -> DEFAULTS), true, true);
        swim.press(new LobbySuperJump(swim.world, id -> true, () -> DEFAULTS), false, false);
        swim.press(new LobbySuperJump(swim.world, id -> true, () -> DEFAULTS), true, true);
        swim.wet = false;
        var handler = new LobbySuperJump(swim.world, id -> false, () -> DEFAULTS);
        swim.press(handler, true, false);
        swim.press(handler, true, true);
        assertTrue(swim.impulses.isEmpty());
    }

    private static void jump(
            LobbySuperJump handler,
            UUID world,
            boolean sneak,
            boolean jump,
            List<Vector> impulses) {
        var person = new Swimmer();
        person.world = world;
        person.wet = false;
        person.input = keys(sneak, jump);
        person.ground(handler);
        impulses.addAll(person.impulses);
    }

    private static Input keys(boolean sneak, boolean jump) {
        return stub(
                Input.class,
                (o, method, args) ->
                        switch (method.getName()) {
                            case "isJump" -> jump;
                            case "isSneak" -> sneak;
                            default -> throw new AssertionError(method);
                        });
    }

    private static final class Swimmer {
        final UUID id = UUID.randomUUID();
        UUID world = UUID.randomUUID();
        Input input = keys(false, false);
        int tick = 100;
        boolean wet = true;
        double feet = 99.6;
        final List<Vector> impulses = new java.util.ArrayList<>();
        final World level =
                stub(
                        World.class,
                        (o, method, args) ->
                                switch (method.getName()) {
                                    case "getUID" -> world;
                                    case "getMaxHeight" -> 320;
                                    case "getFluidData" ->
                                            stub(
                                                    FluidData.class,
                                                    (f, m, a) -> ((int) args[1]) < 100 ? 8 : 0);
                                    default -> throw new AssertionError(method);
                                });
        final Player player =
                stub(
                        Player.class,
                        (o, method, args) ->
                                switch (method.getName()) {
                                    case "getCurrentInput" -> input;
                                    case "getWorld" -> level;
                                    case "isSneaking" -> input.isSneak();
                                    case "getUniqueId" -> id;
                                    case "getGameMode" -> GameMode.SURVIVAL;
                                    case "getTicksLived" -> tick;
                                    case "isInWater", "isSwimming" -> wet;
                                    case "getYaw" -> 90f;
                                    case "getX", "getZ" -> 0.0;
                                    case "getY" -> feet;
                                    case "isDead",
                                            "isFlying",
                                            "isGliding",
                                            "isInsideVehicle",
                                            "isSprinting",
                                            "isClimbing" ->
                                            false;
                                    case "setFallDistance" -> null;
                                    case "setVelocity" -> {
                                        impulses.add((Vector) args[0]);
                                        yield null;
                                    }
                                    default -> throw new AssertionError(method);
                                });

        void press(LobbySuperJump handler, boolean sneak, boolean jump) {
            Input next = keys(sneak, jump);
            handler.onInput(new PlayerInputEvent(player, next));
            input = next;
        }

        void ground(LobbySuperJump handler) {
            var from = new Location(level, 0, 100, 0);
            var to = new Location(level, 0, 100.42, 0, 90, 90);
            handler.onJump(new PlayerJumpEvent(player, from, to));
        }
    }

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
