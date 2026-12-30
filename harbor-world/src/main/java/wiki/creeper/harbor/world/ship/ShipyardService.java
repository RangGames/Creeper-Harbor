package wiki.creeper.harbor.world.ship;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.function.Supplier;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.ItemDef;
import wiki.creeper.harbor.common.ledger.LedgerError;
import wiki.creeper.harbor.common.ledger.LedgerReason;
import wiki.creeper.harbor.common.util.Result;
import wiki.creeper.harbor.core.api.HarborPlayer;
import wiki.creeper.harbor.core.api.ItemReceipt;
import wiki.creeper.harbor.fishing.api.CbtWaters;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.api.ShipState;
import wiki.creeper.harbor.world.api.UpgradePath;
import wiki.creeper.harbor.world.bridge.Payments;
import wiki.creeper.harbor.world.content.ShipDef;

/**
 * Shipyard trades (purchase, upgrade, repair), deed issuing, and the admin commands' ship giving
 * and full repair. Payments go through Payments (ledger) with the ships row change in the same
 * transaction. Main thread only.
 */
final class ShipyardService {

    private final WorldKit kit;
    private final ShipFleet fleet;
    private final Payments payments;

    ShipyardService(WorldKit kit, ShipFleet fleet, Payments payments) {
        this.kit = kit;
        this.fleet = fleet;
        this.payments = payments;
    }

    private Optional<ItemStack> deed(ShipDef def, long shipId) {
        Optional<ItemDef> item = kit.api().content().snapshot().get(ItemDef.TYPE, def.item().id());
        if (item.isEmpty()) return Optional.empty();
        ItemStack deed = kit.api().items().create(item.get(), 1);
        deed.editPersistentDataContainer(
                pdc -> pdc.set(kit.key("ship_id"), PersistentDataType.LONG, shipId));
        return Optional.of(deed);
    }

    void giveDeed(Player player, ShipDef def, long shipId) {
        deed(def, shipId).ifPresent(stack -> kit.give(player, stack));
    }

    // A full starter inventory would leave the deed on the beach during the prologue.
    void giveStarter(Player player, ShipDef def, long shipId) {
        UUID id = player.getUniqueId();
        var stack = deed(def, shipId).orElseThrow();
        if (player.isOnline()
                && !kit.api().players().frozen(id)
                && ItemReceipt.insert(kit.api().messages(), player, stack.clone()).isEmpty()) {
            kit.api().players().saveSoon(id);
            return;
        }
        var mail = kit.api().mail();
        if (mail.isPresent()) mail.get().sendReward(id, stack, "starter_ship", "deed:" + shipId);
        else kit.log().error("Starter deed needs reissuing for {} ship {}", id, shipId);
    }

    /**
     * Purchase conditions (level, job tier, flags; D3 ocean explorer = Lv50 after the 2nd job
     * advancement). Returns a message key if unmet.
     */
    static boolean closedForBeta(int season, String hull) {
        return CbtWaters.beta(season)
                && (hull.equals("icebreaker") || hull.equals("ocean_explorer"));
    }

    @Nullable String requirement(Player player, ShipDef def) {
        if (closedForBeta(kit.season(), def.id().name())) return "world.yard.req_story";
        HarborPlayer hp = kit.api().players().get(player);
        ShipDef.Requires r = def.requires();
        if (hp.level() < r.level() || hp.jobTier().level() < r.jobTier()) {
            return "world.yard.req_level";
        }
        for (String flag : r.flags()) {
            if (!kit.api().flags().hasPlayer(player.getUniqueId(), flag)) {
                return "world.yard.req_story";
            }
        }
        return null;
    }

    private final java.util.Set<UUID> buying = new java.util.HashSet<>();

    void buy(Player player, ShipDef def, boolean materials) {
        UUID uuid = player.getUniqueId();
        if (!player.isOnline()
                || def.price() <= 0
                || fleet.def(def.id()).filter(def::equals).isEmpty()) {
            kit.send(player, "world.pay.rejected");
            return;
        }
        if (fleet.rows(uuid).stream().anyMatch(r -> r.type().equals(def.id()))) {
            kit.send(player, "world.yard.owned");
            return;
        }
        String req = requirement(player, def);
        if (req != null) {
            kit.send(
                    player,
                    req,
                    Placeholder.unparsed("level", String.valueOf(def.requires().level())),
                    Placeholder.unparsed("tier", String.valueOf(def.requires().jobTier())));
            return;
        }
        var recipe = materials ? def.craft() : null;
        var mail = kit.api().mail();
        if (materials && (recipe == null || mail.isEmpty())) {
            kit.send(player, "world.pay.rejected");
            return;
        }
        long price = recipe == null ? def.price() : recipe.gold();
        if (!buying.add(uuid)) return;
        int season = kit.season();
        long[] newId = {-1};
        List<ItemStack> parts =
                recipe == null ? List.of() : ShipMaterials.take(kit, player, recipe);
        if (materials && parts.isEmpty()) {
            buying.remove(uuid);
            return;
        }
        try {
            var _ =
                    payments.charge(
                                    player,
                                    price,
                                    LedgerReason.SHIP_PURCHASE,
                                    "ship:s" + season + ":" + def.id().name(),
                                    c ->
                                            newId[0] =
                                                    ShipRepository.insert(
                                                            c,
                                                            uuid,
                                                            season,
                                                            def.id(),
                                                            def.durability()))
                            .whenComplete(
                                    (result, error) -> {
                                        buying.remove(uuid);
                                        if (error != null || !result.isOk()) {
                                            if (materials)
                                                ShipMaterials.refund(
                                                        kit, player, parts, mail.orElseThrow());
                                            if (error != null) {
                                                kit.send(player, "world.yard.refund");
                                                return;
                                            }
                                            kit.send(player, Payments.failKey(result));
                                            return;
                                        }
                                        fleet.addRow(
                                                uuid,
                                                new ShipRepository.Row(
                                                        newId[0],
                                                        uuid,
                                                        def.id(),
                                                        Map.of(),
                                                        def.durability(),
                                                        ShipState.STORED,
                                                        null));
                                        if (player.isOnline()) {
                                            giveDeed(player, def, newId[0]);
                                        }
                                        kit.send(
                                                player,
                                                materials
                                                        ? "world.yard.craft.done"
                                                        : "world.yard.bought",
                                                Placeholder.unparsed("name", def.name()),
                                                Placeholder.unparsed(
                                                        "price", String.valueOf(price)));
                                    });
        } catch (RuntimeException failure) {
            buying.remove(uuid);
            if (materials) ShipMaterials.refund(kit, player, parts, mail.orElseThrow());
            kit.log().error("선박 결제 요청 실패 {}", uuid, failure);
            kit.send(player, "world.pay.failed");
        }
    }

    void upgrade(Player player, ShipRepository.Row row, UpgradePath path) {
        Optional<ShipDef> def = fleet.def(row.type());
        if (def.isEmpty() || def.get().price() <= 0) {
            kit.send(player, "world.yard.no_upgrade");
            return;
        }
        if (fleet.isAfloat(row.shipId())) {
            kit.send(player, "world.yard.recall_first");
            return;
        }
        int level = row.upgrades().getOrDefault(path, 0);
        if (level >= def.get().maxUpgrade(path)) {
            kit.send(player, "world.yard.max_upgrade");
            return;
        }
        int nextLevel = level + 1;
        long cost = ShipMath.upgradeCost(def.get(), kit.balance().upgradeCost(nextLevel));
        Map<UpgradePath, Integer> after = new EnumMap<>(UpgradePath.class);
        after.putAll(row.upgrades());
        after.put(path, nextLevel);
        int oldMax = ShipMath.maxDurability(def.get(), row.upgrades());
        int newMax = ShipMath.maxDurability(def.get(), after);
        int durability =
                row.state() == ShipState.WRECKED
                        ? row.durability()
                        : Math.min(newMax, row.durability() + (newMax - oldMax));
        int season = kit.season();
        var next = row.withUpgrades(after, durability);
        refit(
                player,
                row,
                next,
                () ->
                        payments.charge(
                                player,
                                cost,
                                LedgerReason.SHIP_UPGRADE,
                                "shipup:" + row.shipId() + ":" + path.key() + ":" + nextLevel,
                                c -> ShipRepository.refit(c, season, row, next)),
                () -> {
                    kit.send(
                            player,
                            "world.yard.upgraded",
                            Placeholder.unparsed(
                                    "path",
                                    kit.api().messages().has("world.yard.path." + path.key())
                                            ? plain("world.yard.path." + path.key())
                                            : plain("display_fallback.ship_upgrade")),
                            Placeholder.unparsed("level", String.valueOf(nextLevel)),
                            Placeholder.unparsed("price", String.valueOf(cost)));
                });
    }

    long repairQuote(Player player, ShipRepository.Row row) {
        Optional<ShipDef> def = fleet.def(row.type());
        if (def.isEmpty()) {
            return 0;
        }
        int max = ShipMath.maxDurability(def.get(), row.upgrades());
        return payments.repairQuote(
                player.getUniqueId(),
                def.get().price(),
                row.state() == ShipState.WRECKED || row.durability() <= 0,
                max - row.durability(),
                max);
    }

    void repair(Player player, ShipRepository.Row row) {
        Optional<ShipDef> def = fleet.def(row.type());
        if (def.isEmpty()) {
            return;
        }
        int max = ShipMath.maxDurability(def.get(), row.upgrades());
        if (row.durability() >= max && row.state() != ShipState.WRECKED) {
            kit.send(player, "world.yard.no_repair");
            return;
        }
        if (fleet.isAfloat(row.shipId())) {
            kit.send(player, "world.yard.recall_first");
            return;
        }
        long cost = repairQuote(player, row);
        int season = kit.season();
        var next = row.withDurability(max, ShipState.STORED);
        refit(
                player,
                row,
                next,
                () ->
                        payments.repair(
                                player,
                                cost,
                                "shiprepair:" + row.shipId() + ":" + System.currentTimeMillis(),
                                c -> ShipRepository.refit(c, season, row, next)),
                () ->
                        kit.send(
                                player,
                                "world.yard.repaired",
                                Placeholder.unparsed("price", String.valueOf(cost))));
    }

    private void refit(
            Player player,
            ShipRepository.Row quote,
            ShipRepository.Row next,
            Supplier<CompletableFuture<Result<Long, LedgerError>>> pay,
            Runnable success) {
        if (!fleet.reserve(player, quote)) {
            kit.send(player, "world.pay.rejected");
            return;
        }
        try {
            var _ =
                    pay.get()
                            .whenComplete(
                                    (result, error) -> {
                                        fleet.release(quote.shipId());
                                        if (error != null) {
                                            kit.log().error("선박 결제 실패 {}", quote.shipId(), error);
                                            kit.send(player, "world.pay.failed");
                                        } else if (!result.isOk()) {
                                            kit.send(player, Payments.failKey(result));
                                        } else {
                                            fleet.refitted(next);
                                            if (player.isOnline()) success.run();
                                        }
                                    });
        } catch (RuntimeException error) {
            fleet.release(quote.shipId());
            kit.log().error("선박 결제 요청 실패 {}", quote.shipId(), error);
            kit.send(player, "world.pay.failed");
        }
    }

    private String plain(String key) {
        return net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer.plainText()
                .serialize(kit.api().messages().get(key));
    }

    /** Admin command: give a ship (same row as a shipyard purchase, no payment). */
    CompletableFuture<Boolean> adminGive(Player player, ShipDef def) {
        UUID uuid = player.getUniqueId();
        int season = kit.season();
        return kit.api()
                .database()
                .async(
                        c ->
                                ShipRepository.insertStarter(
                                        c, uuid, season, def.id(), def.durability()))
                .thenCompose(
                        ok -> kit.api().database().async(c -> ShipRepository.load(c, uuid, season)))
                .thenApplyAsync(
                        rows -> {
                            fleet.setRows(uuid, rows);
                            rows.stream()
                                    .filter(r -> r.type().equals(def.id()))
                                    .findFirst()
                                    .ifPresent(r -> giveDeed(player, def, r.shipId()));
                            return true;
                        },
                        kit.tasks().main());
    }

    /** Admin: sets one ship's durability (1 .. max). False if the owner has no such ship here. */
    boolean adminSetDurability(UUID owner, long shipId, int value) {
        Optional<ShipRepository.Row> row =
                fleet.rows(owner).stream().filter(r -> r.shipId() == shipId).findFirst();
        Optional<ShipDef> def = row.flatMap(r -> fleet.def(r.type()));
        if (row.isEmpty() || def.isEmpty() || fleet.busy(shipId)) {
            return false;
        }
        int max = ShipMath.maxDurability(def.get(), row.get().upgrades());
        int durability = Math.clamp(value, 1, Math.max(1, max));
        ShipState state = fleet.isAfloat(shipId) ? ShipState.AFLOAT : ShipState.STORED;
        fleet.replace(row.get().withDurability(durability, state));
        Afloat a = fleet.afloat(shipId);
        if (a != null) {
            a.row = a.row.withDurability(durability, ShipState.AFLOAT);
        }
        var _ = fleet.saveState(row.get().withDurability(durability, state));
        return true;
    }

    /** Admin command: fully repair all ships. */
    void adminRepair(Player player) {
        for (ShipRepository.Row row : new ArrayList<>(fleet.rows(player.getUniqueId()))) {
            Optional<ShipDef> def = fleet.def(row.type());
            if (def.isEmpty() || fleet.busy(row.shipId())) {
                continue;
            }
            int max = ShipMath.maxDurability(def.get(), row.upgrades());
            ShipState state = fleet.isAfloat(row.shipId()) ? ShipState.AFLOAT : ShipState.STORED;
            fleet.replace(row.withDurability(max, state));
            Afloat a = fleet.afloat(row.shipId());
            if (a != null) {
                a.row = a.row.withDurability(max, ShipState.AFLOAT);
            }
            var _ = fleet.saveState(row.withDurability(max, state));
        }
    }
}
