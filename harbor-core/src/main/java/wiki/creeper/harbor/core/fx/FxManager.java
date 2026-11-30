package wiki.creeper.harbor.core.fx;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxService;

/**
 * Core side of the shared shader bus ({@link FxService}): one {@link FxPage} per viewer, put on
 * three text displays at their eyes (header and blocks, effect table, camera export) and the {@code
 * harbor:fx} post effect while anything is drawn or a module holds it. Main thread only.
 */
public final class FxManager implements FxService, Listener {

    /** The shared post effect (boss page and shared page). */
    public static final Key POST = Key.key("harbor", "fx");

    static final String INTENSITY_FLAG = "fishing/settings/intensity";
    private static final int INTENSITY_REFRESH = 40;

    private final Plugin plugin;
    private final FlagService flags;
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private @Nullable BukkitTask task;

    /** One viewer's page, displays and holds. */
    private static final class Viewer {
        final FxPage page = new FxPage();
        final Set<String> holds = new HashSet<>();
        final FxDisplays displays = new FxDisplays();
        int intensity = 2;
        long intensityAt = Long.MIN_VALUE;
        boolean post;
    }

    public FxManager(Plugin plugin, FlagService flags) {
        this.plugin = plugin;
        this.flags = flags;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    public void shutdown() {
        BukkitTask t = task;
        if (t != null) {
            t.cancel();
        }
        for (Map.Entry<UUID, Viewer> e : viewers.entrySet()) {
            detach(Bukkit.getPlayer(e.getKey()), e.getValue());
        }
        viewers.clear();
    }

    // ------------------------------------------------------------------ FxService

    @Override
    public boolean enabled(Player player) {
        return intensity(player) > 0;
    }

    @Override
    public int intensity(Player player) {
        Viewer v = viewers.get(player.getUniqueId());
        if (v != null) {
            return v.intensity;
        }
        return readIntensity(player);
    }

    @Override
    public @Nullable View view(Player player) {
        if (!enabled(player)) {
            return null;
        }
        Viewer v = viewer(player);
        return new PageView(player, v);
    }

    @Override
    public void effect(Effect effect, double viewRadius) {
        Location at = effect.at();
        World w = at.getWorld();
        if (w == null) {
            return;
        }
        double r2 = viewRadius * viewRadius;
        for (Player p : w.getPlayers()) {
            if (distSq(p, at) <= r2 && enabled(p)) {
                add(viewer(p), p, effect);
            }
        }
    }

    @Override
    public void hold(Player player, String reason) {
        viewer(player).holds.add(reason);
    }

    @Override
    public void release(Player player, String reason) {
        Viewer v = viewers.get(player.getUniqueId());
        if (v != null) {
            v.holds.remove(reason);
        }
    }

    // ------------------------------------------------------------------ Events

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        Viewer v = viewers.remove(event.getPlayer().getUniqueId());
        if (v != null) {
            detach(null, v);
        }
    }

    @EventHandler
    void onWorld(PlayerChangedWorldEvent event) {
        Viewer v = viewers.get(event.getPlayer().getUniqueId());
        if (v != null) {
            // Positions of the old world mean nothing here
            v.page.unanchor();
        }
    }

    // ------------------------------------------------------------------ Tick

    private void tick() {
        long now = Bukkit.getCurrentTick();
        for (Iterator<Map.Entry<UUID, Viewer>> it = viewers.entrySet().iterator(); it.hasNext(); ) {
            Map.Entry<UUID, Viewer> e = it.next();
            Viewer v = e.getValue();
            Player p = Bukkit.getPlayer(e.getKey());
            if (p == null || !p.isOnline()) {
                detach(null, v);
                it.remove();
                continue;
            }
            if (now - v.intensityAt >= INTENSITY_REFRESH) {
                v.intensityAt = now;
                v.intensity = readIntensity(p);
            }
            World w = p.getWorld();
            v.page.expire(w.getGameTime());
            boolean wanted = v.intensity > 0 && (v.page.active() || !v.holds.isEmpty());
            if (!wanted) {
                detach(p, v);
                if (v.holds.isEmpty() && !v.page.active()) {
                    it.remove();
                }
                continue;
            }
            Location eye = cameraEye(p);
            v.page.anchor(eye.getX(), eye.getY(), eye.getZ());
            v.page.header(
                    headerFlags(p, v.intensity),
                    w.getSeaLevel() - 0.11,
                    eye.getX(),
                    eye.getY(),
                    eye.getZ());
            attach(p, v);
            v.displays.push(plugin, p, eye, v.page);
        }
    }

    /**
     * Where the viewer's camera is: their eyes, or the entity they spectate (cutscene cameras). The
     * text shader only reads bus glyphs within 2 blocks of the camera.
     */
    static Location cameraEye(Player p) {
        Entity target = p.getSpectatorTarget();
        if (target != null && target.isValid() && target.getWorld().equals(p.getWorld())) {
            return target instanceof LivingEntity living
                    ? living.getEyeLocation()
                    : target.getLocation();
        }
        return p.getEyeLocation();
    }

    private static int headerFlags(Player p, int intensity) {
        int f = Math.clamp(intensity, 0, 2) & FxShared.F_INTENSITY_MASK;
        if (p.isUnderWater()) {
            f |= FxShared.F_UNDERWATER;
        }
        WeatherType personal = p.getPlayerWeather();
        boolean rain =
                personal != null ? personal == WeatherType.DOWNFALL : p.getWorld().hasStorm();
        if (rain) {
            f |= FxShared.F_RAIN;
            if (p.getWorld().isThundering()) {
                f |= FxShared.F_THUNDER;
            }
        }
        return f;
    }

    private void attach(Player p, Viewer v) {
        if (!v.post) {
            v.post = true;
            if (p.postEffects().add(POST)) {
                p.postEffects().update();
            }
        }
    }

    private void detach(@Nullable Player p, Viewer v) {
        v.displays.remove();
        if (v.post) {
            v.post = false;
            if (p != null && p.isOnline() && p.postEffects().remove(POST)) {
                p.postEffects().update();
            }
        }
    }

    private Viewer viewer(Player p) {
        return viewers.computeIfAbsent(
                p.getUniqueId(),
                u -> {
                    Viewer v = new Viewer();
                    v.intensity = readIntensity(p);
                    v.intensityAt = Bukkit.getCurrentTick();
                    Location eye = p.getEyeLocation();
                    v.page.anchor(eye.getX(), eye.getY(), eye.getZ());
                    return v;
                });
    }

    private static void add(Viewer v, Player p, Effect fx) {
        Location at = fx.at();
        if (!v.page.anchored()) {
            Location eye = p.getEyeLocation();
            v.page.anchor(eye.getX(), eye.getY(), eye.getZ());
        }
        v.page.effect(
                fx.kind(),
                fx.style(),
                at.getX(),
                at.getY(),
                at.getZ(),
                fx.size(),
                fx.aux(),
                fx.dirRadians(),
                fx.ticks(),
                fx.rgb(),
                p.getWorld().getGameTime());
    }

    private static double distSq(Player p, Location at) {
        double dx = p.getX() - at.getX();
        double dy = p.getY() - at.getY();
        double dz = p.getZ() - at.getZ();
        return dx * dx + dy * dy + dz * dz;
    }

    private int readIntensity(Player p) {
        return flags.playerValue(p.getUniqueId(), INTENSITY_FLAG)
                .map(
                        s -> {
                            try {
                                return Math.clamp(Integer.parseInt(s.trim()), 0, 2);
                            } catch (NumberFormatException ex) {
                                return 2;
                            }
                        })
                .orElse(2);
    }

    /** {@link View} bound to one viewer. */
    private static final class PageView implements View {
        private final Player player;
        private final Viewer v;

        PageView(Player player, Viewer v) {
            this.player = player;
            this.v = v;
        }

        @Override
        public int get(int slot) {
            return v.page.get(slot);
        }

        @Override
        public void set(int slot, int value) {
            v.page.set(slot, value);
        }

        @Override
        public void setPos(int slot, double x, double y, double z) {
            v.page.setPos(slot, x, y, z);
        }

        @Override
        public void stamp(int slot) {
            v.page.set(slot, FxShared.stamp(player.getWorld().getGameTime()));
        }

        @Override
        public void clear(int base, int size) {
            v.page.clear(base, size);
        }

        @Override
        public void effect(Effect effect) {
            add(v, player, effect);
        }

        @Override
        public int get(int slot) {
            return slot >= 0 && slot < FxShared.SLOTS ? v.page.get(slot) : 0;
        }
    }
}
