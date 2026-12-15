package wiki.creeper.harbor.social.fortune;

import java.time.LocalDate;
import java.util.List;
import org.jspecify.annotations.Nullable;

/**
 * One player's fortune of one game day (table social_fortune, proposed). Drawn once at the shell
 * and stored, so every server reads the same reading.
 *
 * @param grade grade as drawn ({@link FortuneRules#GRADE_IDS})
 * @param focus today's field ({@link FortuneRules#FIELD_IDS})
 * @param stars stars 1..5 of every field, in {@link FortuneRules#FIELD_IDS} order
 * @param fish lucky fish id (null when none could be picked)
 * @param place lucky region id
 * @param hour lucky hour of the day (0..23)
 * @param number lucky number
 * @param greeting index of the grade's greeting line
 * @param line index of the focus field's line
 * @param closing index of the closing line
 * @param npc index of the NPC line, -1 for none
 * @param mission bad-luck mission id (bad grade only)
 * @param progress mission progress
 * @param cleared the bad-luck mission is done (the fortune counts as good)
 * @param charmUsed a charm turned a bad draw into a small one
 * @param bragged the player already bragged today
 * @param luckyCatches lucky fish rewards paid today
 */
public record Fortune(
        LocalDate day,
        String grade,
        String focus,
        List<Integer> stars,
        @Nullable String fish,
        @Nullable String place,
        int hour,
        int number,
        int greeting,
        int line,
        int closing,
        int npc,
        @Nullable String mission,
        int progress,
        boolean cleared,
        boolean charmUsed,
        boolean bragged,
        int luckyCatches) {

    public Fortune {
        stars = List.copyOf(stars);
    }

    /** The grade that counts now: a cleared bad fortune is good. */
    public String effectiveGrade() {
        return grade.equals(FortuneRules.BAD) && cleared ? FortuneRules.GOOD : grade;
    }

    /** Whether the bad-luck mission is still open. */
    public boolean missionOpen() {
        return grade.equals(FortuneRules.BAD) && !cleared && mission != null;
    }

    public int stars(String field) {
        int i = FortuneRules.FIELD_IDS.indexOf(field);
        return i < 0 || i >= stars.size() ? 0 : stars.get(i);
    }

    public Fortune withProgress(int progress, boolean cleared) {
        return new Fortune(
                day,
                grade,
                focus,
                stars,
                fish,
                place,
                hour,
                number,
                greeting,
                line,
                closing,
                npc,
                mission,
                progress,
                cleared,
                charmUsed,
                bragged,
                luckyCatches);
    }

    public Fortune withBragged() {
        return new Fortune(
                day,
                grade,
                focus,
                stars,
                fish,
                place,
                hour,
                number,
                greeting,
                line,
                closing,
                npc,
                mission,
                progress,
                cleared,
                charmUsed,
                true,
                luckyCatches);
    }

    public Fortune withLuckyCatches(int n) {
        return new Fortune(
                day, grade, focus, stars, fish, place, hour, number, greeting, line, closing, npc,
                mission, progress, cleared, charmUsed, bragged, n);
    }

    /** Stars as stored ("4,3,5,2,1"). */
    String starsText() {
        return String.join(",", stars.stream().map(String::valueOf).toList());
    }

    static List<Integer> parseStars(String raw) {
        if (raw.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(raw.split(",", -1))
                .map(s -> Integer.parseInt(s.trim()))
                .toList();
    }
}
