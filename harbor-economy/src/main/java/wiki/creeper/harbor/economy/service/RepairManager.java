package wiki.creeper.harbor.economy.service;

import io.papermc.paper.datacomponent.DataComponentTypes;
import java.util.List;
import java.util.Optional;
import java.util.OptionalLong;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.content.type.RpgWeapon;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.common.ledger.LedgerEntry;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.model.Currency;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.EquipmentPayments;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.HarborItem;
import wiki.creeper.harbor.core.api.ItemProtection;
import wiki.creeper.harbor.core.api.StarterTools;
import wiki.creeper.harbor.core.api.StatKey;
import wiki.creeper.harbor.core.api.mail.TradeGuard;
import wiki.creeper.harbor.economy.api.RepairService;
import wiki.creeper.harbor.economy.api.TradeResult;
import wiki.creeper.harbor.economy.content.EconomyBalance;

/**
 * Repair (docs 20 7.4): repair cost = gear price × 3% (10% at 0 durability) × repair_cost modifier
 * (repairer −30%). Gear price is buy_price, or the gold cost of the recipe that makes the gear if
 * absent. A rod with neither uses the cheapest paid recipe in its grade. Repair the exact quoted
 * slot in place. World ship repair passes the ship price through {@link RepairService} and is
 * computed the same way.
 */
public final class RepairManager implements RepairService {

    private static final StatKey REPAIR_COST = StatKey.of("repair_cost");

    private final HarborApi api;
    private final TradeGuard guard;
    private final CraftManager crafts;

    public RepairManager(HarborApi api, TradeGuard guard, CraftManager crafts) {
        this.api = api;
        this.guard = guard;
        this.crafts = crafts;
    }

    @Override
    public long quote(UUID player, long equipmentPrice, boolean broken, int damage, int maximum) {
        EconomyBalance b = new EconomyBalance(api.content().snapshot().single(Balance.TYPE));
        double rate = broken ? b.repairBrokenRate() : b.repairRate();
        long cost =
                (long)
                        Math.ceil(
                                equipmentPrice
                                        * rate
                                        * api.modifiers().value(player, REPAIR_COST)
                                        * (broken ? 1 : Math.clamp(damage, 0, maximum))
                                        / (broken ? 1 : Math.max(1, maximum)));
        return Math.max(1, cost);
    }

    @Override
    public CompletableFuture<Result<Long, LedgerError>> pay(
            UUID player, long cost, String refId, @Nullable SqlConsumer extra) {
        if (cost <= 0) {
            throw new IllegalArgumentException("수리비는 0보다 커야 합니다: " + cost);
        }
        return api.currency()
                .atomic(
                        List.of(
                                new LedgerEntry(
                                        player, Currency.GOLD, -cost, LedgerReason.REPAIR, refId)),
                        extra)
                .thenApply(r -> r.map(List::getFirst));
    }

    OptionalLong cost(Player player, ItemStack stack) {
        Integer damage = stack.getData(DataComponentTypes.DAMAGE);
        Integer max = stack.getData(DataComponentTypes.MAX_DAMAGE);
        if (stack.getAmount() != 1 || damage == null || max == null || max <= 0 || damage <= 0) {
            return OptionalLong.empty();
        }
        Optional<ItemDef> def =
                api.items()
                        .read(stack)
                        .filter(i -> i instanceof HarborItem.Plain)
                        .flatMap(
                                i ->
                                        api.content()
                                                .snapshot()
                                                .get(
                                                        ItemDef.TYPE,
                                                        ((HarborItem.Plain) i).id().id()));
        if (def.isEmpty()) {
            return OptionalLong.empty();
        }
        OptionalLong price =
                def.get().buyPrice().isPresent()
                        ? OptionalLong.of(def.get().buyPrice().getAsInt())
                        : crafts.recipeGold(def.get().id());
        var gear = def.get();
        if (price.isEmpty() && gear.type() == ItemDef.Type.ROD) {
            price =
                    api.content().snapshot().all(ItemDef.TYPE).values().stream()
                            .filter(
                                    other ->
                                            other.type() == ItemDef.Type.ROD
                                                    && other.grade() == gear.grade())
                            .flatMapToLong(other -> crafts.recipeGold(other.id()).stream())
                            .min();
        }
        if (price.isEmpty()) return OptionalLong.empty();
        // Rods and starter tools stop at one point left so they never break in vanilla.
        boolean protectedTool =
                gear.type() == ItemDef.Type.ROD
                        || RpgWeapon.isNet(gear.id())
                        || StarterTools.isStarter(gear.id());
        return OptionalLong.of(
                quote(
                        player.getUniqueId(),
                        price.getAsLong(),
                        damage >= max - (protectedTool ? 1 : 0),
                        damage,
                        max));
    }

    public void open(Player player) {
        int slot = player.getInventory().getHeldItemSlot();
        ItemStack held = player.getInventory().getItemInMainHand().clone();
        if (ItemProtection.locked(held)) {
            api.messages().send(player, "equipment.locked");
            return;
        }
        OptionalLong cost = cost(player, held);
        if (cost.isEmpty()) {
            api.messages().send(player, "economy.repair.nothing");
            return;
        }
        api.dialogs()
                .confirm(
                        player,
                        api.messages().get("economy.repair.title"),
                        List.of(
                                api.messages()
                                        .get(
                                                "economy.repair.body",
                                                Placeholder.unparsed(
                                                        "used",
                                                        String.valueOf(
                                                                held.getData(
                                                                        DataComponentTypes
                                                                                .DAMAGE))),
                                                Placeholder.unparsed(
                                                        "maximum",
                                                        String.valueOf(
                                                                held.getData(
                                                                        DataComponentTypes
                                                                                .MAX_DAMAGE))),
                                                Placeholder.unparsed(
                                                        "cost", String.valueOf(cost.getAsLong())))),
                        api.messages().get("economy.repair.yes"),
                        api.messages().get("economy.repair.no"),
                        ok -> {
                            if (ok) {
                                var _ = repair(player, slot, held, cost.getAsLong());
                            }
                        });
    }

    @Override
    public CompletableFuture<TradeResult> repairHeld(Player player) {
        int slot = player.getInventory().getHeldItemSlot();
        ItemStack held = player.getInventory().getItemInMainHand().clone();
        OptionalLong cost = cost(player, held);
        if (cost.isEmpty()) {
            api.messages().send(player, "economy.repair.nothing");
            return CompletableFuture.completedFuture(TradeResult.of(TradeResult.Status.NOTHING));
        }
        return repair(player, slot, held, cost.getAsLong());
    }

    private CompletableFuture<TradeResult> repair(
            Player player, int slot, ItemStack held, long quoted) {
        if (ItemProtection.locked(held)) {
            api.messages().send(player, "equipment.locked");
            return CompletableFuture.completedFuture(TradeResult.of(TradeResult.Status.NOTHING));
        }
        if (guard.busy(player.getUniqueId())) {
            api.messages().send(player, "economy.busy");
            return CompletableFuture.completedFuture(TradeResult.of(TradeResult.Status.BUSY));
        }
        ItemStack repaired = held.clone();
        repaired.setData(DataComponentTypes.DAMAGE, 0);
        return api.service(EquipmentPayments.class)
                .orElseThrow()
                .change(
                        player,
                        slot,
                        held,
                        repaired,
                        quoted,
                        LedgerReason.REPAIR,
                        () -> cost(player, held).orElse(-1) == quoted)
                .thenApply(
                        status -> {
                            if (player.isOnline()) {
                                String key =
                                        switch (status) {
                                            case OK -> "economy.repair.done";
                                            case NO_GOLD -> "economy.repair.failed";
                                            case CHANGED -> "economy.repair.changed";
                                            case BUSY -> "equipment.busy";
                                            case REFUNDED -> "equipment.refunded";
                                            case PENDING -> "equipment.pending";
                                            case FAILED -> "equipment.failed";
                                        };
                                api.messages().send(player, key);
                            }
                            return switch (status) {
                                case OK -> TradeResult.ok(quoted, 1);
                                case NO_GOLD -> TradeResult.of(TradeResult.Status.NO_GOLD);
                                case CHANGED -> TradeResult.of(TradeResult.Status.NOTHING);
                                case BUSY -> TradeResult.of(TradeResult.Status.BUSY);
                                default -> TradeResult.of(TradeResult.Status.FAILED);
                            };
                        });
    }
}
