package wiki.creeper.harbor.core.jump;

import static org.junit.jupiter.api.Assertions.*;

import com.destroystokyo.paper.event.player.PlayerJumpEvent;
import com.destroystokyo.paper.event.server.ServerTickEndEvent;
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

    private static Vector aim(float yaw, float pitch) {
        return new Location(null, 0, 0, 0, yaw, pitch).getDirection();
    }

    private static double peak(Vector v) {
        // The first vanilla jump step is already on its way when the server sees takeoff.
        double y = .42, peak = y, dy = v.getY();
        for (int i = 0; i < 100 && y > 0; i++) {
            y += dy;
            peak = Math.max(peak, y);
            dy = (dy - .08) * .98;
        }
        assertTrue(y <= 0);
        return peak;
    }

    @Test
    void restoresLiftAtEyeLevelAndGainsHeightWhenLookingUp() {
        for (int pitch : new int[] {0, 15, 30}) {
            assertEquals(15, peak(LobbySuperJump.waterVelocity(DEFAULTS, aim(0, pitch))), .1);
        }
        var up = LobbySuperJump.waterVelocity(DEFAULTS, aim(0, -90));
        assertEquals(20, peak(up), .1);
        assertEquals(0, up.getZ(), 1e-9);
    }

    @Test
    void keepsHorizontalTravelAndSteepDivesInEveryDirection() {
        for (int yaw = -180; yaw < 180; yaw += 15) {
            double previous = Double.POSITIVE_INFINITY;
            for (int pitch = -90; pitch <= 90; pitch++) {
                var direction = aim(yaw, pitch);
                var v = LobbySuperJump.waterVelocity(DEFAULTS, direction);
                assertEquals(1.31 * direction.getX(), v.getX(), 1e-9);
                assertEquals(1.31 * direction.getZ(), v.getZ(), 1e-9);
                assertTrue(v.getY() <= previous + 1e-9);
                if (pitch >= 45) assertEquals(1.31 * direction.getY(), v.getY(), 1e-9);
                previous = v.getY();
            }
        }
    }

    @Test
    void transitionsGraduallyFromLiftToDive() {
        var shallow = LobbySuperJump.waterVelocity(DEFAULTS, aim(0, 35));
        var steep = LobbySuperJump.waterVelocity(DEFAULTS, aim(0, 42));
        assertTrue(shallow.getY() > 0 && shallow.getY() < 1.665);
        assertTrue(steep.getY() < 0 && steep.getY() > -1.31 / Math.sqrt(2));
    }

    @Test
    void allowsIndependentHorizontalAndVerticalTuning() {
        var custom =
                Balance.of(
                        Map.of(
                                "lobby.super_jump.vertical", "1.1",
                                "lobby.super_jump.level_lift", "0.7",
                                "lobby.super_jump.forward", "0.5"));
        assertEquals(.7, LobbySuperJump.waterVelocity(custom, aim(0, 0)).getY(), 1e-9);
        assertEquals(1.1, LobbySuperJump.waterVelocity(custom, aim(0, -90)).getY(), 1e-9);
        var v = LobbySuperJump.waterVelocity(custom, aim(-90, -30));
        assertEquals(.5 * Math.cos(Math.toRadians(30)), v.getX(), 1e-9);
        assertEquals(.9, v.getY(), 1e-9);
        assertEquals(0, v.getZ(), 1e-9);
    }

    @Test
    void rejectsNonFiniteAndOutOfRangeVelocities() {
        for (String invalid : new String[] {"NaN", "Infinity", "-0.01", "4", "bad"}) {
            var data =
                    Balance.of(
                            Map.of(
                                    "lobby.super_jump.vertical",
                                    invalid,
                                    "lobby.super_jump.level_lift",
                                    invalid,
                                    "lobby.super_jump.forward",
                                    invalid));
            assertEquals(
                    LobbySuperJump.waterVelocity(DEFAULTS, aim(40, -30)),
                    LobbySuperJump.waterVelocity(data, aim(40, -30)));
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
        assertEquals(List.of(new Vector(-1.8, 0, 0)), impulses);
    }

    @Test
    void groundLaunchUsesTheTakeoffPitchAndYawEvenWhenAimingDown() {
        var person = new Swimmer();
        person.wet = false;
        person.input = keys(true, true);
        person.pitch = 45;
        person.yaw = -45;
        person.ground(new LobbySuperJump(person.world, id -> false, () -> DEFAULTS));
        var v = person.impulses.getFirst();
        assertEquals(1.8 / 2, v.getX(), 1e-9);
        assertEquals(-1.8 / Math.sqrt(2), v.getY(), 1e-9);
        assertEquals(1.8 / 2, v.getZ(), 1e-9);
    }

    @Test
    void groundDashAddsLookImpulseOnceWithoutReplacingMomentum() {
        for (int pitch : new int[] {-90, -30, 0, 30, 90}) {
            var person = new Swimmer();
            person.wet = false;
            person.input = keys(true, true);
            person.pitch = pitch;
            person.motion = new Vector(.11, .07, -.2);
            var handler = new LobbySuperJump(person.world, id -> false, () -> DEFAULTS);
            person.takeOff(handler);
            assertEquals(
                    List.of(new Vector(.11, .07, -.2).add(aim(person.yaw, pitch).multiply(1.8))),
                    person.impulses);
            person.endTick(handler);
            assertEquals(1, person.impulses.size());
        }
    }

    @Test
    void discardsPendingLaunchesOnWorldChangeOrQuit() {
        var person = new Swimmer();
        UUID plaza = person.world;
        var handler = new LobbySuperJump(plaza, id -> false, () -> DEFAULTS);
        handler.onInput(new PlayerInputEvent(person.player, keys(true, true)));
        person.world = UUID.randomUUID();
        person.endTick(handler);
        person.world = plaza;
        handler.onInput(new PlayerInputEvent(person.player, keys(true, true)));
        person.quit(handler);
        person.endTick(handler);
        assertTrue(person.impulses.isEmpty());
    }

    @Test
    void waterOnlyCompensatesLiftAndLeavesDivesUnchanged() {
        for (int pitch : new int[] {-90, -45, 0, 25, 35, 45, 90}) {
            var swim = new Swimmer();
            swim.feet = 90;
            swim.pitch = pitch;
            swim.yaw = 135;
            swim.press(new LobbySuperJump(swim.world, id -> false, () -> DEFAULTS), true, true);
            var v = swim.impulses.getFirst();
            var dry = LobbySuperJump.waterVelocity(DEFAULTS, aim(swim.yaw, pitch));
            assertEquals(dry.getX(), v.getX(), 1e-9);
            assertEquals(dry.getZ(), v.getZ(), 1e-9);
            if (dry.getY() > 0) assertTrue(v.getY() > dry.getY() && v.getY() <= 3.89);
            else assertEquals(dry.getY(), v.getY(), 1e-9);
        }
    }

    @Test
    void waterLiftCompensatesForDragWithoutUnboundedVelocity() {
        for (boolean sprinting : new boolean[] {false, true}) {
            for (int i = 1; i <= 100; i++) {
                double depth = i / 10.0;
                double speed = LobbySuperJump.waterSpeed(1.665, depth, sprinting);
                assertTrue(speed > 1.665 && speed < 3.9);
                double y = 0;
                while (speed > 0) {
                    boolean wet = y < depth;
                    y += speed;
                    speed = wet ? speed * (sprinting ? .90 : .80) - .005 : (speed - .08) * .98;
                }
                assertEquals(15, y - depth, 2.1);
            }
        }
        assertEquals(0, LobbySuperJump.waterSpeed(0, 10, false));
        assertEquals(3.89, LobbySuperJump.waterSpeed(1.975, 10, false));
    }

    @Test
    void waterUsesTheNewCombinationOnceIncludingWhenSneakIsPressedLast() {
        var swim = new Swimmer();
        swim.pitch = -90;
        var handler = new LobbySuperJump(swim.world, id -> false, () -> DEFAULTS);
        swim.press(handler, false, true);
        assertTrue(swim.impulses.isEmpty());
        swim.press(handler, true, true);
        assertEquals(1, swim.impulses.size());
        assertTrue(swim.impulses.getFirst().getY() > 1.975);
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
        swim.quit(handler);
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
        Vector motion = new Vector();
        double feet = 99.6;
        float yaw = 90;
        float pitch;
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
                                    case "getVelocity" -> motion.clone();
                                    case "getCurrentInput" -> input;
                                    case "getWorld" -> level;
                                    case "isSneaking" -> input.isSneak();
                                    case "getUniqueId" -> id;
                                    case "getGameMode" -> GameMode.SURVIVAL;
                                    case "getTicksLived" -> tick;
                                    case "isInWater", "isSwimming" -> wet;
                                    case "getLocation" ->
                                            new Location(level, 0, feet, 0, yaw, pitch);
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
            endTick(handler);
        }

        void quit(LobbySuperJump handler) {
            handler.onQuit(
                    new PlayerQuitEvent(
                            player,
                            (net.kyori.adventure.text.Component) null,
                            PlayerQuitEvent.QuitReason.DISCONNECTED));
        }

        void endTick(LobbySuperJump handler) {
            handler.onTickEnd(new ServerTickEndEvent(tick, 0, 0));
        }

        void ground(LobbySuperJump handler) {
            takeOff(handler);
            endTick(handler);
        }

        void takeOff(LobbySuperJump handler) {
            var from = new Location(level, 0, 100, 0);
            var to = new Location(level, 0, 100.42, 0, yaw, pitch);
            handler.onJump(new PlayerJumpEvent(player, from, to));
        }
    }

    private static <T> T stub(Class<T> type, InvocationHandler handler) {
        return type.cast(
                Proxy.newProxyInstance(type.getClassLoader(), new Class<?>[] {type}, handler));
    }
}
