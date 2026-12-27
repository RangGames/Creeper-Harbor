package wiki.creeper.harbor.world.ship;

import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.HarborSounds;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ShipState;

/**
 * Repair kit. Progresses every second on the boat being ridden; cancelled on dismount or when the
 * kit is put away. Main thread only.
 */
final class ShipRepairKit {

    static final HarborId REPAIR_KIT = HarborId.parse("item/boat/repair_kit");

    // Ship sounds ('15. sound' 4.4)
    private static final String REPAIR = "harbor:ship.repair";

    private final WorldKit kit;
    private final ShipFleet fleet;

    // Identity is per attempt: a stale callback cannot finish a newer repair on the same boat.
    private static final class Repair {
        final Afloat ship;

        Repair(Afloat ship) {
            this.ship = ship;
        }
    }

    private final Map<UUID, Repair> repairing = new HashMap<>();

    ShipRepairKit(WorldKit kit, ShipFleet fleet) {
        this.kit = kit;
        this.fleet = fleet;
    }

    void forget(UUID uuid) {
        repairing.remove(uuid);
    }

    void cancel(Player player) {
        if (repairing.remove(player.getUniqueId()) != null)
            kit.send(player, "world.ship.kit_cancel");
    }

    void use(Player player) {
        Optional<Afloat> aboard = fleet.aboardAfloat(player);
        if (aboard.isEmpty()) {
            kit.send(player, "world.ship.kit_not_aboard");
            return;
        }
        UUID uuid = player.getUniqueId();
        if (repairing.containsKey(uuid)) {
            return;
        }
        Afloat a = aboard.get();
        int total = kit.balance().repairKitTicks();
        if (repaired(a) <= a.row.durability()) {
            kit.send(player, "world.yard.no_repair");
            return;
        }
        var attempt = new Repair(a);
        repairing.put(uuid, attempt);
        kit.send(
                player,
                "world.ship.kit_start",
                Placeholder.unparsed("seconds", String.valueOf(total / 20)));
        repairStep(player, attempt, total);
    }

    private int repaired(Afloat a) {
        int max = fleet.info(a.row).maxDurability();
        return Math.min(
                max, a.row.durability() + (int) Math.ceil(max * kit.balance().repairKitRatio()));
    }

    private void repairStep(Player player, Repair attempt, int total) {
        Afloat a = attempt.ship;
        UUID uuid = player.getUniqueId();
        var _ =
                kit.tasks()
                        .later(
                                20,
                                () -> {
                                    if (repairing.get(uuid) != attempt) return;
                                    if (!player.isOnline()
                                            || kit.api().players().frozen(uuid)
                                            || fleet.aboardAfloat(player)
                                                    .filter(x -> x == a)
                                                    .isEmpty()) {
                                        repairing.remove(uuid);
                                        kit.send(player, "world.ship.kit_cancel");
                                        return;
                                    }
                                    ItemStack hand = player.getInventory().getItemInMainHand();
                                    if (kit.itemId(hand)
                                            .filter(i -> i.id().equals(REPAIR_KIT))
                                            .isEmpty()) {
                                        cancel(player);
                                        return;
                                    }
                                    HarborSounds.playAt(WorldKit.loc(player), REPAIR);
                                    if (total > 20) {
                                        repairStep(player, attempt, total - 20);
                                        return;
                                    }
                                    repairing.remove(uuid);
                                    int value = repaired(a);
                                    if (value <= a.row.durability()) {
                                        kit.send(player, "world.yard.no_repair");
                                        return;
                                    }
                                    hand.setAmount(hand.getAmount() - 1);
                                    // The repair result is written to the DB immediately, so save
                                    // the inventory that used the kit
                                    // soon too (a crash would duplicate the kit)
                                    kit.api().players().saveSoon(uuid);
                                    int max = fleet.info(a.row).maxDurability();
                                    a.row = a.row.withDurability(value, ShipState.AFLOAT);
                                    fleet.replace(a.row);
                                    var _ = fleet.saveState(a.row);
                                    kit.send(
                                            player,
                                            "world.ship.kit_done",
                                            Placeholder.unparsed(
                                                    "durability", String.valueOf(value)),
                                            Placeholder.unparsed("max", String.valueOf(max)));
                                });
    }
}
