package wiki.creeper.harbor.world.housing;

import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import org.bukkit.*;
import org.bukkit.block.Block;
import org.bukkit.entity.Player;
import org.bukkit.event.block.*;
import org.bukkit.persistence.PersistentDataType;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.housing.BuildHistory.Edit;
import wiki.creeper.harbor.world.housing.FleetRights.Permission;
import wiki.creeper.harbor.world.housing.HousingManager.PlotState;

/** Main-thread gates and chunk-local version stamps. SQL work is serialized in bounded batches. */
final class FleetBuild {
    final WorldKit kit;
    final PlotStore store;
    @Nullable DecorManager decor;

    private record Key(UUID fleet, UUID player) {}

    private final Map<Key, BuildHistory.Burst> bursts = new HashMap<>();
    private final ArrayDeque<Edit> queue = new ArrayDeque<>();
    private CompletableFuture<Void> writing = CompletableFuture.completedFuture(null);
    private final Map<UUID, CompletableFuture<Void>> checkpoints = new HashMap<>();
    private int pending;
    private long retry;
    private @Nullable FleetRollback rollback;

    FleetBuild(WorldKit kit, PlotStore store) {
        this.kit = kit;
        this.store = store;
    }

    void start() {
        var _ =
                kit.tasks()
                        .timer(
                                1,
                                1,
                                () -> {
                                    flush();
                                    if (rollback != null && rollback.step()) rollback = null;
                                });
        var _ =
                kit.tasks()
                        .timer(
                                1200,
                                1200,
                                () -> {
                                    long now = System.currentTimeMillis();
                                    bursts.values()
                                            .removeIf(
                                                    v ->
                                                            v.blocked < now
                                                                    && (v.times.isEmpty()
                                                                            || v.times.getLast()
                                                                                    < now - 3000));
                                    var _ =
                                            kit.api()
                                                    .database()
                                                    .asyncVoid(c -> BuildHistory.prune(c, now))
                                                    .exceptionally(
                                                            e -> {
                                                                kit.log()
                                                                        .warn(
                                                                                "Fleet history cleanup failed",
                                                                                e);
                                                                return null;
                                                            });
                                });
    }

    private void flush() {
        if (!writing.isDone() || System.currentTimeMillis() < retry) return;
        if (pending > 0) {
            try {
                writing.join();
                for (int i = 0; i < pending; i++) {
                    var waiter = checkpoints.remove(queue.removeFirst().revision());
                    if (waiter != null) waiter.complete(null);
                }
            } catch (RuntimeException e) {
                kit.log().error("Fleet journal write failed; retrying", e);
                checkpoints.values().forEach(waiter -> waiter.completeExceptionally(e));
                checkpoints.clear();
                retry = System.currentTimeMillis() + 3000;
                pending = 0;
                return;
            }
            pending = 0;
        }
        if (queue.isEmpty()) return;
        List<Edit> batch = queue.stream().limit(256).toList();
        pending = batch.size();
        writing = kit.api().database().asyncVoid(c -> BuildHistory.write(c, batch));
    }

    void close() {
        if (queue.isEmpty()) return;
        try {
            writing.handle((v, e) -> true).get(5, TimeUnit.SECONDS);
            var rest = List.copyOf(queue);
            kit.api()
                    .database()
                    .asyncVoid(c -> BuildHistory.write(c, rest))
                    .get(10, TimeUnit.SECONDS);
        } catch (Exception e) {
            kit.log().error("Unflushed fleet edits: {}", queue.size(), e);
        }
    }

    // Wait only for the prefix present at the click. Later edits still have to match
    // their block stamp when applied, even if the preview was open for a long time.
    CompletableFuture<Void> recorded() {
        var last = queue.peekLast();
        if (last == null) return CompletableFuture.completedFuture(null);
        return checkpoints.computeIfAbsent(last.revision(), ignored -> new CompletableFuture<>());
    }

    private @Nullable PlotState fleet(Block b) {
        var state = store.stateAt(b.getLocation()).orElse(null);
        return state == null || state.info.builders().isEmpty() ? null : state;
    }

    boolean captain(Player p, PlotState state) {
        if (!p.isOnline()
                || p.isDead()
                || !DockBag.active(p)
                || kit.api().players().frozen(p.getUniqueId())
                || store.stateAt(WorldKit.loc(p)).orElse(null) != state
                || !PlotAccess.canModify(p, state)) return false;
        var m = state.rights.get(p.getUniqueId());
        return m != null && m.captain();
    }

    boolean captainHere(Player p) {
        return store.stateAt(WorldKit.loc(p)).filter(s -> captain(p, s)).isPresent();
    }

    void open(Player p) {
        store.stateAt(WorldKit.loc(p))
                .filter(s -> captain(p, s))
                .ifPresent(s -> new FleetBuildMenu(this, s, p).open(0));
    }

    void run(Player p, PlotState s, List<Edit> edits) {
        if (!captain(p, s) || edits.isEmpty()) return;
        if (rollback != null) {
            p.sendMessage("이미 복구 작업이 진행 중이에요.");
            return;
        }
        rollback = new FleetRollback(this, s, p, edits);
        p.sendMessage("건축 복구를 시작했어요. 완료될 때까지 선단 부두에 머물러 주세요.");
    }

    static boolean deny(Player p, String text) {
        p.sendActionBar(net.kyori.adventure.text.Component.text(text));
        return false;
    }

    boolean allowInstant(Player p) {
        var state = store.stateAt(WorldKit.loc(p)).orElse(null);
        if (state == null) return false;
        var m = state.rights.get(p.getUniqueId());
        return state.info.builders().isEmpty()
                || p.hasPermission("harbor.world.bypass")
                || (m != null && m.allows(Permission.INSTANT, System.currentTimeMillis()))
                || deny(p, "원터치 파괴는 선장의 허가가 필요해요.");
    }

    boolean extra(Player p, Block b, boolean placing) {
        var s = fleet(b);
        if (s == null || p.hasPermission("harbor.world.bypass")) return true;
        var m = s.rights.get(p.getUniqueId());
        return m != null
                && m.allows(
                        placing ? Permission.PLACE : Permission.BREAK, System.currentTimeMillis());
    }

    boolean allowPlace(BlockPlaceEvent e) {
        Block b = e.getBlockPlaced();
        PlotState state = fleet(b);
        if (state == null) return true;
        Player p = e.getPlayer();
        if (queue.size() >= 4096) return deny(p, "기록 저장이 지연되어 건축을 잠시 멈췄어요.");
        if (p.hasPermission("harbor.world.bypass")) return true;
        var m = state.rights.get(p.getUniqueId());
        long now = System.currentTimeMillis();
        if (m == null || !m.allows(Permission.PLACE, now)) return deny(p, "블록 설치는 선장의 허가가 필요해요.");
        if (!m.allows(Permission.BREAK, now)) {
            if (e instanceof BlockMultiPlaceEvent multi) {
                for (var old : multi.getReplacedBlockStates())
                    if (!empty(old.getType()) && !owned(old.getBlock(), p))
                        return deny(p, "다른 선원의 블록은 덮어쓸 수 없어요.");
            } else if (!empty(e.getBlockReplacedState().getType()) && !owned(b, p))
                return deny(p, "다른 선원의 블록은 덮어쓸 수 없어요.");
        }
        return true;
    }

    private static boolean empty(Material m) {
        return m.isAir() || m == Material.WATER;
    }

    private boolean owned(Block b, Player p) {
        return stamp(b).endsWith("/" + p.getUniqueId());
    }

    boolean allowBreak(Player p, Block b, boolean count) {
        var s = fleet(b);
        if (s == null) return true;
        if (queue.size() >= 4096) return deny(p, "기록 저장이 지연되어 건축을 잠시 멈췄어요.");
        if (p.hasPermission("harbor.world.bypass")) return true;
        var m = s.rights.get(p.getUniqueId());
        var hand = p.getInventory().getItemInMainHand();
        boolean instant = DockTool.matches(hand) && DockTool.mode(hand) == DockTool.Mode.INSTANT;
        long now = System.currentTimeMillis();
        if (m == null || !m.mayBreak(owned(DockMaterials.anchor(b), p), instant, now))
            return deny(
                    p,
                    instant && (m == null || !m.allows(Permission.INSTANT, now))
                            ? "원터치 파괴는 선장의 허가가 필요해요."
                            : "본인이 설치한 블록만 부술 수 있어요.");
        if (!m.allows(Permission.BREAK, now)) {
            for (var side :
                    List.of(org.bukkit.block.BlockFace.UP, org.bukkit.block.BlockFace.DOWN)) {
                int y = b.getY() + side.getModY();
                if (y < b.getWorld().getMinHeight() || y >= b.getWorld().getMaxHeight()) continue;
                var other = b.getRelative(side);
                if (other.getBlockData() instanceof org.bukkit.block.data.type.Lantern lamp
                        && lamp.isHanging() == (side == org.bukkit.block.BlockFace.DOWN)
                        && !owned(other, p)) return deny(p, "다른 선원의 등불이 연결되어 있어요.");
            }
        }
        if (m.captain()) return true;
        var burst =
                bursts.computeIfAbsent(
                        new Key(s.info.owner(), p.getUniqueId()), k -> new BuildHistory.Burst());
        if (burst.blocked > now) return deny(p, "연속 파괴 제한 중이에요. 잠시 기다려 주세요.");
        if (count && !burst.permit(now)) {
            for (var entry : s.rights.entrySet())
                if (entry.getValue().captain()) {
                    Player leader = Bukkit.getPlayer(entry.getKey());
                    if (leader != null)
                        leader.sendMessage(p.getName() + " 님의 연속 파괴를 감지해 30초간 파괴를 제한했어요.");
                }
            kit.log().warn("Fleet {} burst by {}", s.info.owner(), p.getUniqueId());
            return deny(p, "연속 파괴로 30초간 파괴가 제한됐어요.");
        }
        return true;
    }

    private NamespacedKey key(Block b, String prefix) {
        return kit.key(prefix + (b.getX() & 15) + "_" + b.getY() + "_" + (b.getZ() & 15));
    }

    String stamp(Block b) {
        return read(b, "build_");
    }

    String read(Block b, String prefix) {
        return b.getChunk()
                .getPersistentDataContainer()
                .getOrDefault(key(b, prefix), PersistentDataType.STRING, "");
    }

    void put(Block b, String prefix, String v) {
        var data = b.getChunk().getPersistentDataContainer();
        if (v.isEmpty()) data.remove(key(b, prefix));
        else data.set(key(b, prefix), PersistentDataType.STRING, v);
    }

    private String payment(BlockPlaceEvent e) {
        var manager = decor;
        var item = e.getItemInHand();
        var b = e.getBlockPlaced();
        if (manager == null
                || !e.getBlockReplacedState().getType().isAir()
                || e.getPlayer().getGameMode() != GameMode.SURVIVAL
                || item.getType() != b.getType()
                || DockMaterials.units(b) != 1) return "";
        var stock = DockMaterials.lookup(kit, b.getType()).orElse(null);
        if (stock == null || !manager.item(stock, 1).isSimilar(item)) return "";
        return "paid|" + stock.id();
    }

    void placed(BlockPlaceEvent e) {
        if (fleet(e.getBlockPlaced()) == null) return;
        if (e instanceof BlockMultiPlaceEvent multi) {
            for (var old : multi.getReplacedBlockStates())
                record(
                        e.getPlayer(),
                        old.getBlock(),
                        old.getBlockData().getAsString(),
                        old.getBlock().getBlockData().getAsString(),
                        "!multi");
        } else {
            var b = e.getBlockPlaced();
            record(
                    e.getPlayer(),
                    b,
                    e.getBlockReplacedState().getBlockData().getAsString(),
                    b.getBlockData().getAsString(),
                    payment(e));
        }
    }

    void broken(BlockBreakEvent e) {
        Block b = DockMaterials.anchor(e.getBlock());
        if (fleet(b) == null) return;
        record(
                e.getPlayer(),
                b,
                b.getBlockData().getAsString(),
                "minecraft:air",
                b.getState(false) instanceof org.bukkit.block.TileState ? "!tile" : read(b, "d_"));
    }

    private void record(Player p, Block b, String before, String after, String tag) {
        var state = fleet(b);
        if (state == null) return;
        Edit edit =
                new Edit(
                        UUID.randomUUID(),
                        state.info.owner(),
                        state.info.plotId(),
                        p.getUniqueId(),
                        p.getName(),
                        System.currentTimeMillis(),
                        b.getX(),
                        b.getY(),
                        b.getZ(),
                        before,
                        after,
                        stamp(b),
                        tag);
        put(b, "build_", edit.stamp());
        queue.add(edit);
    }
}
