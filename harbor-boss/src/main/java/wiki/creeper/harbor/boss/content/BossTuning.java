package wiki.creeper.harbor.boss.content;

import wiki.creeper.harbor.boss.logic.DeckMotion;
import wiki.creeper.harbor.boss.logic.Posture;
import wiki.creeper.harbor.boss.logic.TugOfWar;
import wiki.creeper.harbor.common.content.type.Balance;

/**
 * The boss rework knobs of balance.yml (proposed, all proposed values): knock-downs, the posture
 * gauge, the opening, role actions, pattern mixing, the moving deck, signature mechanics, camera
 * shots, the tug-of-war and hard mode. Split from {@link BossBalance}; no server API.
 */
public record BossTuning(Balance balance) {

    private double n(String key, double fallback) {
        return balance.number("boss." + key, fallback);
    }

    private int ticks(String key, double seconds) {
        return (int) Math.round(n(key, seconds) * 20);
    }

    // ------------------------------------------------------------------ Knock-downs

    /** How long a knocked-down player lies on the deck unless rescued. */
    public int downTicks() {
        return ticks("down.seconds", 5);
    }

    /** Shift held next to a downed player this long picks them up. */
    public int rescueTicks() {
        return ticks("down.rescue_seconds", 1.5);
    }

    public double rescueRange() {
        return n("down.rescue_range", 2.2);
    }

    /** Hull lost per second for each player lying down. */
    public int downHullPerSecond() {
        return (int) Math.round(n("down.hull_per_second", 1));
    }

    /** Share of a telegraph's size around its center that knocks down (the rest only pushes). */
    public double downCore() {
        return n("down.core", 0.55);
    }

    // ------------------------------------------------------------------ Posture

    public Posture.Rules postureRules() {
        return new Posture.Rules(
                n("posture.decay_per_second", 0.03) / 20.0,
                ticks("posture.idle_seconds", 3),
                n("posture.stagger_at", 0.8));
    }

    public double postureHit(boolean armor) {
        return armor ? n("posture.armor_hit", 0.015) : n("posture.hit", 0.035);
    }

    /** Per anchor in the safe band, per second. */
    public double postureAnchor() {
        return n("posture.anchor_per_second", 0.008);
    }

    public double postureDodge() {
        return n("posture.dodge", 0.25);
    }

    public double postureGun() {
        return n("posture.gun", 0.35);
    }

    public int postureOpenTicks() {
        return ticks("posture.open_seconds", 4);
    }

    /** The timed weak point becomes a slow fallback: its interval is multiplied by this. */
    public double weakFallbackMult() {
        return n("posture.fallback_mult", 2.4);
    }

    // ------------------------------------------------------------------ Opening

    /** Harpoon damage multiplier during the hook phase (the shield phase). */
    public double hookDamageMult() {
        return n("opening.hook_damage", 0.5);
    }

    /** Hook-phase damage never takes HP below this share. */
    public double hookHpFloor() {
        return n("opening.hook_hp_floor", 0.6);
    }

    /** Groggy window right after the boss is hooked. */
    public int openingGroggyTicks() {
        return ticks("opening.groggy_seconds", 5);
    }

    /** Damage multiplier during that first groggy window. */
    public double openingDamageMult() {
        return n("opening.groggy_damage", 2.0);
    }

    // ------------------------------------------------------------------ Role actions

    public int hoistHoldTicks() {
        return ticks("roles.hoist_hold_seconds", 1);
    }

    public int hoistExtraTicks() {
        return ticks("roles.hoist_extra_seconds", 2);
    }

    public int broadsideTicks() {
        return ticks("roles.broadside_seconds", 8);
    }

    public int broadsideCooldownTicks() {
        return ticks("roles.broadside_cooldown_seconds", 16);
    }

    public double broadsideMult() {
        return n("roles.broadside_damage", 1.3);
    }

    public int gunLoadTicks() {
        return ticks("roles.gun_load_seconds", 4);
    }

    public int gunCooldownTicks() {
        return ticks("roles.gun_cooldown_seconds", 10);
    }

    /** Gun damage as a share of max HP. */
    public double gunDamage() {
        return n("roles.gun_damage", 0.03);
    }

    public double gunRange() {
        return n("roles.gun_range", 3.5);
    }

    public int lureTicks() {
        return ticks("roles.lure_seconds", 10);
    }

    public int lureCooldownTicks() {
        return ticks("roles.lure_cooldown_seconds", 20);
    }

    public double lureRange() {
        return n("roles.lure_range", 14);
    }

    public String lureItem() {
        return balance.string("boss.roles.lure_item").orElse("item/bait/shrimp");
    }

    // ------------------------------------------------------------------ Patterns

    /** From the first counter stage: chance that a second pattern lands with the first. */
    public double comboChance() {
        return n("patterns.combo_chance", 0.3);
    }

    /** While enraged: chance that a pattern is a feint. */
    public double feintChance() {
        return n("patterns.feint_chance", 0.15);
    }

    // ------------------------------------------------------------------ Moving deck

    public DeckMotion.Rules deckRules() {
        return new DeckMotion.Rules(
                n("deck_motion.bob", 0.12),
                n("deck_motion.sway", 1.5),
                ticks("deck_motion.period_seconds", 6),
                n("deck_motion.tilt_rate", 0.6));
    }

    /** Display update interval (ticks); the client interpolates between updates. */
    public int deckUpdateTicks() {
        return Math.clamp(Math.round(n("deck_motion.update_ticks", 4)), 1, 20);
    }

    /** Push toward the low side per tick per degree of tilt. */
    public double deckSlide() {
        return n("deck_motion.slide", 0.004);
    }

    /** Share of a tilt the captain takes out by steering against it. */
    public double deckCaptainCounter() {
        return n("deck_motion.captain_counter", 0.6);
    }

    // ------------------------------------------------------------------ Mechanics

    public int mudLayersToHarden() {
        return Math.max(1, (int) Math.round(n("mechanic.mud_layers", 3)));
    }

    public int mudClicks() {
        return Math.max(1, (int) Math.round(n("mechanic.mud_clicks", 2)));
    }

    public int iceMaxBroken() {
        return Math.max(1, (int) Math.round(n("mechanic.ice_max_broken", 24)));
    }

    public double heatShadeCool() {
        return n("mechanic.heat_shade_cool", 0.12);
    }

    public double heatFoodCool() {
        return n("mechanic.heat_food_cool", 0.5);
    }

    // ------------------------------------------------------------------ Camera

    public boolean cameraEnabled() {
        return balance.bool("boss.camera.enabled", true);
    }

    public int cameraShotTicks(String shot, double fallbackSeconds) {
        return ticks("camera." + shot + "_seconds", fallbackSeconds);
    }

    /** Groggy shots per fight (the first ones). */
    public int cameraGroggyShots() {
        return Math.max(0, (int) Math.round(n("camera.groggy_shots", 1)));
    }

    // ------------------------------------------------------------------ Tug-of-war

    /** The tug-of-war minigame (true) or the old key-sequence QTE (false). */
    public boolean tugMinigame() {
        return balance.bool("boss.tug.minigame", true);
    }

    public TugOfWar.Rules tugRules() {
        TugOfWar.Rules d = TugOfWar.Rules.DEFAULT;
        return new TugOfWar.Rules(
                ticks("tug.pull_min_seconds", d.pullMin() / 20.0),
                ticks("tug.pull_max_seconds", d.pullMax() / 20.0),
                ticks("tug.rest_min_seconds", d.restMin() / 20.0),
                ticks("tug.rest_max_seconds", d.restMax() / 20.0),
                ticks("tug.tell_seconds", d.tellTicks() / 20.0),
                n("tug.reel_per_second", d.reelPerTick() * 20) / 20,
                n("tug.drift_per_second", d.driftPerTick() * 20) / 20,
                n("tug.strain_per_second", d.strainPerTick() * 20) / 20,
                n("tug.strain_relief_per_second", d.strainRelief() * 20) / 20,
                n("tug.snap_loss", d.snapLoss()),
                n("tug.captain_cut", d.captainCut()),
                n("tug.captain_wrong", d.captainWrong()),
                n("tug.thrash_chance", d.thrashChance()),
                ticks("tug.thrash_seconds", d.thrashWindow() / 20.0),
                n("tug.thrash_gain", d.thrashGain()),
                n("tug.fray_chance", d.frayChance()),
                ticks("tug.fray_seconds", d.frayWindow() / 20.0),
                n("tug.fray_loss", d.frayLoss()),
                ticks("tug.cheer_cooldown_seconds", d.cheerCooldown() / 20.0),
                ticks("tug.cheer_seconds", d.cheerTicks() / 20.0),
                n("tug.cheer_mult", d.cheerMult()),
                ticks("tug.leap_seconds", d.leapWindow() / 20.0),
                n("tug.leap_fallback", d.leapFallback()));
    }

    // ------------------------------------------------------------------ Hard mode

    public double hardHpMult() {
        return n("hard.hp_mult", 1.3);
    }

    public double hardGapMult() {
        return n("hard.gap_mult", 0.75);
    }

    public double hardTelegraphMult() {
        return n("hard.telegraph_mult", 0.85);
    }

    public double hardMechanicMult() {
        return n("hard.mechanic_mult", 1.5);
    }

    public double hardCosmeticMult() {
        return n("hard.cosmetic_mult", 2.0);
    }
}
