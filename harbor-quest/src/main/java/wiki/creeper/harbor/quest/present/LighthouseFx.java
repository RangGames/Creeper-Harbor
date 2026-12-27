package wiki.creeper.harbor.quest.present;

import java.util.HashSet;
import java.util.Set;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.Location;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.World;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.Listener;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.Balance;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.core.api.SeaLevel;
import wiki.creeper.harbor.core.api.event.ServerFlagChangedEvent;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.npc.api.CutsceneService;
import wiki.creeper.harbor.npc.api.StoryFx;
import wiki.creeper.harbor.npc.api.event.CutsceneCueEvent;
import wiki.creeper.harbor.npc.api.event.CutsceneEndEvent;
import wiki.creeper.harbor.npc.api.event.CutsceneStartEvent;
import wiki.creeper.harbor.quest.content.StoryFxRules;

/**
 * The harbor lighthouse on the shared shader page (story block, {@link StoryFx#LIGHT} ..): a dying
 * lamp before the climax, a green beam sweeping the sea once the server flag (story_fx.yml {@code
 * lighthouse.flag}, climax_done) is set, and the ignition burst when it lights. Viewers of the
 * climax cutscene see the lamp dark until the cutscene's {@code lighthouse_ignite} cue. Viewers
 * with shader effects off get a particle burst at the lamp for the ignition only. Main thread only.
 */
public final class LighthouseFx implements Listener {

    /** Refresh interval of the lighthouse slots (ticks). */
    private static final int REFRESH = 10;

    /** Ignition cue of the climax cutscene (content/cutscenes/climax.yml fx). */
    public static final String CUE = "lighthouse_ignite";

    private final HarborApi api;
    private final Tasks tasks;
    private final CutsceneService cutscenes;
    private final Set<UUID> drawn = new HashSet<>();
    private final Set<UUID> awaiting = new HashSet<>();
    private final Set<UUID> previewLit = new HashSet<>();

    public LighthouseFx(HarborApi api, Tasks tasks, CutsceneService cutscenes) {
        this.api = api;
        this.tasks = tasks;
        this.cutscenes = cutscenes;
    }

    public void start() {
        var _ = tasks.timer(REFRESH, REFRESH, this::tick);
    }

    private StoryFxRules.Lighthouse rules() {
        return api.content().snapshot().single(StoryFxRules.TYPE).lighthouse();
    }

    private boolean lit(StoryFxRules.Lighthouse l, UUID uuid) {
        return (api.flags().hasServer(l.flag()) || previewLit.contains(uuid))
                && !awaiting.contains(uuid);
    }

    private @Nullable Location lamp(StoryFxRules.Lighthouse l, Player p) {
        World w = p.getWorld();
        String id =
                api.content()
                        .snapshot()
                        .single(Balance.TYPE)
                        .string("world_alias." + w.getName())
                        .orElse(w.getName());
        if (!l.enabled() || !id.equals(l.world())) {
            return null;
        }
        Location at = new Location(w, l.x(), l.y(), l.z());
        double dx = p.getX() - l.x();
        double dz = p.getZ() - l.z();
        return dx * dx + dz * dz <= l.radius() * l.radius() ? at : null;
    }

    private void tick() {
        StoryFxRules.Lighthouse l = rules();
        for (Player p : Bukkit.getOnlinePlayers()) {
            UUID uuid = p.getUniqueId();
            Location lamp = lamp(l, p);
            FxService.View v = api.fx().view(p, FxOption.STORY);
            if (lamp == null || v == null) {
                if (drawn.remove(uuid) && v != null) {
                    clear(v);
                }
                continue;
            }
            boolean on = lit(l, uuid);
            v.setPos(StoryFx.LAMP, l.x(), l.y(), l.z());
            v.set(
                    StoryFx.LIGHT,
                    StoryFx.light(
                            on ? StoryFx.LIGHT_LIT : StoryFx.LIGHT_DARK,
                            on ? l.strength() : l.darkStrength()));
            v.set(StoryFx.LIGHT_COLOR, FxShared.rgb565(on ? l.beamColor() : l.darkColor()));
            v.set(StoryFx.BEAM, StoryFx.beam(l.periodTicks(), l.reach()));
            drawn.add(uuid);
        }
        drawn.removeIf(u -> Bukkit.getPlayer(u) == null);
        awaiting.removeIf(u -> Bukkit.getPlayer(u) == null);
        previewLit.removeIf(u -> Bukkit.getPlayer(u) == null);
    }

    private static void clear(FxService.View v) {
        for (int s = StoryFx.LIGHT; s <= StoryFx.BEAM; s++) {
            v.set(s, 0);
        }
    }

    // ------------------------------------------------------------------ Ignition

    /** The flag went up: everyone near lights up now, climax cutscene viewers at its cue. */
    @EventHandler
    public void onFlag(ServerFlagChangedEvent event) {
        StoryFxRules.Lighthouse l = rules();
        if (!event.flag().equals(l.flag()) || event.value() == null) {
            return;
        }
        for (Player p : Bukkit.getOnlinePlayers()) {
            Location lamp = lamp(l, p);
            if (lamp == null || awaiting.contains(p.getUniqueId())) {
                continue;
            }
            if (cutscenes.isPlaying(p)) {
                awaiting.add(p.getUniqueId());
                continue;
            }
            ignite(p, lamp, l, true);
        }
        tick();
    }

    @EventHandler
    public void onCutsceneStart(CutsceneStartEvent event) {
        if (event.cutscene().equals(rules().cutscene())) {
            awaiting.add(event.player().getUniqueId());
        }
    }

    @EventHandler
    public void onCue(CutsceneCueEvent event) {
        if (!event.cue().equals(CUE)) {
            return;
        }
        Player p = event.player();
        StoryFxRules.Lighthouse l = rules();
        awaiting.remove(p.getUniqueId());
        // Seen in the cutscene even before the flag reaches this server (or when testing it)
        previewLit.add(p.getUniqueId());
        Location lamp = lamp(l, p);
        if (lamp != null) {
            ignite(p, lamp, l, false);
        }
        tick();
    }

    @EventHandler
    public void onCutsceneEnd(CutsceneEndEvent event) {
        UUID uuid = event.player().getUniqueId();
        previewLit.remove(uuid);
        if (awaiting.remove(uuid)) {
            // Skipped before the cue: light up now if the flag is set
            StoryFxRules.Lighthouse l = rules();
            Location lamp = lamp(l, event.player());
            if (lamp != null && api.flags().hasServer(l.flag())) {
                ignite(event.player(), lamp, l, true);
            }
        }
    }

    /**
     * The lamp gathers light and bursts: ignition kind, then (at the burst) a shock ring on the
     * sea, light streaks, a flash and an impact frame.
     */
    private void ignite(Player p, Location lamp, StoryFxRules.Lighthouse l, boolean sound) {
        StoryFxRules.Ignite ig = l.ignite();
        if (sound) {
            p.playSound(lamp, Sound.BLOCK_BEACON_ACTIVATE, 4f, 0.8f);
        }
        FxService.View v = api.fx().view(p, FxOption.STORY);
        if (v == null) {
            // Plain fallback
            p.spawnParticle(Particle.FLASH, lamp, 1, 0, 0, 0, 0, org.bukkit.Color.WHITE);
            p.spawnParticle(Particle.END_ROD, lamp, 80, 0.6, 0.6, 0.6, 0.35);
            p.spawnParticle(Particle.FIREWORK, lamp, 60, 0.4, 0.4, 0.4, 0.25);
            return;
        }
        v.effect(
                new FxService.Effect(
                        StoryFx.K_IGNITE, 0, lamp, ig.radius(), 0, 0, ig.ticks(), ig.color()));
        long burst = Math.max(1, Math.round(ig.ticks() * 0.15));
        UUID uuid = p.getUniqueId();
        var _ =
                tasks.later(
                        burst,
                        () -> {
                            Player now = Bukkit.getPlayer(uuid);
                            FxService.View w =
                                    now == null ? null : api.fx().view(now, FxOption.STORY);
                            if (now == null
                                    || w == null
                                    || !now.getWorld().equals(lamp.getWorld())) {
                                return;
                            }
                            Location sea = lamp.clone();
                            sea.setY(
                                    SeaLevel.surface(
                                            now.getWorld(),
                                            api.content().snapshot().single(Balance.TYPE)));
                            w.effect(
                                    new FxService.Effect(
                                            FxShared.K_SHOCK,
                                            0,
                                            sea,
                                            ig.shockRadius(),
                                            0,
                                            0,
                                            50,
                                            l.beamColor()));
                            w.effect(
                                    new FxService.Effect(
                                            FxShared.K_STREAKS, 0, lamp, 6, 18, 0, 30, ig.color()));
                            w.effect(
                                    new FxService.Effect(
                                            StoryFx.K_FADE,
                                            StoryFx.FLASH,
                                            lamp,
                                            1,
                                            0,
                                            0,
                                            14,
                                            ig.color()));
                            if (ig.impactTicks() > 0) {
                                w.effect(
                                        new FxService.Effect(
                                                FxShared.K_IMPACT,
                                                0,
                                                lamp,
                                                1,
                                                0,
                                                0,
                                                ig.impactTicks(),
                                                l.beamColor()));
                            }
                        });
    }
}
