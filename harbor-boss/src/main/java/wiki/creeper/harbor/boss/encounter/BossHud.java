package wiki.creeper.harbor.boss.encounter;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import org.bukkit.Bukkit;
import org.bukkit.attribute.Attribute;
import org.bukkit.attribute.AttributeInstance;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.boss.api.EncounterState;
import wiki.creeper.harbor.boss.logic.ComboMeter;
import wiki.creeper.harbor.boss.logic.Fight;
import wiki.creeper.harbor.common.fx.FxShared;
import wiki.creeper.harbor.core.api.FxHud;
import wiki.creeper.harbor.core.api.FxOption;
import wiki.creeper.harbor.core.api.FxService;

/**
 * Shader HUD of one encounter (HUD block of the shared page, drawn by {@code harbor:fx_hud.glsl},
 * proposed): the boss bar (HP with damage trail, shield while not hooked, phase, enrage, weak
 * point, hull, tug heat, time), each member's harpoon combo and rank, their own health bar, and a
 * result card at the end. Members without shader effects (intensity 0) keep the vanilla boss bar;
 * shader viewers get the same bar with an invisible style so only its title (the Korean boss name)
 * stays, see {@link #shows}. Main thread only.
 */
final class BossHud {

    private static final int SEGMENTS = 10;
    private static final int BOSS_WIDGETS = FxShared.W_BOSS | FxShared.W_COMBO | FxShared.W_PLAYER;

    private final Encounter e;
    private final FxHud.Trail trail = new FxHud.Trail();
    private final Map<UUID, Viewer> viewers = new HashMap<>();
    private int hitStamp = FxShared.NEVER;
    private boolean closed;

    /** One member's HUD state. */
    private static final class Viewer {
        final ComboMeter combo;
        boolean shader;
        boolean written;
        double health = -1;
        int hurtStamp = FxShared.NEVER;

        Viewer(ComboMeter combo) {
            this.combo = combo;
        }
    }

    BossHud(Encounter e) {
        this.e = e;
    }

    private Viewer viewer(UUID id) {
        return viewers.computeIfAbsent(
                id, u -> new Viewer(new ComboMeter(e.bb.hudComboTicks(), e.bb.hudRankHits())));
    }

    /** A member's harpoon combo (HitFeedback reads its count and rank changes). */
    ComboMeter combo(UUID player) {
        return viewer(player).combo;
    }

    /** Whether the member sees the shader boss bar (their vanilla bar goes invisible). */
    boolean shows(UUID player) {
        Viewer v = viewers.get(player);
        return v != null && v.shader && !closed;
    }

    // ------------------------------------------------------------------ Tick

    /** Every tick while the encounter runs (from BossFx). */
    void tick() {
        if (closed) {
            return;
        }
        long gt = e.world.getGameTime();
        Fight fight = e.fight;
        if (trail.update((e.catfish.enabled() ? e.catfish.bar() : fight.hpRatio()), gt)) {
            hitStamp = FxShared.stamp(gt);
        }
        EncounterState state = fight.state();
        int phase =
                switch (state) {
                    case HOOK -> FxHud.PHASE_HOOK;
                    case COUNTER -> FxHud.PHASE_FIGHT;
                    case FINAL_TUG -> e.catfish.enabled() ? FxHud.PHASE_FIGHT : FxHud.PHASE_TUG;
                    default -> 0;
                };
        int bossState =
                FxHud.bossState(SEGMENTS, phase, e.patterns.enraged(), e.combat.weakExposed());
        int tug = 0;
        if (!e.catfish.enabled() && fight.phase() instanceof Fight.FinalTug ft) {
            tug =
                    FxHud.tug(
                            ft.successes(),
                            ft.failures(),
                            fight.rules().qteWin(),
                            fight.rules().qteLose());
        }
        int shield = state == EncounterState.HOOK ? FxShared.ratio(1.0 - fight.hookGauge()) : 0;
        int heat = FxShared.ratio(ReworkHooks.hudHeat(e, e.mgr.now()));
        int hull = FxShared.ratio((double) fight.hull() / fight.hullMax());
        int secs = (int) Math.min(0xFFFF, fight.remainingTicks() / 20);
        int mark = FxShared.ratio(fight.rules().finalTugBelow());
        int color = FxShared.rgb565(e.def.fx().primary());
        for (Member m : e.members.values()) {
            Viewer v = viewer(m.uuid);
            v.combo.expire(gt);
            Player p = Bukkit.getPlayer(m.uuid);
            if (p == null || !m.present()) {
                hide(p, v);
                continue;
            }
            FxService.View view = e.mgr.api().fx().view(p, FxOption.HUD);
            if (view == null) {
                v.shader = false;
                v.written = false;
                continue;
            }
            v.shader = true;
            v.written = true;
            view.widgets(BOSS_WIDGETS, true);
            view.set(
                    FxHud.slot(FxShared.H_BOSS_HP),
                    FxShared.ratio((e.catfish.enabled() ? e.catfish.bar() : fight.hpRatio())));
            view.set(FxHud.slot(FxShared.H_BOSS_TRAIL), FxShared.ratio(trail.trail()));
            view.set(FxHud.slot(FxShared.H_BOSS_SHIELD), shield);
            view.set(FxHud.slot(FxShared.H_BOSS_STATE), bossState);
            view.set(FxHud.slot(FxShared.H_BOSS_COLOR), color);
            view.set(FxHud.slot(FxShared.H_BOSS_HIT), hitStamp);
            view.set(FxHud.slot(FxShared.H_BOSS_HULL), hull);
            view.set(FxHud.slot(FxShared.H_BOSS_HEAT), heat);
            view.set(FxHud.slot(FxHud.H_BOSS_TIME), secs);
            view.set(FxHud.slot(FxHud.H_BOSS_MARK), mark);
            view.set(FxHud.slot(FxHud.H_BOSS_TUG), tug);
            combo(view, v.combo);
            player(view, p, v, gt);
        }
    }

    private static void combo(FxService.View view, ComboMeter c) {
        view.set(FxHud.slot(FxShared.H_COMBO_COUNT), Math.min(c.count(), 0xFFFF));
        view.set(FxHud.slot(FxShared.H_COMBO_RANK), c.rank());
        view.set(
                FxHud.slot(FxShared.H_COMBO_HIT),
                c.count() > 0 ? FxShared.stamp(c.lastHit()) : FxShared.NEVER);
        view.set(FxHud.slot(FxShared.H_COMBO_COLOR), 0);
        view.set(FxHud.slot(FxHud.H_COMBO_WINDOW), Math.min(c.window(), 0xFFFF));
        view.set(
                FxHud.slot(FxHud.H_COMBO_DAMAGE),
                Math.clamp(Math.round(c.lastDamage()), 0, 0xFFFF));
        view.set(
                FxHud.slot(FxHud.H_COMBO_RANK_AT),
                c.rank() > 0 ? FxShared.stamp(c.rankAt()) : FxShared.NEVER);
    }

    private static void player(FxService.View view, Player p, Viewer v, long gt) {
        AttributeInstance attr = p.getAttribute(Attribute.MAX_HEALTH);
        double max = attr != null ? attr.getValue() : 20.0;
        double health = p.getHealth();
        if (v.health >= 0 && health < v.health - 1e-3) {
            v.hurtStamp = FxShared.stamp(gt);
        }
        v.health = health;
        view.set(FxHud.slot(FxShared.H_PLAYER_HP), FxShared.ratio(health / Math.max(max, 1)));
        view.set(FxHud.slot(FxShared.H_PLAYER_HP_MAX), Math.clamp(Math.round(max), 1, 0xFFFF));
        view.set(FxHud.slot(FxShared.H_PLAYER_HIT), v.hurtStamp);
        int maxAir = p.getMaximumAir();
        int air = p.getRemainingAir();
        boolean breath = maxAir > 0 && air < maxAir;
        view.set(FxHud.slot(FxShared.H_PLAYER_GAUGE_KIND), breath ? FxHud.GAUGE_OXYGEN : 0);
        view.set(
                FxHud.slot(FxShared.H_PLAYER_GAUGE),
                breath ? FxShared.ratio(Math.max(air, 0) / (double) maxAir) : 0);
    }

    /** Clears this module's HUD slots for one viewer (they left the arena or the fight ended). */
    private void hide(@Nullable Player p, Viewer v) {
        v.shader = false;
        if (!v.written) {
            return;
        }
        v.written = false;
        FxService.View view = p == null ? null : e.mgr.api().fx().view(p, FxOption.HUD);
        if (view == null) {
            return;
        }
        view.clear(FxHud.slot(FxShared.H_BOSS_HP), FxShared.H_BOSS_HEAT - FxShared.H_BOSS_HP + 1);
        view.clear(
                FxHud.slot(FxShared.H_PLAYER_HP), FxShared.H_PLAYER_HIT - FxShared.H_PLAYER_HP + 1);
        view.clear(
                FxHud.slot(FxShared.H_COMBO_COUNT),
                FxShared.H_COMBO_COLOR - FxShared.H_COMBO_COUNT + 1);
        view.clear(FxHud.slot(FxHud.H_BOSS_TIME), FxHud.H_COMBO_RANK_AT - FxHud.H_BOSS_TIME + 1);
        view.widgets(BOSS_WIDGETS, false);
    }

    // ------------------------------------------------------------------ Events

    /** A member's harpoon hit landed. */
    void hit(UUID player, double damage) {
        if (!closed) {
            viewer(player).combo.hit(e.world.getGameTime(), damage);
        }
    }

    /**
     * End of the fight: shader viewers get a result card (their damage and best combo rank), taken
     * down after it played unless another module put up its own card meanwhile.
     */
    void result(EncounterState result) {
        if (closed) {
            return;
        }
        int kind = result == EncounterState.CLEARED ? FxHud.CARD_BOSS : FxHud.CARD_FAIL;
        int stamp = FxShared.stamp(e.world.getGameTime());
        int color = FxShared.rgb565(e.def.fx().primary());
        for (Member m : e.members.values()) {
            Player p = Bukkit.getPlayer(m.uuid);
            FxService.View view = p == null ? null : e.mgr.api().fx().view(p, FxOption.HUD);
            if (view == null) {
                continue;
            }
            view.set(FxHud.slot(FxShared.H_CARD_KIND), kind);
            view.set(
                    FxHud.slot(FxShared.H_CARD_VALUE), Math.clamp(Math.round(m.damage), 0, 0xFFFF));
            view.set(FxHud.slot(FxShared.H_CARD_GRADE), viewer(m.uuid).combo.bestRank());
            view.set(FxHud.slot(FxShared.H_CARD_COLOR), color);
            view.set(FxHud.slot(FxShared.H_CARD_START), stamp);
            view.widgets(FxShared.W_CARD, true);
            UUID id = m.uuid;
            Bukkit.getScheduler()
                    .runTaskLater(e.mgr.plugin(), () -> takeDown(id, stamp), FxHud.CARD_TICKS + 5L);
        }
    }

    private void takeDown(UUID id, int stamp) {
        Player p = Bukkit.getPlayer(id);
        FxService.View view = p == null ? null : e.mgr.api().fx().view(p, FxOption.HUD);
        if (view == null || view.get(FxHud.slot(FxShared.H_CARD_START)) != stamp) {
            return;
        }
        view.clear(
                FxHud.slot(FxShared.H_CARD_KIND), FxShared.H_CARD_START - FxShared.H_CARD_KIND + 1);
        view.widgets(FxShared.W_CARD, false);
    }

    /** Clears every member's boss HUD (encounter end); a result card stays until it played. */
    void close() {
        if (closed) {
            return;
        }
        for (Map.Entry<UUID, Viewer> entry : viewers.entrySet()) {
            hide(Bukkit.getPlayer(entry.getKey()), entry.getValue());
        }
        closed = true;
    }
}
