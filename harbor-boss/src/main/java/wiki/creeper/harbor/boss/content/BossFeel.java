package wiki.creeper.harbor.boss.content;

import wiki.creeper.harbor.common.content.type.Balance;

/**
 * The {@code boss.feel} section of balance.yml: harpoon hit feedback (hit-stop, flinch, shake,
 * combo pitch, damage numbers). All values are proposed. Has no server API.
 */
public record BossFeel(Balance balance) {

    private static final String P = "boss.feel.";

    /** Hit kinds the numbers are keyed by ({@code normal}, {@code weak}, {@code armor}, ...). */
    public enum Kind {
        NORMAL,
        WEAK,
        ARMOR,
        BIG,
        GROGGY;

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }
    }

    private static double pick(Kind k, double normal, double weak, double armor, double big) {
        return switch (k) {
            case NORMAL -> normal;
            case WEAK -> weak;
            case ARMOR -> armor;
            case BIG, GROGGY -> big;
        };
    }

    /** Ticks the boss rig freezes on a hit (proposed: 2 · weak 4 · armor 1 · big 6 · groggy 12). */
    public int hitStopTicks(Kind k) {
        double fallback = k == Kind.GROGGY ? 12 : pick(k, 2, 4, 1, 6);
        return Math.max(0, balance.integer(P + "hit_stop_ticks." + k.key(), (int) fallback));
    }

    /** One freeze never lasts longer than this however many hits extend it (except groggy). */
    public int hitStopMaxTicks() {
        return Math.max(1, balance.integer(P + "hit_stop_ticks.max", 8));
    }

    /** After a freeze ends, hits do not freeze the rig again for this long (busy world bosses). */
    public int hitStopGapTicks() {
        return Math.max(0, balance.integer(P + "hit_stop_ticks.gap", 4));
    }

    /** Recoil away from the hitter in blocks before the damage scale (proposed). */
    public double flinchBlocks(Kind k) {
        double fallback = k == Kind.GROGGY ? 1.0 : pick(k, 0.22, 0.38, 0.05, 0.8);
        return Math.max(0, balance.number(P + "flinch_blocks." + k.key(), fallback));
    }

    /** Upper bound of a recoil after the damage scale. */
    public double flinchMaxBlocks() {
        return Math.max(0, balance.number(P + "flinch_blocks.max", 1.2));
    }

    /** The rig turns away from the hit by this many degrees (proposed). */
    public double flinchDegrees(Kind k) {
        double fallback = k == Kind.GROGGY ? 0 : pick(k, 4, 9, 1.5, 6);
        return balance.number(P + "flinch_degrees." + k.key(), fallback);
    }

    /** Head-up tilt of the heavy stagger (degrees). */
    public double staggerPitch() {
        return balance.number(P + "flinch_degrees.groggy_pitch", 14);
    }

    /** Interpolation ticks of the recoil back to place. */
    public int flinchReturnTicks() {
        return Math.max(1, balance.integer(P + "flinch_return_ticks", 4));
    }

    /** Screen shake of the hitter (0..1). */
    public double shake(Kind k) {
        double fallback = k == Kind.GROGGY ? 0.85 : pick(k, 0.12, 0.32, 0.05, 0.6);
        return Math.clamp(balance.number(P + "shake." + k.key(), fallback), 0, 1);
    }

    /** Screen shake when the hitter's combo reaches a new rank. */
    public double comboShake() {
        return Math.clamp(balance.number(P + "shake.combo", 0.22), 0, 1);
    }

    /** Hit sound pitch of the first hit of a combo. */
    public double pitchBase() {
        return balance.number(P + "combo_pitch.base", 0.9);
    }

    /** Pitch added per combo hit. */
    public double pitchStep() {
        return balance.number(P + "combo_pitch.step", 0.04);
    }

    public double pitchMax() {
        return balance.number(P + "combo_pitch.max", 1.5);
    }

    /** Lowest combo rank (1 D … 6 SS) whose reach plays the milestone sound and flash. */
    public int comboMilestoneRank() {
        return balance.integer(P + "combo_milestone_rank", 2);
    }

    /** Floating damage number life (ticks). */
    public int numberTicks() {
        return Math.max(6, (int) Math.round(balance.number(P + "numbers.seconds", 1.0) * 20));
    }

    /** How far a damage number rises (blocks). */
    public double numberRise() {
        return balance.number(P + "numbers.rise", 1.1);
    }

    /** Whether other fighters see a smaller copy of someone's damage number. */
    public boolean numbersForOthers() {
        return balance.bool(P + "numbers.others", true);
    }

    /** Live damage number displays per encounter (oldest go first). */
    public int numbersMax() {
        return Math.max(2, balance.integer(P + "numbers.max", 24));
    }
}
