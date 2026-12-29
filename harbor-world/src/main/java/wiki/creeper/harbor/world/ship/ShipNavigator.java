package wiki.creeper.harbor.world.ship;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.sound.Sound;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.minecraft.network.protocol.game.ClientboundSetEntityMotionPacket;
import net.minecraft.world.phys.Vec3;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.block.Block;
import org.bukkit.craftbukkit.entity.CraftPlayer;
import org.bukkit.entity.Boat;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.vehicle.VehicleEnterEvent;
import org.bukkit.event.vehicle.VehicleMoveEvent;
import org.bukkit.util.Vector;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.core.api.RigInstance;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.SeaEventService;
import wiki.creeper.harbor.world.api.ShipFlag;
import wiki.creeper.harbor.world.api.ShipState;
import wiki.creeper.harbor.world.api.event.ShipWreckedEvent;
import wiki.creeper.harbor.world.content.SeaEventDef;
import wiki.creeper.harbor.world.content.ShipDef;
import wiki.creeper.harbor.world.region.RegionManager;
import wiki.creeper.harbor.world.region.WorldIndex;

/**
 * Sailing. Every tick: speed correction, decoration following, sailing sound and icebreaking
 * (restoring melted ice); every second: storm durability damage and wrecking; also blocks entry
 * into storm waters and fixes the decoration seat on boarding. Main thread only.
 */
final class ShipNavigator {

    private static final Set<Material> ICE =
            Set.of(
                    Material.ICE,
                    Material.PACKED_ICE,
                    Material.BLUE_ICE,
                    Material.FROSTED_ICE,
                    Material.BRITTLE_ICE);

    // Ship sounds ('15. sound' 4.4)
    private static final String HULL_HIT = "harbor:ship.hull_hit";

    /** Sailing sound plays only when moving at least this speed (blocks/tick) (proposed value). */
    private static final double ENGINE_MIN_SPEED = 0.05;

    private record Melt(Location at, Material type, long restoreAt) {}

    private final WorldKit kit;
    private final RegionManager regions;
    private final ShipFleet fleet;
    private final ShipFx fx;
    final MarineTrade trade;
    private @Nullable SeaEventService seaEvents;
    private final Deque<Melt> melted = new ArrayDeque<>();

    ShipNavigator(WorldKit kit, RegionManager regions, ShipFleet fleet) {
        this.kit = kit;
        this.regions = regions;
        this.fleet = fleet;
        this.fx = new ShipFx(kit, fleet);
        trade = new MarineTrade(kit, regions, fleet);
    }

    /** Plugin shutdown: turns the sailing gauges off. */
    void clearFx() {
        fx.clearAll();
    }

    void seaEvents(SeaEventService service) {
        this.seaEvents = service;
    }

    /** Server shutdown: restores all melted ice. */
    void restoreAll() {
        while (!melted.isEmpty()) {
            Melt m = melted.poll();
            Block block = m.at().getBlock();
            if (block.getType() == Material.WATER) block.setType(m.type(), false);
        }
    }

    // ------------------------------------------------------------------ speed and storms

    double speed(Player driver, Afloat a) {
        return speed(driver, a, storm(WorldKit.loc(a.boat)));
    }

    private double speed(Player driver, Afloat a, Optional<SeaEventDef.Storm> s) {
        Optional<ShipDef> def = fleet.def(a.row.type());
        double base = def.map(d -> ShipMath.baseSpeed(d, a.row.upgrades())).orElse(1.0);
        double storm = 1;
        if (s.isPresent() && kit.stat(driver, "feature_storm_sailing", 0) < 1) {
            storm = s.get().speedMult();
        }
        return ShipMath.speed(
                base, kit.stat(driver, "boat_speed", 1.0), storm * (1 + a.passage.effect));
    }

    private Optional<SeaEventDef.Storm> storm(Location at) {
        SeaEventService events = seaEvents;
        if (events == null) {
            return Optional.empty();
        }
        return events.stormAt(at)
                .flatMap(e -> kit.api().content().snapshot().get(SeaEventDef.TYPE, e.eventId()))
                .map(SeaEventDef::storm);
    }

    static ClientboundSetEntityMotionPacket cruisePacket(
            int boatId, double dx, double dz, double speed, double vertical) {
        return new ClientboundSetEntityMotionPacket(
                boatId, new Vec3(dx * speed, vertical, dz * speed));
    }

    // ------------------------------------------------------------------ tick

    void tick() {
        double accel = kit.balance().boatAcceleration();
        for (Afloat a : fleet.afloatList()) {
            if (!a.boat.isValid()) {
                var _ =
                        fleet.recall(
                                a,
                                a.row.state() == ShipState.WRECKED
                                        ? ShipState.WRECKED
                                        : ShipState.STORED);
                continue;
            }
            a.ticks++;
            RigInstance rig = a.rig;
            if (rig != null && a.follow) {
                Location at = WorldKit.loc(a.boat);
                rig.moveTo(at, 1);
                rig.setHeading(at.getYaw(), 0);
            }
            Location pos = WorldKit.loc(a.boat);
            ShipFx.motion(a, pos);
            var weather = storm(pos);
            boolean inStorm = weather.isPresent();
            Player driver = helm(a);
            boolean water =
                    driver != null
                            && (a.boat.isInWater()
                                    || pos.clone().subtract(0, 0.4, 0).getBlock().getType()
                                            == Material.WATER);
            if (driver == null) a.passage.reset();
            else if (a.ticks % 10 == 0) {
                if (water) a.passage.sample(kit, trade, fleet, a, driver, pos);
                else a.passage.reset();
            }
            var input = driver == null ? null : driver.getCurrentInput();
            boolean forward = input != null && input.isForward();
            double mult =
                    driver != null
                            ? speed(driver, a, weather)
                            : fleet.def(a.row.type())
                                    .map(d -> ShipMath.baseSpeed(d, a.row.upgrades()))
                                    .orElse(1.0);
            if (driver == null) {
                a.cruise.reset();
                engineSound(a, false);
            } else {
                engineSound(a, ShipFx.speed(a) >= ENGINE_MIN_SPEED);
                a.passage.warn(driver, pos, a.ticks);
                boolean straight =
                        water
                                && input != null
                                && forward
                                && !input.isBackward()
                                && !input.isLeft()
                                && !input.isRight()
                                && Math.abs(a.yawRate) < 1;
                double yaw = Math.toRadians(pos.getYaw());
                double dx = -Math.sin(yaw), dz = Math.cos(yaw);
                double along = dx * a.vx + dz * a.vz;
                double across = dz * a.vx - dx * a.vz;
                double cruise =
                        a.cruise.update(
                                straight && Math.abs(across) < accel,
                                a.lastStep > 0,
                                inStorm,
                                along,
                                accel,
                                mult);
                mult *= a.cruise.bonus();
                if (a.ticks % 20 == 0 && straight && a.ticks >= 15 && !a.passage.encounter) {
                    kit.actionBar(
                            driver,
                            "world.yard.knots",
                            net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed(
                                    "speed",
                                    String.format(
                                            java.util.Locale.ROOT, "%.1f", ShipFx.speed(a) * 20)),
                            net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.unparsed(
                                    "boost", Integer.toString(a.cruise.boostPercent())));
                }
                if (cruise > 0) {
                    // The server clears client-driven boat motion during its entity tick.
                    // Bukkit setVelocity marks that later zero for sync, repeatedly braking the
                    // driver. Send an immutable snapshot without marking the boat for sync.
                    var packet =
                            cruisePacket(
                                    a.boat.getEntityId(),
                                    dx,
                                    dz,
                                    cruise,
                                    a.boat.getVelocity().getY());
                    ((CraftPlayer) driver).getHandle().connection.send(packet);
                }
                if (a.ticks % 2 == 0) {
                    breakIce(a);
                }
            }
            fx.tick(a, driver, forward, mult, inStorm);
        }
        fx.endTick();
        long now = System.currentTimeMillis();
        while (!melted.isEmpty() && melted.peek().restoreAt() <= now) {
            Melt m = melted.poll();
            Block block = m.at().getBlock();
            if (block.getType() != Material.WATER) continue;
            if (!hasBoatAt(m.at())) {
                block.setType(m.type(), false);
            } else {
                melted.add(new Melt(m.at(), m.type(), now + 5_000));
            }
        }
    }

    /**
     * The crew member at the helm (first passenger), or null. Someone else who slid into the
     * driver's seat after the owner got off is put off the boat: nobody may drive someone else's
     * boat.
     */
    private @Nullable Player helm(Afloat a) {
        List<Entity> passengers = a.boat.getPassengers();
        if (passengers.isEmpty() || !(passengers.getFirst() instanceof Player driver)) {
            return null;
        }
        if (!crew(a, driver)) {
            a.boat.removePassenger(driver);
            kit.actionBar(driver, "world.ship.not_crew");
            return null;
        }
        return driver;
    }

    /**
     * Turns the looping sailing sound on and off. It follows the boat and is heard by nearby
     * players.
     */
    private void engineSound(Afloat a, boolean on) {
        if (on && !a.engine.active()) {
            Optional<ShipDef> def = fleet.def(a.row.type());
            String key = def.map(ShipDef::engineSound).orElse(ShipDef.ENGINE_LOOP);
            float pitch = (float) def.map(ShipDef::enginePitch).orElse(1.0).doubleValue();
            a.engine =
                    HarborSounds.loopFrom(
                            kit.tasks(),
                            a.boat,
                            key,
                            HarborSounds.Options.DEFAULT
                                    .withSource(Sound.Source.NEUTRAL)
                                    .withPitch(pitch));
        } else if (!on && a.engine.active()) {
            a.engine.stop();
            a.engine = HarborSounds.Loop.NONE;
        }
    }

    private boolean hasBoatAt(Location at) {
        World world = at.getWorld();
        return world != null
                && !world.getNearbyEntitiesByType(Boat.class, at.clone().add(0.5, 0.5, 0.5), 1.5)
                        .isEmpty();
    }

    private void breakIce(Afloat a) {
        Optional<ShipDef> def = fleet.def(a.row.type());
        if (def.isEmpty() || !def.get().has(ShipFlag.ICE_BREAK)) {
            return;
        }
        Location at = WorldKit.loc(a.boat);
        Optional<WorldIndex.Entry> region = regions.entryAt(at);
        if (region.isEmpty()) {
            return;
        }
        String iceArea = region.get().ext().iceArea();
        if (iceArea == null) {
            return;
        }
        Vector forward = at.getDirection().setY(0);
        if (forward.lengthSquared() < 1e-6) {
            return;
        }
        forward.normalize();
        long restore = System.currentTimeMillis() + kit.balance().iceRestoreSeconds() * 1000L;
        World world = a.boat.getWorld();
        WorldIndex.Entry entry = region.get();
        IceChannel.ahead(
                at.getX(),
                at.getZ(),
                forward.getX(),
                forward.getZ(),
                (x, z) -> {
                    if (!entry.inArea(iceArea, x + 0.5, at.getY(), z + 0.5)) return;
                    for (int dy = -1; dy <= 0; dy++) {
                        Block block = world.getBlockAt(x, at.getBlockY() + dy, z);
                        Material type = block.getType();
                        if (!ICE.contains(type)) continue;
                        // Physics beside blue ice would refreeze the channel immediately.
                        // Restoring an edge can also freeze the water under a stationary boat.
                        block.setType(Material.WATER, false);
                        melted.add(new Melt(block.getLocation(), type, restore));
                    }
                });
    }

    /** Every second: storm durability damage. */
    void slowTick() {
        for (Afloat a : fleet.afloatList()) {
            if (!a.boat.isValid()) {
                continue;
            }
            Optional<SeaEventDef.Storm> storm = storm(WorldKit.loc(a.boat));
            if (storm.isEmpty() || a.ticks / 20 % Math.max(1, storm.get().intervalSeconds()) != 0) {
                continue;
            }
            Player owner = Bukkit.getPlayer(a.row.owner());
            double mult = owner == null ? 1.0 : kit.stat(owner, "boat_damage", 1.0);
            a.damage += ShipMath.stormDamage(storm.get().damage(), mult);
            int whole = (int) Math.floor(a.damage);
            if (whole <= 0) {
                continue;
            }
            a.damage -= whole;
            HarborSounds.playAt(WorldKit.loc(a.boat), HULL_HIT);
            int next = Math.max(0, a.row.durability() - whole);
            a.row = a.row.withDurability(next, ShipState.AFLOAT);
            fleet.replace(a.row);
            if (next <= 0) {
                wreck(a);
            } else {
                var _ = fleet.saveState(a.row);
                if (owner == null || !a.boat.getPassengers().contains(owner)) continue;
                kit.actionBar(
                        owner,
                        "world.ship.storm_damage",
                        Placeholder.unparsed("durability", String.valueOf(next)),
                        Placeholder.unparsed(
                                "max", String.valueOf(fleet.info(a.row).maxDurability())));
            }
        }
    }

    private void wreck(Afloat a) {
        for (Entity p : a.boat.getPassengers()) {
            if (p instanceof Player player) {
                kit.send(player, "world.ship.wrecked");
            }
        }
        var _ = fleet.recall(a, ShipState.WRECKED);
        Player owner = Bukkit.getPlayer(a.row.owner());
        if (owner != null) {
            Bukkit.getPluginManager()
                    .callEvent(
                            new ShipWreckedEvent(
                                    owner, fleet.info(a.row.withDurability(0, ShipState.WRECKED))));
        }
    }

    // ------------------------------------------------------------------ events

    /** Blocks entry into storm waters (unless it is an ocean explorer). */
    void onVehicleMove(VehicleMoveEvent event) {
        Long id = fleet.shipIdOf(event.getVehicle().getUniqueId());
        if (id == null) {
            return;
        }
        Afloat a = fleet.afloat(id);
        if (a == null || fleet.def(a.row.type()).map(d -> d.has(ShipFlag.STORM)).orElse(false)) {
            return;
        }
        if (storm(event.getTo()).isPresent() && storm(event.getFrom()).isEmpty()) {
            Location back = event.getFrom().clone();
            var _ = a.boat.teleport(back);
            var _ = kit.tasks().later(1, () -> a.boat.setVelocity(new Vector()));
            for (Entity p : a.boat.getPassengers()) {
                if (p instanceof Player player) {
                    kit.actionBar(player, "world.ship.storm_blocked");
                }
            }
        }
    }

    /** The owner or a member of the owner's party (owner only without a party implementation). */
    private boolean crew(Afloat a, Player player) {
        UUID owner = a.row.owner();
        UUID uuid = player.getUniqueId();
        return owner.equals(uuid)
                || kit.api().parties().map(p -> p.sameParty(owner, uuid)).orElse(false);
    }

    /**
     * The driver's seat (first player passenger) is for the owner and party members only. Once a
     * crew member is aboard, anyone may take the remaining seats.
     */
    void onBoard(VehicleEnterEvent event) {
        Long id = fleet.shipIdOf(event.getVehicle().getUniqueId());
        if (id == null || !(event.getEntered() instanceof Player player)) {
            return;
        }
        Afloat a = fleet.afloat(id);
        if (a == null || crew(a, player)) {
            return;
        }
        boolean driverSeatFree =
                a.boat.getPassengers().stream().noneMatch(e -> e instanceof Player);
        if (driverSeatFree) {
            event.setCancelled(true);
            kit.actionBar(player, "world.ship.not_crew");
        }
    }

    /**
     * Boarding a ship whose only free seat is taken by its decoration (a chest boat seats one): the
     * crew is seated by force, then {@link #onEnter} moves the decoration behind them. Sneaking
     * keeps the vanilla action (a chest boat opens its cargo).
     */
    void onInteract(PlayerInteractEntityEvent event) {
        Player player = event.getPlayer();
        if (player.isSneaking() || player.getVehicle() != null) return;
        Entity clicked = event.getRightClicked();
        Long id = fleet.shipIdOf(clicked.getUniqueId());
        boolean deckClick = id == null;
        if (id == null) {
            if (!(clicked instanceof org.bukkit.entity.Shulker)
                    || !clicked.getScoreboardTags().contains("harbor_explorer_deck")) return;
            for (Afloat ship : fleet.afloatList()) {
                if (ship.deck != null && ship.deck.owns(clicked)) {
                    id = ship.row.shipId();
                    break;
                }
            }
            if (id == null) return;
            event.setCancelled(true);
            if (event.getHand() != org.bukkit.inventory.EquipmentSlot.HAND) return;
        }
        Afloat a = fleet.afloat(id);
        RigInstance rig = a == null ? null : a.rig;
        if (a == null || rig == null) {
            return;
        }
        List<Entity> passengers = a.boat.getPassengers();
        int seats = a.boat instanceof ChestBoat ? 1 : 2;
        long riders = passengers.stream().filter(e -> !e.equals(rig.root())).count();
        if ((!deckClick && passengers.size() < seats) || riders >= seats) {
            return; // vanilla boarding works, or the boat is really full
        }
        event.setCancelled(true);
        if (passengers.stream().noneMatch(e -> e instanceof Player) && !crew(a, player)) {
            kit.actionBar(player, "world.ship.not_crew");
            return;
        }
        var _ = a.boat.addPassenger(player);
    }

    void onEnter(VehicleEnterEvent event) {
        Long id = fleet.shipIdOf(event.getVehicle().getUniqueId());
        if (id == null || !(event.getEntered() instanceof Player)) {
            return;
        }
        Afloat a = fleet.afloat(id);
        RigInstance rig = a == null ? null : a.rig;
        if (a == null || rig == null || a.follow) {
            return;
        }
        if (a.deck != null && event.getEntered() instanceof Player driver) {
            a.deck.hideFrom(driver);
        }
        // The first passenger is the driver, so dismount the decoration and remount it into the
        // second
        // seat
        rig.dismount();
        var _ =
                kit.tasks()
                        .later(
                                1,
                                () -> {
                                    if (rig.isValid() && a.boat.isValid()) {
                                        rig.mount(a.boat);
                                    }
                                });
    }
}
