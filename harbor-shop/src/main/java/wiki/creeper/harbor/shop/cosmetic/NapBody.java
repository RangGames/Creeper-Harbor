package wiki.creeper.harbor.shop.cosmetic;

import io.papermc.paper.datacomponent.item.ResolvableProfile;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Mannequin;
import org.bukkit.entity.Player;
import org.bukkit.entity.Pose;
import org.bukkit.inventory.EntityEquipment;
import org.bukkit.inventory.EquipmentSlot;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;

/**
 * The nap emote's body, the way lying on a furniture bed works: the player rides an invisible seat
 * sunk into the ground (camera just above it), is made invisible with their equipment hidden from
 * others, and a Mannequin wearing their skin and armor lies on the spot in the SLEEPING pose. So
 * everyone, the napper too (third person), sees them lying; Shift (the vanilla dismount) gets up.
 */
final class NapBody {

    /** Player PDC marker while napping, so a crash mid-nap cannot leave the player invisible. */
    @SuppressWarnings("deprecation") // fixed namespace without a plugin instance
    static final NamespacedKey NAPPING = new NamespacedKey("harbor", "emote_nap");

    /**
     * How far below the ground the seat sits (as the furniture beds' LIE_DROP): a rider's eyes end
     * up about 0.3 above the ground, so they do not suffocate (proposed value).
     */
    private static final double SEAT_DROP = 0.72;

    /** Half the length of a lying body; the body is centered on the spot (proposed value). */
    private static final double HALF_LENGTH = 0.9;

    /** How high above the head the Zzz floats. */
    static final double MARK_UP = 0.55;

    private static final List<EquipmentSlot> SLOTS =
            List.of(
                    EquipmentSlot.HAND,
                    EquipmentSlot.OFF_HAND,
                    EquipmentSlot.HEAD,
                    EquipmentSlot.CHEST,
                    EquipmentSlot.LEGS,
                    EquipmentSlot.FEET);

    /**
     * Players a posed emote's body ({@link EmoteBody}) stands in for: their name tag and balloon
     * stay although they are invisible. Kept here, not in EmoteBody, which loads only with Model
     * Engine. Main thread only.
     */
    static final Set<UUID> POSING = new HashSet<>();

    private NapBody() {}

    /** Whether a posed emote's body stands in for the player. */
    static boolean posing(Player player) {
        return POSING.contains(player.getUniqueId());
    }

    /** Head yaw of the lying body: feet toward where the player looks, head behind. */
    private static float headYaw(Location origin) {
        return origin.getYaw() + 180f;
    }

    /** Where the head lies (for the Zzz). */
    static Location head(Location origin) {
        double rad = Math.toRadians(headYaw(origin));
        // Direction of a yaw is (-sin, cos)
        return origin.clone().add(-Math.sin(rad) * HALF_LENGTH, 0, Math.cos(rad) * HALF_LENGTH);
    }

    /**
     * Lies the player down: seat, body and invisibility.
     *
     * @return false if the player could not be seated (nothing is left behind then)
     */
    static boolean lieDown(EmoteRun run, Map<EquipmentSlot, ItemStack> looks) {
        Player player = run.player;
        Location seatAt = run.origin.clone().subtract(0, SEAT_DROP, 0);
        seatAt.setPitch(0);
        ItemDisplay seat =
                player.getWorld().spawn(seatAt, ItemDisplay.class, d -> d.setPersistent(false));
        if (!seat.addPassenger(player)) {
            seat.remove();
            return false;
        }
        run.seat = seat;
        float h = headYaw(run.origin);
        double rad = Math.toRadians(h);
        // The Mannequin's position is its feet; a sleeping body with no bed lies along its body
        // yaw, and body yaw 90 - h puts the head at h
        Location feetAt =
                run.origin
                        .clone()
                        .add(Math.sin(rad) * HALF_LENGTH, 0, -Math.cos(rad) * HALF_LENGTH);
        float bodyYaw = 90f - h;
        run.body =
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
                                    looks.forEach(eq::setItem);
                                });
        vanish(player);
        return true;
    }

    /**
     * Makes the player invisible with their equipment hidden, behind the crash marker (a body
     * stands in for them: the nap Mannequin, a posed emote's model). {@link #getUp} undoes it.
     */
    static void vanish(Player player) {
        player.getPersistentDataContainer().set(NAPPING, PersistentDataType.BOOLEAN, true);
        player.setInvisible(true);
        hideEquipment(player);
    }

    /**
     * Hides the invisible body's equipment (an invisible player still shows armor and held items):
     * from viewers, and the armor from the player's own third person view too (not the hands: on
     * the player's own client those are the hotbar). Re-sent for viewers that came into range.
     */
    static void hideEquipment(Player player) {
        Map<EquipmentSlot, ItemStack> empty = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : SLOTS) {
            empty.put(slot, ItemStack.empty());
        }
        for (Player viewer : player.getTrackedBy()) {
            viewer.sendEquipmentChange(player, empty);
        }
        empty.remove(EquipmentSlot.HAND);
        empty.remove(EquipmentSlot.OFF_HAND);
        player.sendEquipmentChange(player, empty);
    }

    /**
     * Hides the held items of the invisible body from the player's own client as well (it draws
     * them in the hands in third person view while a posed emote's body holds them). The client
     * shows the selected hotbar slot empty meanwhile; {@link Player#updateInventory} gives them
     * back.
     */
    static void hideHands(Player player) {
        Map<EquipmentSlot, ItemStack> empty = new EnumMap<>(EquipmentSlot.class);
        empty.put(EquipmentSlot.HAND, ItemStack.empty());
        empty.put(EquipmentSlot.OFF_HAND, ItemStack.empty());
        player.sendEquipmentChange(player, empty);
    }

    /** Gives the player their body back (the seat is removed by the caller). */
    static void getUp(EmoteRun run) {
        Mannequin body = run.body;
        if (body != null && body.isValid()) {
            body.remove();
        }
        run.body = null;
        Player player = run.player;
        clearMarker(player);
        if (!player.isOnline()) {
            return;
        }
        EntityEquipment worn = player.getEquipment();
        Map<EquipmentSlot, ItemStack> real = new EnumMap<>(EquipmentSlot.class);
        for (EquipmentSlot slot : SLOTS) {
            real.put(slot, worn.getItem(slot).clone());
        }
        for (Player viewer : player.getTrackedBy()) {
            viewer.sendEquipmentChange(player, real);
        }
        real.remove(EquipmentSlot.HAND);
        real.remove(EquipmentSlot.OFF_HAND);
        player.sendEquipmentChange(player, real);
    }

    /** Visible again and the crash marker gone (also on join after a crash mid-nap). */
    static void clearMarker(Player player) {
        if (player.getPersistentDataContainer().has(NAPPING)) {
            player.getPersistentDataContainer().remove(NAPPING);
            player.setInvisible(false);
        }
    }
}
