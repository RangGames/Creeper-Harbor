package wiki.creeper.harbor.core.fx;

import io.papermc.paper.event.player.PlayerTrackEntityEvent;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import net.kyori.adventure.key.Key;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.WeatherType;
import org.bukkit.World;
import org.bukkit.entity.Entity;
import org.bukkit.entity.LivingEntity;
import org.bukkit.entity.Player;
import org.bukkit.entity.TextDisplay;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerChangedWorldEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.event.player.PlayerRespawnEvent;
import org.bukkit.persistence.PersistentDataType;
import org.bukkit.plugin.Plugin;
import org.bukkit.scheduler.BukkitTask;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxPage;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FlagService;
import wiki.creeper.harbor.core.api.FxHud;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.SeaLevel;

/**
 * Core side of the shared shader bus ({@link FxService}): one {@link FxPage} per viewer, put on
 * three text displays at their eyes (header and blocks, effect table, camera export) and the {@code
 * harbor:fx} post effect ({@code harbor:fx_lite} with bloom off) while anything is drawn or a
 * module holds it. Graphics settings (/설정, {@link FxSettings}) are cached per viewer. Main thread
 * only.
 */
public final class FxManager implements FxService, Listener {
    /** Absolute slot mirrored by PR_KIND in fx_bus.glsl. */
    private static final int PROMPT_KIND_SLOT = 160;

    /** The shared post effect (boss page and shared page). */
    public static final Key POST = Key.key("harbor", "fx");

    /** The same chain without the bloom passes, for viewers with bloom off (/설정). */
    public static final Key POST_LITE = Key.key("harbor", "fx_lite");

    /** Flags are re-read this often (other screens such as /낚시 설정 change the intensity). */
    private static final int SETTINGS_REFRESH = 40;

    /** Ticks after joining before the post effect goes on (proposed value). */
    private static final int JOIN_DELAY_DEFAULT = 100;

    private final Plugin plugin;
    private final FlagService flags;
    private final Supplier<Balance> balance;
    private final boolean lobby;
    private final Map<UUID, Long> joinedAt = new HashMap<>();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private final Map<UUID, Set<String>> suppressed = new HashMap<>();
    private final MoveCurtain curtain;
    private @Nullable BukkitTask task;

    /** One viewer's page, displays and holds. */
    private static final class Viewer {
        final FxPage page = new FxPage();
        final Set<String> holds = new HashSet<>();
        final FxDisplays displays = new FxDisplays();
        int intensity = 2;
        int options = FxShared.O_ALL;
        long settingsAt = Long.MIN_VALUE;
        @Nullable Key post;
    }

    /**
     * @param lobby players who never chose settings get balance.yml {@code lobby.fx_preset} here
     *     (proposed: low-end PCs crashed when the full look went on right after the first pack
     *     download)
     */
    public FxManager(Plugin plugin, FlagService flags, Supplier<Balance> balance, boolean lobby) {
        this.plugin = plugin;
        this.flags = flags;
        this.balance = balance;
        this.lobby = lobby;
        this.curtain = new MoveCurtain(plugin, this);
    }

    /** The settings in effect: the saved ones, or this server's default for a player without. */
    public FxSettings settings(UUID player) {
        return FxSettings.of(flags, player, defaults());
    }

    private FxSettings defaults() {
        if (!lobby) {
            return FxSettings.DEFAULT;
        }
        Balance b = balance.get();
        FxSettings.@Nullable Preset preset =
                FxSettings.Preset.byKey(b.string("lobby.fx_preset").orElse(""));
        return preset == null ? FxSettings.DEFAULT : FxSettings.DEFAULT.preset(preset, b);
    }

    /** Whether the player joined long enough ago (fx_settings.join_delay ticks) for the effect. */
    private boolean settled(UUID player, long now) {
        Long at = joinedAt.get(player);
        int delay = balance.get().integer("fx_settings.join_delay", JOIN_DELAY_DEFAULT);
        return at == null || now - at >= delay;
    }

    public void start() {
        task = Bukkit.getScheduler().runTaskTimer(plugin, this::tick, 1L, 1L);
    }

    /**
     * Bus displays (Core's and Harbor-Boss's, marked with their owner) are only ever sent to their
     * owner. Hidden-by-default alone still let a nearby player's displays reach other clients:
     * while that player was on screen their glyphs overwrote the viewer's bus pixels and the shader
     * flickered off and on.
     */
    @EventHandler(priority = EventPriority.LOWEST, ignoreCancelled = true)
    public void onTrack(PlayerTrackEntityEvent event) {
        if (!(event.getEntity() instanceof TextDisplay display)) {
            return;
        }
        String owner =
                display.getPersistentDataContainer()
                        .get(FxDisplays.OWNER, PersistentDataType.STRING);
        if (owner != null && !owner.equals(event.getPlayer().getUniqueId().toString())) {
            event.setCancelled(true);
        }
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
        return settings(player.getUniqueId()).intensity();
    }

    @Override
    public int options(Player player) {
        Viewer v = viewers.get(player.getUniqueId());
        if (v != null) {
            return v.options;
        }
        return settings(player.getUniqueId()).options();
    }

    @Override
    public boolean enabled(Player player, FxOption option) {
        Viewer v = viewers.get(player.getUniqueId());
        if (v != null) {
            return v.intensity > 0 && (v.options & option.bit()) != 0;
        }
        FxSettings s = settings(player.getUniqueId());
        return s.intensity() > 0 && s.on(option);
    }

    /**
     * Re-reads the player's settings now (after /설정 saved them) instead of at the next refresh.
     * Blocks of domains turned off are cleared at once (their modules stop writing them).
     */
    public void refresh(Player player) {
        Viewer v = viewers.get(player.getUniqueId());
        if (v != null) {
            applySettings(v, settings(player.getUniqueId()));
            v.settingsAt = Bukkit.getCurrentTick();
        }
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
    public void effect(Effect effect, double viewRadius, FxOption option) {
        Location at = effect.at();
        World w = at.getWorld();
        if (w == null) {
            return;
        }
        double r2 = viewRadius * viewRadius;
        for (Player p : w.getPlayers()) {
            if (distSq(p, at) <= r2 && enabled(p, option)) {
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

    @Override
    public void suppress(Player player, String reason) {
        suppressed.computeIfAbsent(player.getUniqueId(), k -> new HashSet<>()).add(reason);
        Viewer v = viewers.get(player.getUniqueId());
        if (v != null) {
            detach(player, v);
        }
    }

    @Override
    public boolean hudSuppressed(Player player) {
        return suppressed.containsKey(player.getUniqueId());
    }

    @Override
    public void unsuppress(Player player, String reason) {
        Set<String> reasons = suppressed.get(player.getUniqueId());
        if (reasons != null && reasons.remove(reason) && reasons.isEmpty()) {
            suppressed.remove(player.getUniqueId());
        }
    }

    @Override
    public Curtain curtain() {
        return curtain;
    }

    /** The curtain's events (world change and join reveals), registered by the Core plugin. */
    public Listener curtainEvents() {
        return curtain;
    }

    // ------------------------------------------------------------------ Events

    @EventHandler
    void onJoin(PlayerJoinEvent event) {
        joinedAt.put(event.getPlayer().getUniqueId(), (long) Bukkit.getCurrentTick());
    }

    @EventHandler
    void onQuit(PlayerQuitEvent event) {
        joinedAt.remove(event.getPlayer().getUniqueId());
        suppressed.remove(event.getPlayer().getUniqueId());
        Viewer v = viewers.remove(event.getPlayer().getUniqueId());
        if (v != null) {
            detach(null, v);
        }
    }

    /**
     * World change. Positions and game time stamps of the old world mean nothing here, so its
     * effects are dropped. The client also makes a new local player on the respawn packet and the
     * post effects the server sent stay on the old one: the post effect and the displays are taken
     * off and the next tick puts them on again.
     */
    @EventHandler
    void onWorld(PlayerChangedWorldEvent event) {
        Viewer v = viewers.get(event.getPlayer().getUniqueId());
        if (v != null) {
            v.page.unanchor();
            v.page.clearEffects();
            detach(event.getPlayer(), v);
        }
    }

    /** Respawn in the same world: a new local player too, so the post effect is sent again. */
    @EventHandler
    void onRespawn(PlayerRespawnEvent event) {
        Viewer v = viewers.get(event.getPlayer().getUniqueId());
        if (v != null) {
            detach(event.getPlayer(), v);
        }
    }

    /** Do not create idle viewers on other worlds or when the map is off. */
    void minimap(Player p, int bits) {
        Viewer v = bits == 0 ? viewers.get(p.getUniqueId()) : viewer(p);
        if (v == null) return;
        int slot = FxHud.slot(FxShared.H_WIDGETS);
        int old = v.page.get(slot);
        int next = (old & ~FxShared.W_MAP_MASK) | bits;
        if (old != next) v.page.set(slot, next);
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
            if (now - v.settingsAt >= SETTINGS_REFRESH) {
                v.settingsAt = now;
                applySettings(v, settings(p.getUniqueId()));
            }
            World w = p.getWorld();
            v.page.expire(w.getGameTime());
            boolean wanted =
                    v.intensity > 0
                            && (v.page.active() || !v.holds.isEmpty())
                            && settled(e.getKey(), now);
            if (suppressed.containsKey(e.getKey())) {
                detach(p, v);
                continue;
            }
            if (!wanted) {
                detach(p, v);
                if (v.holds.isEmpty() && !v.page.active()) {
                    it.remove();
                }
                continue;
            }
            Location eye = cameraEye(p);
            v.page.anchor(eye.getX(), eye.getY(), eye.getZ());
            v.page.options(v.options);
            v.page.set(
                    FxHud.slot(FxHud.H_GUI_SCALE),
                    v.page.get(FxHud.slot(FxShared.H_WIDGETS)) == 0
                                    && v.page.get(PROMPT_KIND_SLOT) == 0
                            ? 0
                            : FxSettings.guiScale(flags, p.getUniqueId()));
            v.page.header(
                    headerFlags(p, eye, v.intensity),
                    SeaLevel.surface(w, balance.get()),
                    eye.getX(),
                    eye.getY(),
                    eye.getZ());
            attach(p, v);
            v.displays.push(plugin, p, eye, v.page);
        }
    }

    /**
     * Where the viewer's camera is: their eyes, or the entity they spectate (cutscene cameras). The
     * text shader only reads bus glyphs within 32 blocks of the camera (pack text.vsh HB_REACH).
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

    private static boolean submerged(Player p, Location eye) {
        if (p.getSpectatorTarget() == null) return p.isUnderWater();
        // A remote camera can be on the opposite side of the water surface from the player.
        World world = p.getWorld();
        if (eye.getBlockY() < world.getMinHeight()
                || eye.getBlockY() >= world.getMaxHeight()
                || !world.isChunkLoaded(eye.getBlockX() >> 4, eye.getBlockZ() >> 4)) return false;
        var fluid = world.getFluidData(eye);
        return org.bukkit.Fluid.WATER.equals(fluid.getFluidType())
                && eye.getY() - eye.getBlockY() < fluid.computeHeight(eye);
    }

    private static int headerFlags(Player p, Location eye, int intensity) {
        int f = Math.clamp(intensity, 0, 2) & FxShared.F_INTENSITY_MASK;
        if (submerged(p, eye)) {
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

    /** Puts the post effect on: the lite chain when the viewer turned bloom off. */
    private void attach(Player p, Viewer v) {
        Key want = (v.options & FxShared.O_BLOOM) != 0 ? POST : POST_LITE;
        Key had = v.post;
        if (want.equals(had)) {
            return;
        }
        boolean changed = had != null && p.postEffects().remove(had);
        v.post = want;
        if (p.postEffects().add(want) || changed) {
            p.postEffects().update();
        }
    }

    private void detach(@Nullable Player p, Viewer v) {
        v.displays.remove();
        Key had = v.post;
        if (had != null) {
            v.post = null;
            if (p != null && p.isOnline() && p.postEffects().remove(had)) {
                p.postEffects().update();
            }
        }
    }

    /**
     * Takes new settings. Domain blocks of options that went off are cleared here: their modules no
     * longer get a view to clear them with.
     */
    private static void applySettings(Viewer v, FxSettings s) {
        int was = v.options;
        v.intensity = s.intensity();
        v.options = s.options();
        int off = was & ~v.options;
        if (off == 0) {
            return;
        }
        if ((off & FxShared.O_FISHING) != 0) {
            v.page.clear(FxShared.FISH_BASE, FxShared.FISH_SIZE);
        }
        if ((off & FxShared.O_WEATHER) != 0) {
            v.page.clear(FxShared.SEA_BASE, FxShared.SEA_SIZE);
        }
        if ((off & FxShared.O_STORY) != 0) {
            v.page.clear(FxShared.STORY_BASE, FxShared.STORY_SIZE);
        }
        if ((off & FxShared.O_HUD) != 0) {
            v.page.clear(FxShared.HUD_BASE, FxShared.HUD_SIZE);
        }
        if ((v.options & FxOption.AMBIENCE_BITS) == 0 && (was & FxOption.AMBIENCE_BITS) != 0) {
            v.page.clear(FxShared.AMB_BASE, FxShared.AMB_SIZE);
        }
    }

    private Viewer viewer(Player p) {
        return viewers.computeIfAbsent(
                p.getUniqueId(),
                u -> {
                    Viewer v = new Viewer();
                    FxSettings s = settings(p.getUniqueId());
                    v.intensity = s.intensity();
                    v.options = s.options();
                    v.settingsAt = Bukkit.getCurrentTick();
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

    /** {@link View} bound to one viewer. */
    private static final class PageView implements View {
        private final Player player;
        private final Viewer v;

        PageView(Player player, Viewer v) {
            this.player = player;
            this.v = v;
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

        @Override
        public int effectRoom() {
            return FxShared.FX_MAX - v.page.effectCount();
        }
    }
}
