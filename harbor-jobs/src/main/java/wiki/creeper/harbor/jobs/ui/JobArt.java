package wiki.creeper.harbor.jobs.ui;

import static wiki.creeper.harbor.jobs.ui.JobGlyphs.*;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import wiki.creeper.harbor.common.model.JobTier;
import wiki.creeper.harbor.jobs.api.JobState;
import wiki.creeper.harbor.jobs.content.JobsBalance;

/** Compose a six-row title from two background halves and positioned bitmap glyphs. */
final class JobArt {
    private final StringBuilder text = new StringBuilder();
    private int cursor = 8;

    private JobArt(Strip panel) {
        put(0, panel, 0);
        put(88, panel, 1);
    }

    private void put(int x, Strip strip, int index) {
        if (index < 0 || index >= strip.count() || x < 0 || x + strip.width() > 176) {
            throw new IllegalArgumentException(
                    "Invalid job glyph: " + strip + " at " + x + " index " + index);
        }
        if (cursor != x) text.append((char) (0xe100 + x - cursor));
        text.append((char) (strip.first() + index));
        cursor = x + strip.width() + 1;
    }

    private void right(int x, Strip strip, String value) {
        int start = x;
        for (int i = 0; i < value.length(); i++)
            start -= value.charAt(i) == ' ' ? 1 : strip.width();
        for (int i = 0; i < value.length(); i++) {
            char ch = value.charAt(i);
            if (ch == ' ') {
                start++;
                continue;
            }
            put(start, strip, DIGITS.indexOf(ch));
            start += strip.width();
        }
    }

    static String count(long amount) {
        String units = " 만억조경";
        int i = 0;
        while (amount > 99999 && i < units.length() - 1) {
            amount /= 10000;
            i++;
        }
        return Long.toString(amount) + (i == 0 ? "" : units.substring(i, i + 1)) + "개";
    }

    private void level(int x, Strip strip, int value) {
        put(x - strip.width(), strip, Math.clamp(value, 0, strip.count() - 1));
    }

    static JobArt overview(
            JobState state,
            String job,
            int quality,
            long points,
            long learned,
            long stored,
            long limit,
            int nextLevel) {
        var art = new JobArt(INFO);
        int title = JOBS.indexOf(job);
        art.put(43, JOB, Math.max(0, title));
        art.level(162, LEVEL, state.level());
        boolean last = state.tier() == JobTier.THIRD;
        boolean capped = state.level() >= state.levelCap();
        boolean waiting = capped && !last;
        long exp = waiting ? stored : state.exp();
        long need = waiting ? limit : state.nextLevelExp();
        if (waiting) art.put(44, OVERFLOW, 0);
        if (need > 0) art.right(162, EXP, String.format(Locale.ROOT, "%,d / %,d", exp, need));
        else art.put(82, EXP_STATE, capped ? 1 : 0);
        int fill =
                need == 0 ? (capped ? 116 : 0) : Math.clamp(Math.round(116.0 * exp / need), 0, 116);
        art.put(45, BAR, fill);
        art.put(10, QUALITY, quality - 1);
        String balance = count(points), owned = count(learned);
        art.right(88 + balance.length() * COUNT.width() / 2, COUNT, balance);
        art.right(142 + owned.length() * COUNT.width() / 2, COUNT, owned);
        // The four second jobs and the four third jobs have matching line order in jobs.yml.
        art.put(13, NEXT, last ? NEXT.count() - 1 : Math.max(0, title));
        if (!last) art.level(160, GOAL, nextLevel);
        art.put(62, ADVANCE, last ? 1 : 0);
        return art;
    }

    static JobArt admin(Optional<Integer> median, List<JobsBalance.CatchUp> rules) {
        var art = new JobArt(ADMIN);
        art.level(161, MEDIAN, median.orElse(0));
        for (int i = 0; i < Math.min(2, rules.size()); i++) {
            var rule = rules.get(i);
            art.put(8, i == 0 ? RULE_0_0 : RULE_1_0, 0);
            art.put(88, i == 0 ? RULE_0_1 : RULE_1_1, 0);
            art.right(20, i == 0 ? WEEK_0 : WEEK_1, Integer.toString(rule.week()));
            art.right(88, i == 0 ? GAP_0 : GAP_1, Integer.toString(rule.gap()));
            art.right(161, i == 0 ? BONUS_0 : BONUS_1, "+" + Math.round(rule.bonus() * 100) + "%");
        }
        return art;
    }

    static JobArt tree(
            String left,
            String right,
            boolean selectedRight,
            int nav,
            long balance,
            int unlock,
            long paid,
            long required) {
        var art = new JobArt(TREE);
        art.tab(8, left, !selectedRight);
        art.tab(98, right, selectedRight);
        art.put(116, NAV, nav);
        art.right(73, POINTS, count(balance));
        art.put(97, PROGRESS, unlock);
        String progress = required <= 0 ? count(paid) : paid + " / " + required;
        if (progress.length() > 9) progress = progress.replace(" ", "");
        art.right(164, POINTS, progress.length() > 9 ? count(paid) : progress);
        return art;
    }

    private void tab(int x, String name, boolean selected) {
        int i = TABS.indexOf(name);
        if (i < 0) i = TABS.indexOf("직업 기술");
        put(x, TAB, 2 * i + (selected ? 1 : 0));
    }

    private static final Strip[] TIERS = {TIER_1, TIER_2, TIER_3};
    private static final Strip[] CARDS = {CARD_1, CARD_2, CARD_3};
    private static final Strip[] RANKS = {RANK_1, RANK_2, RANK_3};
    private static final Strip[] LOCKS = {LOCKED_1, LOCKED_2, LOCKED_3};

    void tier(int tier, boolean locked) {
        if (tier > 1) put(15, tier == 2 ? LINK_2 : LINK_3, 0);
        put(8, TIERS[tier - 1], locked ? 1 : 0);
    }

    void card(int tier, int column, String name, int rank, int max, boolean locked) {
        int x = 26 + 72 * column;
        int i = NODES.indexOf(name);
        if (i < 0) i = NODES.size() - 1;
        put(x, CARDS[tier - 1], i * 2 + (locked ? 1 : 0));
        var strip = (locked ? LOCKS : RANKS)[tier - 1];
        int index =
                (max <= 5 && rank <= max) ? (max - 1) * (max + 2) / 2 + rank : strip.count() - 1;
        put(x + 53, strip, index);
    }

    String glyphs() {
        return text.toString();
    }
}
