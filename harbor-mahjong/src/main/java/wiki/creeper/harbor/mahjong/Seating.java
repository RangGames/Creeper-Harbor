package wiki.creeper.harbor.mahjong;

import java.util.Locale;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.GameMode;
import org.bukkit.Location;
import org.bukkit.NamespacedKey;
import org.bukkit.World;
import org.bukkit.entity.ItemDisplay;
import org.bukkit.entity.Player;
import org.bukkit.event.player.PlayerTeleportEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.FxService;

/**
 * Moves a player into a table's view and back: spectator camera under their board, the mahjong post
 * effect, Harbor's own effects suppressed, other players hidden. Where the player came from is kept
 * in their data (so a crash still sends them back on the next join).
 */
final class Seating {

    static final Key POST = Key.key("mahjong", "mahjong");

    /**
     * Marks the frame as the mahjong screen (two signal pixels) so the pack's menu blur leaves the
     * table sharp while the dialog is open.
     */
    static final Key SIGNAL = Key.key("mahjong", "signal");

    private static final String FX_REASON = "mahjong";

    private final Plugin plugin;
    private final Board board;
    private final FxService fx;
    private final NamespacedKey restoreKey;

    Seating(Plugin plugin, Board board, FxService fx) {
        this.plugin = plugin;
        this.board = board;
        this.fx = fx;
        this.restoreKey = new NamespacedKey(plugin, "restore");
    }

    /** Puts the player in front of the session's board. */
    void enter(Player p, CameraSeat s) {
        if (!p.getPersistentDataContainer().has(restoreKey)) {
            p.getPersistentDataContainer().set(restoreKey, PersistentDataType.STRING, encode(p));
        }
        fx.suppress(p, FX_REASON);
        p.closeInventory();
        Location cam = board.camera(s.slot);
        p.setGameMode(GameMode.SPECTATOR);
        if (!p.teleport(cam, PlayerTeleportEvent.TeleportCause.PLUGIN)) {
            restore(p, false);
            fx.unsuppress(p, FX_REASON);
            return;
        }
        ItemDisplay camera =
                cam.getWorld()
                        .spawn(
                                cam,
                                ItemDisplay.class,
                                d -> {
                                    d.setPersistent(false);
                                    d.setRotation(180f, -90f);
                                    if (s.effect.equals(POST)) d.setViewRange(0f);
                                    else d.setVisibleByDefault(false);
                                });
        s.camera = camera;
        if (!s.effect.equals(POST)) p.showEntity(plugin, camera);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.getUniqueId().equals(p.getUniqueId())) {
                p.hidePlayer(plugin, other);
                other.hidePlayer(plugin, p);
            }
        }
        boolean added = p.postEffects().add(s.effect);
        if ((s.effect.equals(POST) && p.postEffects().add(SIGNAL)) || added) {
            p.postEffects().update();
        }
    }

    /** Keeps the camera on (a spectator can let go of it). */
    void keep(Player p, CameraSeat s) {
        ItemDisplay cam = s.camera;
        if (cam == null || !cam.isValid()) {
            return;
        }
        if (!cam.equals(p.getSpectatorTarget())) {
            p.setSpectatorTarget(cam);
        }
    }

    /**
     * Takes the player out of the view and back where they were.
     *
     * @param teleport false when something else is moving the player already
     */
    void exit(Player p, CameraSeat s, boolean teleport) {
        s.leaving = true;
        p.closeDialog();
        boolean removed = p.postEffects().remove(s.effect);
        if ((s.effect.equals(POST) && p.postEffects().remove(SIGNAL)) || removed) {
            p.postEffects().update();
        }
        p.setSpectatorTarget(null);
        ItemDisplay cam = s.camera;
        if (cam != null) {
            cam.remove();
            s.camera = null;
        }
        restore(p, teleport);
        fx.unsuppress(p, FX_REASON);
        for (Player other : Bukkit.getOnlinePlayers()) {
            if (!other.getUniqueId().equals(p.getUniqueId())) {
                p.showPlayer(plugin, other);
                other.showPlayer(plugin, p);
            }
        }
    }

    /** Hides a seated player from someone who just joined. */
    void hideFrom(Player viewer, Player seated) {
        viewer.hidePlayer(plugin, seated);
        seated.hidePlayer(plugin, viewer);
    }

    /** Whether the player still carries a restore record (left without a clean exit). */
    boolean pending(Player p) {
        return p.getPersistentDataContainer().has(restoreKey);
    }

    /** Sends the player back to where the restore record says. */
    void restore(Player p, boolean teleport) {
        String raw = p.getPersistentDataContainer().get(restoreKey, PersistentDataType.STRING);
        p.getPersistentDataContainer().remove(restoreKey);
        if (raw == null) {
            return;
        }
        String[] f = raw.split(";", -1);
        try {
            GameMode mode = GameMode.valueOf(f[6]);
            p.setGameMode(mode);
            p.setAllowFlight(Boolean.parseBoolean(f[7]));
            p.setFlying(p.getAllowFlight() && Boolean.parseBoolean(f[8]));
            World w = Bukkit.getWorld(f[0]);
            if (teleport) {
                Location back =
                        w == null
                                ? Bukkit.getWorlds().getFirst().getSpawnLocation()
                                : new Location(
                                        w,
                                        Double.parseDouble(f[1]),
                                        Double.parseDouble(f[2]),
                                        Double.parseDouble(f[3]),
                                        Float.parseFloat(f[4]),
                                        Float.parseFloat(f[5]));
                p.teleport(back, PlayerTeleportEvent.TeleportCause.PLUGIN);
            }
        } catch (RuntimeException e) {
            plugin.getSLF4JLogger().warn("마작 복귀 정보를 읽지 못했습니다 ({}): {}", p.getName(), raw);
            p.setGameMode(GameMode.ADVENTURE);
            if (teleport) {
                p.teleport(Bukkit.getWorlds().getFirst().getSpawnLocation());
            }
        }
    }

    private static String encode(Player p) {
        @Nullable Location here = p.getLocation();
        World hw = p.getWorld();
        World w;
        Location l;
        if (here != null && !hw.getName().equals(Board.WORLD)) {
            w = hw;
            l = here;
        } else {
            w = Bukkit.getWorlds().getFirst();
            l = w.getSpawnLocation();
        }
        return String.join(
                ";",
                w.getName(),
                String.format(Locale.ROOT, "%.3f", l.getX()),
                String.format(Locale.ROOT, "%.3f", l.getY()),
                String.format(Locale.ROOT, "%.3f", l.getZ()),
                String.format(Locale.ROOT, "%.2f", l.getYaw()),
                String.format(Locale.ROOT, "%.2f", l.getPitch()),
                p.getGameMode() == GameMode.SPECTATOR
                        ? GameMode.ADVENTURE.name()
                        : p.getGameMode().name(),
                Boolean.toString(p.getAllowFlight()),
                Boolean.toString(p.isFlying()));
    }

    static @Nullable World world() {
        return Bukkit.getWorld(Board.WORLD);
    }
}
