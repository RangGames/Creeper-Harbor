package wiki.creeper.harbor.world.housing;

import java.util.*;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.block.data.*;
import org.bukkit.block.data.type.*;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.content.DecorDef;
import wiki.creeper.harbor.world.housing.BuildHistory.Edit;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/**
 * One bounded main-thread job across the server. No synchronous chunk loads, world saves or SQL.
 */
final class FleetRollback {
    private final FleetBuild builds;
    private final PlotState plot;
    private final Player p;
    private final List<Edit> edits;
    private final Map<String, Edit> placements = new HashMap<>();
    private final Set<UUID> paired = new HashSet<>();
    private final List<UUID> done = new ArrayList<>();
    private int cursor, conflict, missing, unsafe, unloaded, returned, withheld;
    private final Map<Material, ItemStack> refunds = new HashMap<>();
    private final Map<String, BlockData> data = new HashMap<>();

    FleetRollback(FleetBuild builds, PlotState plot, Player p, List<Edit> edits) {
        this.builds = builds;
        this.plot = plot;
        this.p = p;
        this.edits = edits;
        for (Edit edit : edits)
            if (edit.before().equals("minecraft:air")) placements.put(edit.stamp(), edit);
    }

    boolean step() {
        try {
            if (builds.captain(p, plot)) {
                long start = System.nanoTime();
                // Proposed global budget: up to 12 attempts or 0.65 ms, checked between changes.
                for (int i = 0; i < 12 && cursor < edits.size(); i++) {
                    apply(edits.get(cursor++));
                    if (System.nanoTime() - start >= 650_000) break;
                }
                if (cursor < edits.size()) return false;
            }
        } catch (RuntimeException e) {
            builds.kit.log().error("Stopped fleet rollback for {}", plot.info.plotId(), e);
            p.sendMessage("복구 중 오류가 발생해 중단했어요.");
        }
        if (!done.isEmpty()) {
            builds.kit.api().players().saveSoon(p.getUniqueId());
            var _ =
                    builds.kit
                            .api()
                            .database()
                            .asyncVoid(c -> BuildHistory.mark(c, done))
                            .exceptionally(
                                    e -> {
                                        builds.kit.log().warn("Failed to mark fleet rollback", e);
                                        return null;
                                    });
        }
        String summary =
                "복구 "
                        + done.size()
                        + "건 · 이후 변경 "
                        + conflict
                        + " · 자재 부족 "
                        + missing
                        + " · 자재 반환 "
                        + returned
                        + " · 반환 불가 "
                        + withheld
                        + " · 보호 대상 "
                        + unsafe
                        + " · 미로딩 "
                        + unloaded
                        + " · 중단 "
                        + (edits.size() - cursor);
        if (p.isOnline()) p.sendMessage(summary);
        builds.kit
                .log()
                .info(
                        "Fleet rollback {} by {} for {}: {}",
                        plot.info.owner(),
                        p.getUniqueId(),
                        edits.getFirst().actor(),
                        summary);
        return true;
    }

    private void apply(Edit e) {
        if (paired.contains(e.revision())) return;
        World w = p.getWorld();
        if (!plot.info.owner().equals(e.fleet())
                || plot.info.plotId() != e.plot()
                || e.y() < w.getMinHeight()
                || e.y() >= w.getMaxHeight()
                || !plot.info.contains(plot.info.world(), e.x(), e.z())) {
            unsafe++;
            return;
        }
        if (!w.isChunkLoaded(e.x() >> 4, e.z() >> 4)) {
            unloaded++;
            return;
        }
        Block b = w.getBlockAt(e.x(), e.y(), e.z());
        if (ShoreProtection.reserved(builds.kit, b, true)
                || PlotLimits.outside(plot, b)
                || builds.store.stateAt(b.getLocation()).orElse(null) != plot) {
            unsafe++;
            return;
        }
        if (!e.matches(builds.stamp(b), b.getBlockData().getAsString())) {
            conflict++;
            return;
        }
        var placed = placements.get(e.previous());
        if (placed != null && e.cancels(placed) && builds.read(b, "d_").isEmpty()) {
            builds.put(b, "build_", placed.previous());
            paired.add(placed.revision());
            done.add(placed.revision());
            done.add(e.revision());
            return;
        }
        var prior = data.computeIfAbsent(e.before(), Bukkit::createBlockData);
        boolean restore = !prior.getMaterial().isAir();
        var work = restore ? prior : b.getBlockData();
        String tag = restore ? e.decor() : builds.read(b, "d_");
        if ((restore && !b.isEmpty())
                || (!restore && b.isEmpty())
                || e.decor().startsWith("!")
                || work instanceof Bisected
                || work instanceof Bed
                || (work instanceof Waterlogged wet && wet.isWaterlogged())
                || PlotLimits.REDSTONE.contains(work.getMaterial())
                || work.getMaterial().hasGravity()
                || b.getState(false) instanceof org.bukkit.block.TileState
                || builds.kit.api().furniture().furnitureAt(b.getLocation()).isPresent()) {
            unsafe++;
            return;
        }
        if (restore) {
            if (!builds.read(b, "d_").isEmpty()
                    || !work.isSupported(b)
                    || w.getPlayers().stream()
                            .anyMatch(
                                    player ->
                                            player.getBoundingBox()
                                                    .overlaps(org.bukkit.util.BoundingBox.of(b)))) {
                unsafe++;
                return;
            }
        }
        var decor = builds.decor;
        if (decor == null) {
            unsafe++;
            return;
        }
        var stock = DockMaterials.lookup(builds.kit, work.getMaterial()).orElse(null);
        if (!tag.isEmpty() && !tag.startsWith("crafted|")) {
            var def = decor.def(wiki.creeper.harbor.common.id.HarborId.parse(tag)).orElse(null);
            if (def == null
                    || def.kind() != DecorDef.Kind.BLOCK
                    || def.block() != null
                    || !work.getMaterial().getKey().toString().equals(def.material())) {
                unsafe++;
                return;
            }
            stock = def;
        }
        Player recipient = p;
        Map<Integer, ItemStack> original = new LinkedHashMap<>();
        Map<Integer, ItemStack> changes = new LinkedHashMap<>();
        if (restore) {
            if (!work.getMaterial().isItem()
                    || work instanceof org.bukkit.block.data.type.Candle
                    || work instanceof org.bukkit.block.data.type.SeaPickle
                    || work instanceof org.bukkit.block.data.type.TurtleEgg
                    || work.getMaterial() == Material.PINK_PETALS) {
                unsafe++;
                return;
            }
            int units =
                    work instanceof Slab slab && slab.getType() == Slab.Type.DOUBLE
                            ? 2
                            : work instanceof Snow snow ? snow.getLayers() : 1;
            var inv = p.getInventory();
            List<Integer> slots = new ArrayList<>();
            int available = 0;
            for (int i = 0; i < 36 && available < units; i++) {
                ItemStack item = inv.getItem(i);
                if (item == null || item.getType() != work.getMaterial()) continue;
                String share =
                        item.getPersistentDataContainer()
                                .get(builds.kit.key("decor_crafted"), PersistentDataType.STRING);
                boolean matches =
                        tag.startsWith("crafted|")
                                ? share != null
                                        && tag.equals(
                                                "crafted|"
                                                        + work.getMaterial().getKey()
                                                        + "|"
                                                        + share)
                                : stock != null && stock.equals(decor.def(item).orElse(null));
                if (matches) {
                    slots.add(i);
                    available += item.getAmount();
                }
            }
            if (available < units) {
                missing++;
                return;
            }
            for (int slot : slots) {
                ItemStack stack = Objects.requireNonNull(inv.getItem(slot));
                int n = Math.min(stack.getAmount(), units);
                units -= n;
                original.put(slot, stack.clone());
                changes.put(
                        slot,
                        stack.getAmount() == n
                                ? new ItemStack(Material.AIR)
                                : stack.asQuantity(stack.getAmount() - n));
            }
        } else {
            // Older records, creative builds and non-standard items have no payment proof.
            Player actor = Bukkit.getPlayer(e.actor());
            if (actor == null
                    || !actor.isOnline()
                    || actor.isDead()
                    || !DockBag.active(actor)
                    || builds.kit.api().players().frozen(e.actor())
                    || !actor.getWorld().equals(w)
                    || actor.getGameMode() != GameMode.SURVIVAL
                    || stock == null
                    || !tag.equals(stock.id().toString())
                    || !e.paidFor(tag)
                    || DockMaterials.lookup(builds.kit, work.getMaterial())
                            .filter(stock::equals)
                            .isEmpty()) {
                withheld++;
                return;
            }
            recipient = actor;
            var def = stock;
            ItemStack refund =
                    refunds.computeIfAbsent(work.getMaterial(), ignored -> decor.item(def, 1));
            var inv = actor.getInventory();
            int slot = inv.firstEmpty();
            for (int i = 0; i < 36; i++) {
                var current = inv.getItem(i);
                if (current != null
                        && current.getAmount() < current.getMaxStackSize()
                        && current.isSimilar(refund)) {
                    slot = i;
                    original.put(i, current.clone());
                    changes.put(i, current.asQuantity(current.getAmount() + 1));
                    break;
                }
            }
            if (slot < 0 || slot >= 36) {
                withheld++;
                return;
            }
            if (changes.isEmpty()) {
                original.put(slot, new ItemStack(Material.AIR));
                changes.put(slot, refund.clone());
            }
        }
        var inventory = recipient.getInventory();
        var old = b.getBlockData();
        String oldTag = builds.read(b, "d_");
        try {
            b.setBlockData(prior, false);
            if (!b.getBlockData().equals(prior))
                throw new IllegalStateException("Block write refused");
            builds.put(b, "d_", restore ? tag : "");
            builds.put(b, "build_", e.previous());
            changes.forEach(inventory::setItem);
        } catch (RuntimeException failure) {
            original.forEach(inventory::setItem);
            b.setBlockData(old, false);
            builds.put(b, "d_", oldTag);
            builds.put(b, "build_", e.stamp());
            throw failure;
        }
        done.add(e.revision());
        if (!restore) {
            returned++;
            builds.kit.api().players().saveSoon(recipient.getUniqueId());
        }
    }
}
