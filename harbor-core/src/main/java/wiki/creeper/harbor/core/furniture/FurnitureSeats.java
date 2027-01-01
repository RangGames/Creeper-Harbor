package wiki.creeper.harbor.core.furniture;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Interaction;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.entity.EntityDamageEvent;
import org.bukkit.event.entity.EntityDismountEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FurnitureDef;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.event.FurnitureSitEvent;
import wiki.creeper.harbor.core.api.event.FurnitureStandEvent;
import wiki.creeper.harbor.core.task.Tasks;

/**
 * Seats of furniture (proposed): sitting on chairs and benches, lying on beds.
 *
 * <ul>
 *   <li>A piece has {@link FurnitureDef#seats()} seats side by side, spread across its width (left
 *       to right as seen from the front). A click takes the free seat closest to the player
 *   <li>Sitting: the player rides an invisible seat entity (not saved), removed on dismount
 *   <li>Lying ({@link FurnitureDef#lie()}): the player rides a seat lowered into the bed so the
 *       camera is just above the mattress, and is made invisible with their equipment hidden from
 *       others. A Mannequin wearing the player's skin and armor lies on the mattress in the
 *       SLEEPING pose in their place. Sneaking gets up as with any seat
 * </ul>
 *
 * Players riding a seat take no suffocation damage: a lowered or low seat can put the eyes inside
 * the furniture's barrier blocks.
 */
final class FurnitureSeats implements Listener {

    @SuppressWarnings("deprecation") // Uses a fixed namespace without a plugin instance
    static final NamespacedKey SEAT = new NamespacedKey("harbor", "furniture_seat");

    /** Player PDC marker while lying, so a crash mid-lie cannot leave the player invisible. */
    @SuppressWarnings("deprecation")
    private static final NamespacedKey LYING = new NamespacedKey("harbor", "furniture_lying");

    /**
     * How far below the mattress top the lying player's seat entity sits (proposed value). A rider
     * stands 0.6 below the seat entity with eyes 1.62 above the feet, so this puts the camera about
     * 0.3 above the mattress.
     */
    private static final double LIE_DROP = 0.72;

    /** Height of the lying body above the mattress top (vanilla beds use 0.125). */
    private static final double LIE_BODY = 0.125;

    /** Half the length of a lying body: the body is centered on its seat (proposed value). */
    private static final double LIE_HALF_LENGTH = 0.9;

    private static final List<EquipmentSlot> PLAYER_SLOTS =
            List.of(
                    EquipmentSlot.HAND,
                    EquipmentSlot.OFF_HAND,
                    EquipmentSlot.FEET,
                    EquipmentSlot.LEGS,
                    EquipmentSlot.CHEST,
                    EquipmentSlot.HEAD);

    private final Function<HarborId, Optional<FurnitureDef>> defs;
    private final FurnitureMessages bar;
    private final Tasks tasks;

    /** Furniture (Interaction) UUID → seat entity UUID per seat index (null = free). */
    private final Map<UUID, @Nullable UUID[]> seats = new HashMap<>();

    // Store the boarding position only for high seats, keyed by the temporary seat entity.
    private final Map<UUID, Location> landings = new HashMap<>();

    /** Lying player → their Mannequin. */
    private final Map<UUID, UUID> lying = new HashMap<>();

    /** Sends a message key to a player's action bar. */
    interface FurnitureMessages {
        void send(Player player, String key);
    }

    FurnitureSeats(
            Function<HarborId, Optional<FurnitureDef>> defs, FurnitureMessages bar, Tasks tasks) {
        this.defs = defs;
        this.bar = bar;
        this.tasks = tasks;
    }

    // ------------------------------------------------------------------ Sitting and lying

    /** Seats the player on the free seat of the piece closest to them (or lays them on a bed). */
    void sit(Player player, Interaction box, FurnitureDef def) {
        Double height = def.seat();
        if (player.isInsideVehicle() || height == null) {
            return;
        }
        @Nullable UUID[] taken = seats.get(box.getUniqueId());
        if (taken == null || taken.length != def.seats()) {
            @Nullable UUID[] resized = new UUID[def.seats()];
            if (taken != null) {
                System.arraycopy(taken, 0, resized, 0, Math.min(taken.length, resized.length));
            }
            taken = resized;
            seats.put(box.getUniqueId(), taken);
        }
        Location base = FurnitureManager.placedAt(box);
        Location from = feet(player);
        int index = -1;
        double best = Double.MAX_VALUE;
        for (int i = 0; i < taken.length; i++) {
            UUID seatId = taken[i];
            Entity existing = seatId == null ? null : Bukkit.getEntity(seatId);
            if (existing != null && existing.isValid() && !existing.getPassengers().isEmpty()) {
                continue;
            }
            double d = seatSpot(base, def, i).distanceSquared(from);
            if (d < best) {
                best = d;
                index = i;
            }
        }
        if (index < 0) {
            bar.send(player, "furniture.seat_taken");
            return;
        }
        if (!new FurnitureSitEvent(player, base, def.id()).callEvent()) {
            return;
        }
        if (height > 3.0) {
            for (int y = def.solidCells(); y < Math.ceil(height + 2); y++) {
                Location check = base.clone().add(0, y, 0);
                if (check.getBlockY() >= player.getWorld().getMaxHeight()
                        || !check.getBlock().isPassable()) {
                    return;
                }
            }
        }
        UUID stale = taken[index];
        Entity old = stale == null ? null : Bukkit.getEntity(stale);
        if (old != null) {
            landings.remove(old.getUniqueId());
            old.remove();
        }
        FurnitureDef.Lie lie = def.lie();
        Location spot = seatSpot(base, def, index);
        float yaw = base.getYaw();
        Location at = spot.clone();
        if (lie == null) {
            at.setY(base.getY() + height);
        } else {
            yaw = lie == FurnitureDef.Lie.FRONT ? yaw : yaw + 180f;
            at.setY(base.getY() + height - LIE_DROP);
        }
        at.setYaw(yaw);
        String boxId = box.getUniqueId().toString();
        ItemDisplay seat =
                box.getWorld()
                        .spawn(
                                at,
                                ItemDisplay.class,
                                e -> {
                                    e.setPersistent(false);
                                    e.getPersistentDataContainer()
                                            .set(SEAT, PersistentDataType.STRING, boxId);
                                });
        taken[index] = seat.getUniqueId();
        if (lie == null) {
            // Sit down facing away from where the player was looking (they look at the seat to
            // click it, so they turn round to sit)
            Location look = feet(player);
            player.setRotation(look.getYaw() + 180f, look.getPitch());
        }
        if (!seat.addPassenger(player)) {
            free(seat.getUniqueId());
            seat.remove();
            return;
        }
        if (height > 3.0) {
            landings.put(seat.getUniqueId(), from);
        }
        if (lie != null && seat.getPassengers().contains(player)) {
            Location body = spot.clone();
            body.setY(base.getY() + height + LIE_BODY);
            lieDown(player, body, yaw);
        }
    }

    /**
     * Seat position (floor height) of seat {@code index}: seats are spread evenly along the piece's
     * left-right axis, centered on the piece.
     */
    static Location seatSpot(Location base, FurnitureDef def, int index) {
        double offset = (index - (def.seats() - 1) / 2.0) * def.seatSpacing();
        double yaw = Math.toRadians(base.getYaw());
        // Facing (-sin, cos); its left-right axis is (cos, sin)
        return base.clone().add(Math.cos(yaw) * offset, 0, Math.sin(yaw) * offset);
    }

    /**
     * Replaces the player's body with a sleeping Mannequin whose head points toward {@code
     * headYaw}, centered on {@code center}.
     */
    private void lieDown(Player player, Location center, float headYaw) {
        double rad = Math.toRadians(headYaw);
        // Direction of headYaw is (-sin, cos); the Mannequin's position is its feet
        Location feetAt =
                center.clone()
                        .add(Math.sin(rad) * LIE_HALF_LENGTH, 0, -Math.cos(rad) * LIE_HALF_LENGTH);
        // A sleeping body with no bed lies along its body yaw: body yaw 90 - h puts the head at h
        float bodyYaw = 90f - headYaw;
        EntityEquipment worn = player.getEquipment();
        Mannequin body =
                player.getWorld()
                        .spawn(
                                feetAt,
                                Mannequin.class,
                                e -> {
                                    e.setPersistent(false);
                                    e.setAI(false);
                                    e.setGravity(false);
                                    e.setInvulnerable(true);
                                    e.setSilent(true);
                                    e.setCollidable(false);
                                    e.setImmovable(true);
                                    e.setCustomNameVisible(false);
                                    e.setDescription(Component.empty());
                                    e.setRotation(bodyYaw, 0f);
                                    e.setBodyYaw(bodyYaw);
                                    e.setProfile(
                                            ResolvableProfile.resolvableProfile(
                                                    player.getPlayerProfile()));
                                    e.setPose(Pose.SLEEPING, true);
                                    EntityEquipment eq = e.getEquipment();
                                    eq.setHelmet(worn.getHelmet().clone());
                                    eq.setChestplate(worn.getChestplate().clone());
                                    eq.setLeggings(worn.getLeggings().clone());
                                    eq.setBoots(worn.getBoots().clone());
                                });
        lying.put(player.getUniqueId(), body.getUniqueId());
        player.getPersistentDataContainer().set(LYING, PersistentDataType.BOOLEAN, true);
        player.setInvisible(true);
        Map<EquipmentSlot, ItemStack> empty = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : PLAYER_SLOTS) {
            empty.put(slot, ItemStack.empty());
        }
        for (Player viewer : player.getTrackedBy()) {
            viewer.sendEquipmentChange(player, empty);
        }
    }

    /** Gives the player their body back after lying (no-op if they were not lying). */
    private void getUp(Player player) {
        UUID bodyId = lying.remove(player.getUniqueId());
        if (bodyId == null) {
            return;
        }
        Entity body = Bukkit.getEntity(bodyId);
        if (body != null) {
            body.remove();
        }
        player.getPersistentDataContainer().remove(LYING);
        player.setInvisible(false);
        if (!player.isOnline()) {
            return;
        }
        EntityEquipment worn = player.getEquipment();
        Map<EquipmentSlot, ItemStack> real = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : PLAYER_SLOTS) {
            real.put(slot, worn.getItem(slot).clone());
        }
        for (Player viewer : player.getTrackedBy()) {
            viewer.sendEquipmentChange(player, real);
        }
    }

    /**
     * On dismount, removes the seat (and the lying body) and lifts the player above the furniture
     * (so they don't get stuck in barriers).
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDismount(EntityDismountEvent event) {
        Entity seat = event.getDismounted();
        String boxId = seat.getPersistentDataContainer().get(SEAT, PersistentDataType.STRING);
        if (boxId == null) {
            return;
        }
        Location landing = landings.remove(seat.getUniqueId());
        free(seat.getUniqueId());
        Location seatAt = feet(seat);
        Optional<Interaction> box =
                entity(boxId).filter(Interaction.class::isInstance).map(Interaction.class::cast);
        if (event.getEntity() instanceof Player standing) {
            // Body back before the event, so listeners (outfits) re-send over the real equipment
            getUp(standing);
            HarborId id = box.flatMap(FurnitureManager::furnitureOf).orElse(null);
            Bukkit.getPluginManager().callEvent(new FurnitureStandEvent(standing, seatAt, id));
        }
        double floor = box.map(b -> feet(b).getBlockY()).orElse(seatAt.getBlockY());
        int cells =
                box.flatMap(FurnitureManager::furnitureOf)
                        .flatMap(defs)
                        .map(FurnitureDef::solidCells)
                        .orElse(0);
        tasks.sync(
                () -> {
                    seat.remove();
                    if (event.getEntity() instanceof Player player && player.isOnline()) {
                        Location up = feet(player);
                        if (landing != null) {
                            if (!Objects.equals(up.getWorld(), seatAt.getWorld())
                                    || up.distanceSquared(seatAt) > 9
                                    || player.isInsideVehicle()) {
                                return;
                            }
                            if (Objects.equals(landing.getWorld(), up.getWorld())
                                    && landing.getBlock().isPassable()
                                    && landing.clone().add(0, 1, 0).getBlock().isPassable()
                                    && landing.clone()
                                            .subtract(0, 0.25, 0)
                                            .getBlock()
                                            .getType()
                                            .isSolid()) {
                                landing.setYaw(up.getYaw());
                                landing.setPitch(up.getPitch());
                                var _ = player.teleportAsync(landing);
                                return;
                            }
                        }
                        up.setY(Math.max(up.getY(), floor + cells));
                        var _ = player.teleportAsync(up);
                    }
                });
    }

    /** Riders of seats (sitting low or lying in a bed) do not suffocate in the barriers. */
    @EventHandler(ignoreCancelled = true)
    public void onDamage(EntityDamageEvent event) {
        if (event.getCause() != EntityDamageEvent.DamageCause.SUFFOCATION
                || !(event.getEntity() instanceof Player player)) {
            return;
        }
        Entity vehicle = player.getVehicle();
        if (vehicle != null && vehicle.getPersistentDataContainer().has(SEAT)) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        getUp(event.getPlayer());
    }

    /** A player who was lying when the server stopped or crashed gets their body back. */
    @EventHandler
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        if (player.getPersistentDataContainer().has(LYING)) {
            player.getPersistentDataContainer().remove(LYING);
            player.setInvisible(false);
        }
    }

    /** Ejects anyone on the piece's seats and removes the seats (the piece is being removed). */
    void clear(UUID boxId) {
        @Nullable UUID[] taken = seats.remove(boxId);
        if (taken == null) {
            return;
        }
        for (UUID seatId : taken) {
            removeSeat(seatId);
        }
    }

    /** Ejects all seated players on disable (seats are not saved). */
    void shutdown() {
        for (@Nullable UUID[] taken : List.copyOf(seats.values())) {
            for (UUID seatId : taken) {
                removeSeat(seatId);
            }
        }
        seats.clear();
        landings.clear();
        for (UUID playerId : List.copyOf(lying.keySet())) {
            Player player = Bukkit.getPlayer(playerId);
            if (player != null) {
                getUp(player);
            } else {
                UUID bodyId = lying.remove(playerId);
                Entity body = bodyId == null ? null : Bukkit.getEntity(bodyId);
                if (body != null) {
                    body.remove();
                }
            }
        }
    }

    private void removeSeat(@Nullable UUID seatId) {
        Entity seat = seatId == null ? null : Bukkit.getEntity(seatId);
        if (seat == null) {
            return;
        }
        for (Entity rider : seat.getPassengers()) {
            if (rider instanceof Player player) {
                getUp(player);
            }
        }
        seat.eject();
        seat.remove();
    }

    /** Marks the seat entity's slot free. */
    private void free(UUID seatId) {
        for (@Nullable UUID[] taken : seats.values()) {
            for (int i = 0; i < taken.length; i++) {
                if (seatId.equals(taken[i])) {
                    taken[i] = null;
                }
            }
        }
        seats.values().removeIf(t -> Arrays.stream(t).allMatch(Objects::isNull));
    }

    private static Optional<Entity> entity(@Nullable String uuid) {
        if (uuid == null) {
            return Optional.empty();
        }
        try {
            return Optional.ofNullable(Bukkit.getEntity(UUID.fromString(uuid)));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    private static Location feet(Entity entity) {
        return Objects.requireNonNull(entity.getLocation());
    }
}
