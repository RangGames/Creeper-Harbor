package wiki.creeper.harbor.world.ship;

import java.nio.ByteBuffer;
import java.util.Optional;
import java.util.UUID;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.ChestBoat;
import org.bukkit.entity.Player;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.db.SqlConsumer;
import wiki.creeper.harbor.core.api.InventoryLink;
import wiki.creeper.harbor.world.WorldKit;
import wiki.creeper.harbor.world.content.ShipDef;

/**
 * Cargo hold. Opened as a chest GUI (opening a chest boat or /선박 화물) and saved with the owner's
 * inventory. Main thread only.
 */
final class ShipCargo {

    /** Cargo GUI. */
    private final class Cargo implements InventoryHolder, InventoryLink {
        final long shipId;
        final UUID owner;
        @Nullable Inventory inventory;
        byte @Nullable [] closed;
        boolean closing;

        Cargo(long shipId, UUID owner) {
            this.shipId = shipId;
            this.owner = owner;
        }

        @Override
        public UUID owner() {
            return owner;
        }

        @Override
        public String storageKey() {
            return "world:cargo:" + shipId;
        }

        @Override
        public SqlConsumer capture() {
            long id = shipId;
            UUID player = owner;
            byte[] snapshot = bytes();
            return c -> ShipRepository.updateCargo(c, id, player, snapshot);
        }

        private byte[] bytes() {
            if (closed != null) return closed;
            byte[] bytes = ItemStack.serializeItemsAsBytes(getInventory().getContents());
            // The Core close listener can retry a failed read. Refresh the fleet on that path too.
            if (closing) {
                remember(this, bytes);
                closed = bytes;
            }
            return bytes;
        }

        @Override
        public Inventory getInventory() {
            Inventory inv = inventory;
            if (inv == null) {
                throw new IllegalStateException("화물 GUI가 아직 없습니다");
            }
            return inv;
        }
    }

    private final WorldKit kit;
    private final ShipFleet fleet;

    ShipCargo(WorldKit kit, ShipFleet fleet) {
        this.kit = kit;
        this.fleet = fleet;
    }

    /** Opening a chest boat opens the cargo GUI. */
    void onOpen(InventoryOpenEvent event) {
        if (event.getInventory().getHolder(false) instanceof ChestBoat boat
                && fleet.isShipBoat(boat.getUniqueId())
                && event.getPlayer() instanceof Player player) {
            event.setCancelled(true);
            Long id = fleet.shipIdOf(boat.getUniqueId());
            Afloat a = id == null ? null : fleet.afloat(id);
            if (a != null) {
                var _ = kit.tasks().sync(() -> open(player, a));
            }
        }
    }

    /** /선박 화물: your own boat that you ride or that is within 8 blocks. */
    void open(Player player) {
        Optional<Afloat> a = fleet.aboardAfloat(player);
        if (a.isEmpty()) {
            a =
                    fleet.afloatList().stream()
                            .filter(x -> x.row.owner().equals(player.getUniqueId()))
                            .filter(
                                    x ->
                                            x.boat.getWorld().equals(player.getWorld())
                                                    && WorldKit.loc(x.boat)
                                                                    .distanceSquared(
                                                                            WorldKit.loc(player))
                                                            < 64)
                            .findFirst();
        }
        if (a.isEmpty()) {
            kit.send(player, "world.ship.cargo_far");
            return;
        }
        open(player, a.get());
    }

    private void open(Player player, Afloat a) {
        if (!a.row.owner().equals(player.getUniqueId())) {
            kit.send(player, "world.ship.not_owner");
            return;
        }
        if (!player.isOnline()
                || kit.api().players().frozen(player.getUniqueId())
                || fleet.afloat(a.row.shipId()) != a) return;
        if (player.getOpenInventory().getTopInventory().getHolder(false) instanceof Cargo) return;
        Optional<ShipDef> def = fleet.def(a.row.type());
        int slots = def.map(d -> ShipMath.cargo(d, a.row.upgrades())).orElse(0);
        if (slots <= 0) {
            kit.send(player, "world.ship.no_cargo");
            return;
        }
        Cargo holder = new Cargo(a.row.shipId(), a.row.owner());
        Inventory inv =
                Bukkit.createInventory(
                        holder,
                        slots,
                        kit.api()
                                .messages()
                                .get(
                                        "world.ship.cargo_title",
                                        Placeholder.unparsed(
                                                "name", def.map(ShipDef::name).orElse(""))));
        holder.inventory = inv;
        byte[] raw = a.row.cargo();
        if (raw != null) {
            try {
                validateCargo(raw);
                ItemStack[] items = ItemStack.deserializeItemsFromBytes(raw);
                for (int i = slots; i < items.length; i++) {
                    if (items[i] != null && !items[i].isEmpty())
                        throw new IllegalArgumentException("Cargo exceeds capacity");
                }
                for (int i = 0; i < Math.min(items.length, slots); i++) {
                    inv.setItem(i, items[i]);
                }
            } catch (RuntimeException e) {
                kit.log().warn("화물을 읽지 못했습니다 {}: {}", a.row.shipId(), String.valueOf(e));
                kit.send(player, "world.ship.cargo_unreadable");
                return;
            }
        }
        player.openInventory(inv);
        if (player.getOpenInventory().getTopInventory().equals(inv)) kit.journey(player, "cargo");
    }

    /** Paper v1: reject corrupt sizes before deserialization allocates arrays from the stream. */
    static void validateCargo(byte[] bytes) {
        ByteBuffer buffer = ByteBuffer.wrap(bytes);
        if (buffer.remaining() < 5 || buffer.get() != 1)
            throw new IllegalArgumentException("Cargo header");
        int slots = buffer.getInt();
        if (slots < 1 || slots > 54) throw new IllegalArgumentException("Cargo size");
        for (int i = 0; i < slots; i++) {
            if (buffer.remaining() < 4) throw new IllegalArgumentException("Cargo truncated");
            int length = buffer.getInt();
            if (length < 0 || length > buffer.remaining())
                throw new IllegalArgumentException("Cargo item size");
            buffer.position(buffer.position() + length);
        }
        if (buffer.hasRemaining()) throw new IllegalArgumentException("Cargo trailing bytes");
    }

    void onClose(InventoryCloseEvent event) {
        if (!(event.getInventory().getHolder(false) instanceof Cargo cargo)) {
            return;
        }
        if (cargo.closed != null || !cargo.owner.equals(event.getPlayer().getUniqueId())) return;
        cargo.closing = true;
        cargo.bytes();
    }

    private void remember(Cargo cargo, byte[] bytes) {
        Afloat a = fleet.afloat(cargo.shipId);
        if (a != null) {
            a.row = a.row.withCargo(bytes);
            fleet.replace(a.row);
        } else {
            fleet.rows(cargo.owner).stream()
                    .filter(r -> r.shipId() == cargo.shipId)
                    .findFirst()
                    .ifPresent(r -> fleet.replace(r.withCargo(bytes)));
        }
        // Core's close listener captures these bytes with the next inventory snapshot.
    }
}
