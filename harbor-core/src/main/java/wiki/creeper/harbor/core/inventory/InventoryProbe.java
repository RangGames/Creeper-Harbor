package wiki.creeper.harbor.core.inventory;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.atomic.AtomicBoolean;
import org.bukkit.Material;
import org.bukkit.NamespacedKey;
import org.bukkit.inventory.ItemStack;
import org.bukkit.persistence.PersistentDataType;
import wiki.creeper.harbor.common.db.Database;
import wiki.creeper.harbor.common.session.ClaimResult;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.core.api.DockBag;
import wiki.creeper.harbor.core.task.Tasks;

/** Console-only handoff check. Neither the UUID nor the items can be supplied by a caller. */
record InventoryProbe(String server, Database db, SessionLocks locks, Tasks tasks) {
    private static final UUID ID =
            UUID.nameUUIDFromBytes(
                    "harbor:internal/inventory-roundtrip-v1".getBytes(StandardCharsets.UTF_8));
    private static final List<String> ROUTE =
            List.of("play", "island", "play", "lobby", "play", "instance", "play");
    private static final System.Logger LOG = System.getLogger("Harbor/InventoryProbe");
    private static final AtomicBoolean RUNNING = new AtomicBoolean();

    void run(int stage) {
        if (!server.equals(ROUTE.get(stage)) || !RUNNING.compareAndSet(false, true)) {
            LOG.log(System.Logger.Level.WARNING, "inventory-probe wrong server or already running");
            return;
        }
        var _ =
                tasks.async(
                        () -> {
                            try {
                                handoff(stage);
                                LOG.log(
                                        System.Logger.Level.INFO,
                                        "inventory-probe stage=" + stage + " PASS " + server);
                            } catch (Exception e) {
                                LOG.log(
                                        System.Logger.Level.ERROR,
                                        "inventory-probe stage=" + stage + " FAIL",
                                        e);
                            } finally {
                                RUNNING.set(false);
                            }
                        });
    }

    private void handoff(int stage) throws SQLException {
        if (stage == 0) check(locks.inspect(ID).isEmpty(), "session exists");
        var claim = locks.claim(ID, server);
        check(claim != ClaimResult.BUSY, "busy");
        boolean sent = false;
        try {
            check(
                    claim == (stage == 0 ? ClaimResult.CLAIMED : ClaimResult.HANDOFF_CLAIMED),
                    "unexpected owner");
            check(locks.claim(ID, "probe-wrong") == ClaimResult.BUSY, "duplicate owner");
            Optional<InventoryData> input =
                    db.tx(
                            c -> {
                                guard(c, stage);
                                return stage == 0
                                        ? Optional.empty()
                                        : InventoryRepository.load(c, ID);
                            });
            InventoryData result =
                    CompletableFuture.supplyAsync(() -> simulate(stage, input), tasks.main())
                            .join();
            boolean last = stage == ROUTE.size() - 1;
            db.txVoid(
                    c -> {
                        guard(c, stage);
                        if (last) {
                            try (var ps =
                                    c.prepareStatement(
                                            "DELETE FROM player_inventory WHERE uuid=? AND server=?")) {
                                ps.setString(1, ID.toString());
                                ps.setString(2, "probe-" + (stage - 1));
                                check(ps.executeUpdate() == 1, "cleanup");
                            }
                            check(InventoryRepository.load(c, ID).isEmpty(), "residue");
                        } else InventoryRepository.save(c, ID, "probe-" + stage, result.encode());
                    });
            if (!last) {
                String next = ROUTE.get(stage + 1);
                sent = locks.beginHandoff(ID, server, next, UUID.randomUUID().toString());
                check(sent, "handoff");
                check(locks.claim(ID, "probe-wrong") == ClaimResult.BUSY, "wrong target");
            }
        } finally {
            if (!sent) check(locks.release(ID, server), "release");
        }
    }

    private static void guard(Connection c, int stage) throws SQLException {
        try (var ps = c.prepareStatement("SELECT uuid FROM players WHERE uuid=? FOR UPDATE")) {
            ps.setString(1, ID.toString());
            try (var rs = ps.executeQuery()) {
                check(!rs.next(), "real player");
            }
        }
        try (var ps =
                c.prepareStatement("SELECT server FROM player_inventory WHERE uuid=? FOR UPDATE")) {
            ps.setString(1, ID.toString());
            try (var rs = ps.executeQuery()) {
                if (rs.next()) {
                    String tag = rs.getString(1);
                    check(
                            stage == 0
                                    ? tag.matches("probe-[0-5]")
                                    : tag.equals("probe-" + (stage - 1)),
                            "unexpected record");
                } else check(stage == 0, "missing record");
            }
        }
    }

    private static InventoryData simulate(int stage, Optional<InventoryData> input) {
        try {
            var data =
                    ItemStack.of(Material.PAPER)
                            .getItemMeta()
                            .getPersistentDataContainer()
                            .getAdapterContext()
                            .newPersistentDataContainer();
            ItemStack[] play = new ItemStack[41],
                    dock = new ItemStack[41],
                    ender = new ItemStack[54];
            for (int i = 0; i < 36; i++) play[i] = ItemStack.of(Material.APPLE, i + 1);
            play[36] = ItemStack.of(Material.IRON_BOOTS);
            play[37] = ItemStack.of(Material.IRON_LEGGINGS);
            play[38] = ItemStack.of(Material.IRON_CHESTPLATE);
            play[39] = ItemStack.of(Material.GOLDEN_HELMET);
            play[40] = ItemStack.of(Material.SHIELD);
            for (int i = 0; i < ender.length; i++)
                ender[i] = ItemStack.of(Material.MELON_SLICE, i + 2);
            dock[4] = decor(13);
            if (stage >= 2) dock[17] = decor(3);
            DockBag.Exchange current;
            if (stage == 0) {
                var first = DockBag.exchange(data, play, 5, true);
                compare(new ItemStack[41], first.items());
                current = DockBag.exchange(data, dock, 4, false);
                DockBag.defer(data, List.of(ItemStack.of(Material.DIAMOND, 11), decor(7)));
            } else {
                var in = input.orElseThrow();
                data.readFromBytes(in.pdc(), true);
                compare(ender, ItemStack.deserializeItemsFromBytes(in.ender()));
                current =
                        new DockBag.Exchange(
                                ItemStack.deserializeItemsFromBytes(in.contents()), in.heldSlot());
            }
            for (String key : List.of("pending_play", "pending_dock")) {
                var bytes =
                        data.get(
                                new NamespacedKey("harbor-world", key),
                                PersistentDataType.BYTE_ARRAY);
                compare(
                        new ItemStack[] {
                            key.equals("pending_play")
                                    ? ItemStack.of(Material.DIAMOND, 11)
                                    : decor(7)
                        },
                        ItemStack.deserializeItemsFromBytes(Objects.requireNonNull(bytes)));
            }
            boolean active = stage == 2;
            for (int turn = 0; turn < 3; turn++) {
                compare(active ? dock : play, current.items());
                check(current.slot() == (active ? 4 : 5), "held slot");
                if (turn < 2 || stage == 1 || stage == 2) {
                    active = !active;
                    current = DockBag.exchange(data, current.items(), current.slot(), active);
                }
            }
            if (stage == 1) current.items()[17] = decor(3);
            return new InventoryData(
                    ItemStack.serializeItemsAsBytes(current.items()),
                    ItemStack.serializeItemsAsBytes(ender),
                    data.serializeToBytes(),
                    7,
                    0.5f,
                    100,
                    20,
                    20,
                    5,
                    0,
                    current.slot(),
                    List.of());
        } catch (IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
    }

    private static ItemStack decor(int amount) {
        var item = ItemStack.of(Material.OAK_PLANKS, amount);
        item.editPersistentDataContainer(
                d ->
                        d.set(
                                new NamespacedKey("harbor-world", "decor"),
                                PersistentDataType.STRING,
                                "harbor:decor/oak_planks"));
        return item;
    }

    private static void compare(ItemStack[] expected, ItemStack[] actual) {
        check(expected.length == actual.length, "length");
        for (int i = 0; i < actual.length; i++) {
            var a = expected[i];
            var b = actual[i];
            check(
                    (a == null || a.isEmpty())
                            ? b == null || b.isEmpty()
                            : b != null && a.isSimilar(b) && a.getAmount() == b.getAmount(),
                    "slot " + i);
        }
    }

    private static void check(boolean condition, String message) {
        if (!condition) throw new IllegalStateException(message);
    }
}
