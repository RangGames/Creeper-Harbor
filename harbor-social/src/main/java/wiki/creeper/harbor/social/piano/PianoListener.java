package wiki.creeper.harbor.social.piano;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import net.kyori.adventure.sound.Sound;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Material;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.inventory.ClickType;
import org.bukkit.event.inventory.InventoryClickEvent;
import org.bukkit.event.inventory.InventoryCloseEvent;
import org.bukkit.event.inventory.InventoryDragEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.server.PluginDisableEvent;
import org.bukkit.plugin.java.JavaPlugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.id.HarborId;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.core.api.event.FurnitureInteractEvent;
import wiki.creeper.harbor.core.gui.Menu;
import wiki.creeper.harbor.social.Icons;
import wiki.creeper.harbor.social.Social;

/**
 * Piano furniture (proposed): right-click picks the basic or the grand piano, and every key pressed
 * sounds from the piano for everyone within {@code social.piano.range} blocks, softer the farther
 * away they stand (the client's linear fall-off over the sound's attenuation distance, which the
 * pack sets to the same range). One player plays a piano at a time. Main thread.
 *
 * <p>The samples are played straight from the pack instead of through {@code HarborSounds}: that
 * reaches only players within 16 × volume blocks and goes by sounds.yml settings, while the piano
 * needs its own range at any loudness.
 */
final class PianoListener implements Listener {

    /** Clicks on the furniture closer than this are one click (milliseconds). */
    private static final long DEBOUNCE = 500;

    /** Sound height above the piano's floor. */
    private static final double SOUND_HEIGHT = 1.0;

    private final Social social;

    /** Piano hitbox → who plays it. */
    private final Map<UUID, UUID> players = new HashMap<>();

    private final Map<UUID, Long> last = new HashMap<>();

    PianoListener(Social social) {
        this.social = social;
    }

    private PianoBalance bal() {
        return PianoBalance.of(social.api().content().snapshot().single(Balance.TYPE));
    }

    private MessageService msg() {
        return social.api().messages();
    }

    @EventHandler(priority = EventPriority.HIGH)
    public void onFurniture(FurnitureInteractEvent event) {
        if (event.pickup()
                || HarborId.tryParse(bal().furniture())
                        .filter(id -> id.equals(event.furniture()))
                        .isEmpty()) {
            return;
        }
        event.setCancelled(true);
        Player player = event.player();
        long now = System.currentTimeMillis();
        Long before = last.put(player.getUniqueId(), now);
        if (before != null && now - before < DEBOUNCE) {
            return;
        }
        UUID piano = event.entity().getUniqueId();
        if (busy(piano, player)) {
            return;
        }
        Location origin = event.location().add(0, SOUND_HEIGHT, 0);
        choose(player, piano, origin);
    }

    /** Tells the player and returns true if someone else is playing this piano. */
    private boolean busy(UUID piano, Player player) {
        UUID by = players.get(piano);
        if (by == null || by.equals(player.getUniqueId())) {
            return false;
        }
        Player other = Bukkit.getPlayer(by);
        if (other == null
                || !(other.getOpenInventory().getTopInventory().getHolder(false)
                        instanceof PianoScreen screen)
                || !screen.piano().equals(piano)) {
            players.remove(piano);
            return false;
        }
        social.send(player, "social.piano.in_use", Social.name(other.getName()));
        return true;
    }

    private void choose(Player player, UUID piano, Location origin) {
        Menu menu = new Menu(msg().get("social.piano.choose_title"), 1);
        menu.button(
                2,
                Icons.of(
                        Material.MUSIC_DISC_STRAD,
                        msg().get("social.piano.basic_name"),
                        List.of(msg().get("social.piano.basic_lore"))),
                e -> open(player, PianoScreen.Kind.BASIC, piano, origin));
        menu.button(
                6,
                Icons.of(
                        Material.MUSIC_DISC_PIGSTEP,
                        msg().get("social.piano.grand_name"),
                        List.of(msg().get("social.piano.grand_lore"))),
                e -> open(player, PianoScreen.Kind.GRAND, piano, origin));
        menu.detached().open(player);
    }

    private void open(Player player, PianoScreen.Kind kind, UUID piano, Location origin) {
        if (busy(piano, player)) {
            player.closeInventory();
            return;
        }
        players.put(piano, player.getUniqueId());
        PianoScreen screen = new PianoScreen(kind, piano, origin, bal().volumeStart());
        PianoPackets.hide(player);
        player.openInventory(screen.getInventory());
        if (screenOf(player) != screen) {
            // Another plugin kept the screen from opening
            players.remove(piano, player.getUniqueId());
            PianoPackets.show(player);
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onClick(InventoryClickEvent event) {
        if (!(event.getView().getTopInventory().getHolder(false) instanceof PianoScreen screen)
                || !(event.getWhoClicked() instanceof Player player)) {
            return;
        }
        event.setCancelled(true);
        // A double click also comes as two plain clicks
        if (event.getClick() == ClickType.DOUBLE_CLICK) {
            return;
        }
        int slot = event.getRawSlot();
        if (screen.kind() == PianoScreen.Kind.GRAND
                && (slot == PianoKeys.SOFTER || slot == PianoKeys.LOUDER)) {
            loudness(player, screen, slot == PianoKeys.LOUDER);
            return;
        }
        int note = screen.note(slot);
        if (note >= 0) {
            play(
                    screen.origin(),
                    note,
                    screen.kind() == PianoScreen.Kind.GRAND ? (float) screen.volume() : 1f);
        }
    }

    private void loudness(Player player, PianoScreen screen, boolean louder) {
        PianoBalance b = bal();
        double next = screen.volume() + (louder ? b.volumeStep() : -b.volumeStep());
        // A little slack: repeated steps do not land exactly on the limits
        double eps = 1e-6;
        if (next < b.volumeMin() - eps) {
            social.send(player, "social.piano.too_soft");
            return;
        }
        if (next > b.volumeMax() + eps) {
            social.send(player, "social.piano.too_loud");
            return;
        }
        screen.volume(Math.clamp(next, b.volumeMin(), b.volumeMax()));
        player.sendActionBar(
                msg().get(
                                "social.piano.volume",
                                Social.text("level", Math.round(screen.volume() / b.volumeStep())),
                                Social.text("max", Math.round(b.volumeMax() / b.volumeStep()))));
    }

    /** Sounds a note at the piano for everyone in range; the client fades it with distance. */
    private void play(Location origin, int note, float volume) {
        World world = origin.getWorld();
        if (world == null) {
            return;
        }
        double range = bal().range();
        Sound sound =
                Sound.sound(
                        Key.key("harbor", "piano.fs" + PianoKeys.sample(note)),
                        Sound.Source.RECORD,
                        volume,
                        PianoKeys.pitch(note));
        for (Player p : world.getPlayers()) {
            Location at = p.getLocation();
            if (at != null && at.distanceSquared(origin) <= range * range) {
                p.playSound(sound, origin.getX(), origin.getY(), origin.getZ());
            }
        }
    }

    @EventHandler(priority = EventPriority.LOW)
    public void onDrag(InventoryDragEvent event) {
        if (event.getView().getTopInventory().getHolder(false) instanceof PianoScreen) {
            event.setCancelled(true);
        }
    }

    @EventHandler
    public void onClose(InventoryCloseEvent event) {
        if (event.getInventory().getHolder(false) instanceof PianoScreen screen
                && event.getPlayer() instanceof Player player) {
            release(screen, player);
        }
    }

    private void release(PianoScreen screen, Player player) {
        players.remove(screen.piano(), player.getUniqueId());
        if (player.isOnline()) {
            PianoPackets.show(player);
        }
    }

    @EventHandler
    public void onQuit(PlayerQuitEvent event) {
        last.remove(event.getPlayer().getUniqueId());
        players.values().remove(event.getPlayer().getUniqueId());
    }

    /** Closes open pianos so no player keeps a blanked inventory after the plugin goes away. */
    @EventHandler
    public void onDisable(PluginDisableEvent event) {
        if (!event.getPlugin().equals(JavaPlugin.getProvidingPlugin(PianoListener.class))) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (screenOf(p) != null) {
                p.closeInventory();
            }
        }
    }

    private static @Nullable PianoScreen screenOf(Player player) {
        return player.getOpenInventory().getTopInventory().getHolder(false) instanceof PianoScreen s
                ? s
                : null;
    }
}
