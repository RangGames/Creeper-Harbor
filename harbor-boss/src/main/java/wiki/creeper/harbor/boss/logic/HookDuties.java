package wiki.creeper.harbor.boss.logic;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * Crew duties of the hook phase (proposed): while the anchors hold the line, the boss throws snags
 * (mud clumps, reed tangles) on the lines for the crew to clear, pulls the ship to one side for the
 * captain to follow, and harpoon hits make it flinch. This class only decides when a duty starts
 * and keeps cooldowns; the runtime {@code HookAssist} spawns markers and applies the results. Uses
 * no server API so it runs in unit tests with a fake clock.
 *
 * <p>Nothing is thrown at a crew that cannot answer it: snags need a helper (a present member not
 * holding a line) and pulls need someone at the helm, so a solo anchor fights the plain hook phase.
 */
public final class HookDuties {

    /**
     * Resolved rules (ticks and ratios). An interval of 0 turns that duty off.
     *
     * @param creditTicks contribution credited per helping action (counted as line-hold time)
     * @param snagIntervalTicks gap between snags
     * @param snagWindowTicks time to clear a snag before it jerks the line
     * @param snagTension tension added to the snagged anchor's line when not cleared
     * @param snagGauge hook gauge bonus for clearing a snag
     * @param snagClicks right-clicks needed to clear a snag by hand (a harpoon hit clears at once)
     * @param snagDistance blocks from the anchor toward the boss where the snag lands
     * @param snagMax snags on the water at the same time (also capped by the number of helpers)
     * @param harpoonGauge hook gauge bonus for a harpoon hit on the boss (0 = harpoons do nothing)
     * @param harpoonCooldownTicks per-player gap between counted harpoon hits
     * @param pullIntervalTicks gap between pulls
     * @param pullWindowTicks time for the captain to steer after a pull starts
     * @param pullRelief tension removed from every holding line when the captain follows the pull
     * @param pullJolt tension added to every holding line when the pull is missed
     * @param pullGauge hook gauge bonus when the captain follows the pull
     */
    public record Rules(
            int creditTicks,
            int snagIntervalTicks,
            int snagWindowTicks,
            double snagTension,
            double snagGauge,
            int snagClicks,
            double snagDistance,
            int snagMax,
            double harpoonGauge,
            int harpoonCooldownTicks,
            int pullIntervalTicks,
            int pullWindowTicks,
            double pullRelief,
            double pullJolt,
            double pullGauge) {

        public boolean snags() {
            return snagIntervalTicks > 0 && snagWindowTicks > 0 && snagMax > 0;
        }

        public boolean pulls() {
            return pullIntervalTicks > 0 && pullWindowTicks > 0;
        }

        public boolean harpoons() {
            return harpoonGauge > 0;
        }
    }

    private final Rules rules;
    private final Map<UUID, Long> lastHarpoon = new HashMap<>();
    private long nextSnag = Long.MAX_VALUE;
    private long nextPull = Long.MAX_VALUE;
    private boolean started;

    public HookDuties(Rules rules) {
        this.rules = rules;
    }

    public Rules rules() {
        return rules;
    }

    public boolean started() {
        return started;
    }

    /**
     * Hook phase began: the first snag comes one interval in, the first pull half an interval in,
     * so the two duties do not start on the same tick.
     */
    public void start(long now) {
        started = true;
        nextSnag = now + rules.snagIntervalTicks();
        nextPull = now + Math.max(1, rules.pullIntervalTicks() / 2);
    }

    /**
     * Whether to throw a snag on this tick. When it is due but nobody can answer it (no helper, no
     * raised line, or enough snags already up), it waits and is thrown as soon as that changes.
     *
     * @param helpers present members free to clear snags (not holding a line)
     * @param holding anchors holding a raised line
     * @param open snags currently on the water
     */
    public boolean snagDue(long now, int helpers, int holding, int open) {
        if (!started || !rules.snags() || now < nextSnag) {
            return false;
        }
        if (helpers <= 0 || holding <= 0 || open >= Math.min(rules.snagMax(), helpers)) {
            return false;
        }
        nextSnag = now + rules.snagIntervalTicks();
        return true;
    }

    /**
     * Whether to start a pull on this tick (same waiting rule as {@link #snagDue}).
     *
     * @param helmReady a present member who holds no line is at the helm
     * @param holding anchors holding a raised line
     * @param pullOpen a pull is still waiting for the captain
     */
    public boolean pullDue(long now, boolean helmReady, int holding, boolean pullOpen) {
        if (!started || !rules.pulls() || now < nextPull) {
            return false;
        }
        if (!helmReady || holding <= 0 || pullOpen) {
            return false;
        }
        nextPull = now + rules.pullIntervalTicks();
        return true;
    }

    /**
     * Harpoon hit on the boss: true if this player's hit counts now (and starts their cooldown).
     */
    public boolean harpoonReady(UUID player, long now) {
        if (!rules.harpoons()) {
            return false;
        }
        Long last = lastHarpoon.get(player);
        if (last != null && now - last < rules.harpoonCooldownTicks()) {
            return false;
        }
        lastHarpoon.put(player, now);
        return true;
    }
}
