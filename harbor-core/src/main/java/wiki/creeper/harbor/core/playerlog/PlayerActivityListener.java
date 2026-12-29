package wiki.creeper.harbor.core.playerlog;

import io.papermc.paper.event.player.AsyncChatEvent;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.block.DoubleChest;
import org.bukkit.entity.Entity;
import org.bukkit.entity.Item;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.block.BlockBreakEvent;
import org.bukkit.event.block.BlockPlaceEvent;
import org.bukkit.event.block.SignChangeEvent;
import org.bukkit.event.entity.EntityPickupItemEvent;
import org.bukkit.event.entity.EntityRemoveEvent;
import org.bukkit.event.entity.PlayerDeathEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryOpenEvent;
import org.bukkit.event.inventory.InventoryPickupItemEvent;
import org.bukkit.event.inventory.InventoryType;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerCommandPreprocessEvent;
import org.bukkit.event.player.PlayerDropItemEvent;
import org.bukkit.event.player.PlayerGameModeChangeEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerKickEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.inventory.BlockInventoryHolder;
import org.bukkit.inventory.Inventory;
import org.bukkit.inventory.InventoryHolder;
import org.bukkit.inventory.ItemStack;
import org.jspecify.annotations.Nullable;

/**
 * Records what players do on this server into player_log: sessions, chat, commands, deaths, item
 * drops and pickups, container changes (open → close difference), sign text, world and game mode
 * changes, command teleports and (off by default) block changes. Each group can be turned off in
 * balance.yml {@code player_log.<group>}.
 */
public final class PlayerActivityListener implements Listener {

    private static final PlainTextComponentSerializer PLAIN =
            PlainTextComponentSerializer.plainText();
    private static final int CONTAINER_ITEMS_SHOWN = 12;

    private final PlayerLogWriter log;
    private final Map<UUID, Long> joinedAt = new ConcurrentHashMap<>();
    private final Map<UUID, OpenContainer> open = new HashMap<>();

    private record OpenContainer(
            Inventory inventory, String kind, @Nullable Location at, Map<String, Integer> before) {}

    public PlayerActivityListener(PlayerLogWriter log) {
        this.log = log;
    }

    // ------------------------------------------------------------------ Session

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player p = event.getPlayer();
        joinedAt.put(p.getUniqueId(), System.currentTimeMillis());
        if (!log.enabled("session", true)) {
            return;
        }
        String brand = p.getClientBrandName();
        log.record(
                p.getUniqueId(),
                "session",
                "session.join",
                "name="
                        + p.getName()
                        + " mode="
                        + p.getGameMode().name().toLowerCase(Locale.ROOT)
                        + (brand == null ? "" : " client=" + brand),
                p.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player p = event.getPlayer();
        // Disconnecting with a chest open: the close event may come after this, record it now
        OpenContainer still = open.remove(p.getUniqueId());
        if (still != null) {
            finish(p, still);
        }
        Long since = joinedAt.remove(p.getUniqueId());
        if (!log.enabled("session", true)) {
            return;
        }
        String stay =
                since == null
                        ? ""
                        : " stay=" + LogText.duration((System.currentTimeMillis() - since) / 1000);
        log.record(
                p.getUniqueId(),
                "session",
                "session.quit",
                "reason=" + event.getReason().name().toLowerCase(Locale.ROOT) + stay,
                p.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onKick(PlayerKickEvent event) {
        if (!log.enabled("session", true)) {
            return;
        }
        Player p = event.getPlayer();
        log.record(
                p.getUniqueId(),
                "session",
                "session.kick",
                event.getCause().name().toLowerCase(Locale.ROOT) + " " + plain(event.reason()),
                p.getLocation());
    }

    // ------------------------------------------------------------------ Chat and commands

    /**
     * Only the native server-local fallback survives routing. Private channels log at their source.
     */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        if (!log.enabled("chat", true)) {
            return;
        }
        // Async thread: no location (reading it here is not thread safe)
        log.record(
                event.getPlayer().getUniqueId(),
                "chat",
                "chat.server",
                wiki.creeper.harbor.common.chat.ChatChannel.detail(
                        "route=local", PLAIN.serialize(event.message())));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onCommand(PlayerCommandPreprocessEvent event) {
        boolean command = log.enabled("command", true);
        boolean chat = !event.isCancelled() && log.enabled("chat", true);
        if (!command && !chat) return;
        Set<String> masked =
                LogText.words(
                        log.balance()
                                .string("player_log.mask_commands")
                                .orElse("login l register reg changepassword"));
        Player p = event.getPlayer();
        if (chat) {
            var submitted = LogText.submitted(event.getMessage(), masked);
            if (submitted != null) {
                log.record(
                        p.getUniqueId(),
                        "chat",
                        submitted.channel().action(),
                        wiki.creeper.harbor.common.chat.ChatChannel.detail(
                                submitted.context(), submitted.message()));
            }
        }
        if (!command) return;
        String line = LogText.maskCommand(event.getMessage(), masked);
        log.record(
                p.getUniqueId(),
                "command",
                event.isCancelled() ? "command.blocked" : "command.run",
                line,
                p.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onSign(SignChangeEvent event) {
        if (!log.enabled("sign", true)) {
            return;
        }
        StringBuilder text = new StringBuilder();
        for (Component line : event.lines()) {
            String s = plain(line);
            if (!s.isBlank()) {
                if (!text.isEmpty()) {
                    text.append(" / ");
                }
                text.append(s);
            }
        }
        if (text.isEmpty()) {
            return;
        }
        log.record(
                event.getPlayer().getUniqueId(),
                "sign",
                "sign.edit",
                event.getSide().name().toLowerCase(Locale.ROOT) + ": " + text,
                event.getBlock().getLocation());
    }

    // ------------------------------------------------------------------ Death

    @EventHandler(priority = EventPriority.MONITOR)
    public void onDeath(PlayerDeathEvent event) {
        if (!log.enabled("death", true)) {
            return;
        }
        Player p = event.getEntity();
        Player killer = p.getKiller();
        Component message = event.deathMessage();
        StringBuilder detail = new StringBuilder();
        detail.append(message == null ? "died" : plain(message));
        if (killer != null) {
            detail.append(" | killer=").append(killer.getName());
        }
        // What was lost: the exact items left on the ground (inquiries about lost gear)
        Map<String, Integer> dropped = new HashMap<>();
        for (ItemStack stack : event.getDrops()) {
            if (stack != null && !stack.isEmpty()) {
                dropped.merge(log.key(stack), stack.getAmount(), Integer::sum);
            }
        }
        detail.append(" | drops=")
                .append(dropped.isEmpty() ? "none" : LogText.diff(Map.of(), dropped, 40));
        detail.append(" xp=").append(event.getDroppedExp());
        if (event.getKeepInventory()) {
            detail.append(" keep_inventory");
        }
        log.record(p.getUniqueId(), "death", "death", detail.toString(), p.getLocation());
    }

    // ------------------------------------------------------------------ Items

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onDrop(PlayerDropItemEvent event) {
        if (!log.enabled("item", true)) {
            return;
        }
        Player p = event.getPlayer();
        Item item = event.getItemDrop();
        log.record(
                p.getUniqueId(),
                "item",
                "item.drop",
                log.describe(item.getItemStack()),
                item.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPickup(EntityPickupItemEvent event) {
        if (!log.enabled("item", true)) {
            return;
        }
        Item item = event.getItem();
        if (!(event.getEntity() instanceof Player p)) {
            // A mob (fox, zombie...) took a player's dropped item
            UUID owner = item.getThrower();
            if (owner != null) {
                lost(item, owner, "mob:" + event.getEntity().getType().getKey().getKey());
            }
            return;
        }
        String detail = log.describe(item.getItemStack());
        UUID thrower = item.getThrower();
        if (thrower != null && !thrower.equals(p.getUniqueId())) {
            // Picked up what someone else dropped: the hand-over trail between players
            Player from = Bukkit.getPlayer(thrower);
            detail += " from=" + (from != null ? from.getName() : thrower.toString());
        }
        log.record(p.getUniqueId(), "item", "item.pickup", detail, item.getLocation());
    }

    /**
     * A player's dropped item left the world without being picked up: despawned, burned, fell into
     * the void, exploded, or was sucked into a hopper. Logged on the thrower.
     */
    @EventHandler(priority = EventPriority.MONITOR)
    public void onItemGone(EntityRemoveEvent event) {
        if (!(event.getEntity() instanceof Item item) || !log.enabled("item", true)) {
            return;
        }
        UUID thrower = item.getThrower();
        if (thrower == null) {
            return;
        }
        String cause =
                switch (event.getCause()) {
                    case DESPAWN -> "despawn";
                    case DEATH -> "destroyed";
                    case OUT_OF_WORLD -> "void";
                    case EXPLODE -> "explosion";
                    default -> null;
                };
        if (cause != null) {
            lost(item, thrower, cause);
        }
    }

    /** A hopper (or hopper minecart) took a player's dropped item. */
    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onHopperPickup(InventoryPickupItemEvent event) {
        Item item = event.getItem();
        UUID thrower = item.getThrower();
        if (thrower != null && log.enabled("item", true)) {
            lost(item, thrower, "hopper");
        }
    }

    private void lost(Item item, UUID thrower, String cause) {
        log.record(
                thrower,
                "item",
                "item.lost",
                log.describe(item.getItemStack()) + " cause=" + cause,
                item.getLocation());
    }

    // ------------------------------------------------------------------ Containers

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onOpen(InventoryOpenEvent event) {
        if (!(event.getPlayer() instanceof Player p) || !log.enabled("container", true)) {
            return;
        }
        Inventory top = event.getInventory();
        String kind = containerKind(top);
        if (kind == null) {
            return;
        }
        open.put(p.getUniqueId(), new OpenContainer(top, kind, top.getLocation(), counts(top)));
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onClose(InventoryCloseEvent event) {
        if (!(event.getPlayer() instanceof Player p)) {
            return;
        }
        OpenContainer c = open.remove(p.getUniqueId());
        if (c == null) {
            return;
        }
        if (!c.inventory().equals(event.getInventory())) {
            // Not the tracked one (a menu opened over it): keep waiting for the right close
            open.put(p.getUniqueId(), c);
            return;
        }
        finish(p, c);
    }

    private void finish(Player p, OpenContainer c) {
        String diff = LogText.diff(c.before(), counts(c.inventory()), CONTAINER_ITEMS_SHOWN);
        if (diff.isEmpty()) {
            return;
        }
        Location at = c.at();
        log.record(
                p.getUniqueId(),
                "container",
                "container.change",
                c.kind() + ": " + diff,
                at != null ? at : p.getLocation());
    }

    /**
     * Storage that other players can reach or that keeps items: block containers, double chests,
     * entity storage (chest boats, donkeys) and the ender chest. Plugin menus (custom holders) are
     * skipped.
     */
    private static @Nullable String containerKind(Inventory inv) {
        if (inv.getType() == InventoryType.ENDER_CHEST) {
            return "ender_chest";
        }
        InventoryHolder holder = inv.getHolder(false);
        if (holder instanceof BlockInventoryHolder || holder instanceof DoubleChest) {
            return inv.getType().name().toLowerCase(Locale.ROOT);
        }
        if (holder instanceof Entity e && !(holder instanceof Player)) {
            return e.getType().getKey().getKey();
        }
        return null;
    }

    private Map<String, Integer> counts(Inventory inv) {
        Map<String, Integer> out = new HashMap<>();
        for (ItemStack stack : inv.getContents()) {
            if (stack != null && !stack.isEmpty()) {
                out.merge(log.key(stack), stack.getAmount(), Integer::sum);
            }
        }
        return out;
    }

    // ------------------------------------------------------------------ World

    @EventHandler(priority = EventPriority.MONITOR)
    public void onWorld(PlayerChangedWorldEvent event) {
        if (!log.enabled("move", true)) {
            return;
        }
        Player p = event.getPlayer();
        log.record(
                p.getUniqueId(),
                "move",
                "move.world",
                event.getFrom().getName() + " → " + p.getWorld().getName(),
                p.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onGameMode(PlayerGameModeChangeEvent event) {
        if (!log.enabled("move", true)) {
            return;
        }
        Player p = event.getPlayer();
        log.record(
                p.getUniqueId(),
                "move",
                "move.gamemode",
                p.getGameMode().name().toLowerCase(Locale.ROOT)
                        + " → "
                        + event.getNewGameMode().name().toLowerCase(Locale.ROOT)
                        + " ("
                        + event.getCause().name().toLowerCase(Locale.ROOT)
                        + ")",
                p.getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onTeleport(PlayerTeleportEvent event) {
        if (!log.enabled("teleport", true)) {
            return;
        }
        String cause = event.getCause().name().toLowerCase(Locale.ROOT);
        Set<String> causes =
                LogText.words(
                        log.balance()
                                .string("player_log.teleport_causes")
                                .orElse("command spectate"));
        if (!causes.contains(cause)) {
            return;
        }
        Location to = event.getTo();
        var world = to.getWorld();
        log.record(
                event.getPlayer().getUniqueId(),
                "move",
                "move.teleport",
                cause
                        + " → "
                        + (world == null ? "?" : world.getName())
                        + " "
                        + to.getBlockX()
                        + " "
                        + to.getBlockY()
                        + " "
                        + to.getBlockZ(),
                event.getFrom());
    }

    // ------------------------------------------------------------------ Blocks (off by default)

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onBreak(BlockBreakEvent event) {
        if (!log.enabled("block", false)) {
            return;
        }
        log.record(
                event.getPlayer().getUniqueId(),
                "block",
                "block.break",
                event.getBlock().getType().getKey().getKey(),
                event.getBlock().getLocation());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onPlace(BlockPlaceEvent event) {
        if (!log.enabled("block", false)) {
            return;
        }
        log.record(
                event.getPlayer().getUniqueId(),
                "block",
                "block.place",
                event.getBlockPlaced().getType().getKey().getKey(),
                event.getBlockPlaced().getLocation());
    }

    private static String plain(Component component) {
        return PLAIN.serialize(component);
    }
}
