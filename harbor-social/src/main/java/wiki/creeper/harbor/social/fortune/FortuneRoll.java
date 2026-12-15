package wiki.creeper.harbor.social.fortune;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.SplittableRandom;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * Draws a fortune. The result depends only on (player, day) and the candidates, so drawing again
 * gives the same reading (the stored row is still the source of truth). No server API.
 */
public final class FortuneRoll {

    /** Chance (percent) that an NPC adds a line. */
    private static final int NPC_CHANCE = 25;

    private FortuneRoll() {}

    /** The random source of a player's day. */
    static SplittableRandom random(UUID player, LocalDate day) {
        long seed =
                player.getMostSignificantBits() * 31
                        ^ player.getLeastSignificantBits()
                        ^ day.toEpochDay() * 0x9E3779B97F4A7C15L;
        return new SplittableRandom(seed);
    }

    /**
     * @param fish lucky fish candidates (ids, may be empty)
     * @param places lucky region candidates (ids, may be empty)
     * @param hourFrom first lucky hour candidate
     * @param hourTo last lucky hour candidate
     * @param numberMax lucky numbers go 1..numberMax
     */
    public static Fortune roll(
            FortuneRules rules,
            UUID player,
            LocalDate day,
            List<String> fish,
            List<String> places,
            int hourFrom,
            int hourTo,
            int numberMax) {
        SplittableRandom r = random(player, day);
        FortuneRules.Grade grade = weighted(rules.grades(), r);
        boolean bad = grade.id().equals(FortuneRules.BAD);
        List<String> fieldIds = FortuneRules.FIELD_IDS;
        String focus = fieldIds.get(r.nextInt(fieldIds.size()));
        List<Integer> stars = new ArrayList<>();
        for (String f : fieldIds) {
            int s;
            if (bad) {
                s = 1 + r.nextInt(2);
            } else if (f.equals(focus)) {
                s = grade.id().equals(FortuneRules.GREAT) ? 5 : 4 + r.nextInt(2);
            } else {
                s = 1 + r.nextInt(4);
            }
            stars.add(s);
        }
        @Nullable String luckyFish = fish.isEmpty() ? null : fish.get(r.nextInt(fish.size()));
        @Nullable String place = places.isEmpty() ? null : places.get(r.nextInt(places.size()));
        int from = Math.clamp(hourFrom, 0, 23);
        int to = Math.clamp(hourTo, from, 23);
        int hour = from + r.nextInt(to - from + 1);
        int number = 1 + r.nextInt(Math.max(1, numberMax));
        int greeting = r.nextInt(1000);
        int line = r.nextInt(1000);
        int closing = r.nextInt(1000);
        int npc = r.nextInt(100) < NPC_CHANCE ? r.nextInt(1000) : -1;
        @Nullable String mission = null;
        if (bad && !rules.missions().isEmpty()) {
            mission = rules.missions().get(r.nextInt(rules.missions().size())).id();
        }
        return new Fortune(
                day,
                grade.id(),
                focus,
                stars,
                luckyFish,
                place,
                hour,
                number,
                greeting,
                line,
                closing,
                npc,
                mission,
                0,
                false,
                false,
                false,
                0);
    }

    /** The same fortune turned from bad into small by a charm (no mission). */
    static Fortune charmed(Fortune f) {
        List<Integer> stars = f.stars().stream().map(s -> Math.max(s, 2)).toList();
        return new Fortune(
                f.day(),
                FortuneRules.SMALL,
                f.focus(),
                stars,
                f.fish(),
                f.place(),
                f.hour(),
                f.number(),
                f.greeting(),
                f.line(),
                f.closing(),
                f.npc(),
                null,
                0,
                false,
                true,
                false,
                0);
    }

    private static FortuneRules.Grade weighted(
            List<FortuneRules.Grade> grades, SplittableRandom r) {
        int total = grades.stream().mapToInt(FortuneRules.Grade::weight).sum();
        if (total <= 0) {
            return grades.getFirst();
        }
        int roll = r.nextInt(total);
        for (FortuneRules.Grade g : grades) {
            roll -= g.weight();
            if (roll < 0) {
                return g;
            }
        }
        return grades.getLast();
    }

    /**
     * Compatibility of two players' fortunes of a day, 0..100: a base from the pair and day, more
     * for the same focus and for good grades.
     */
    public static int match(UUID a, UUID b, Fortune fa, Fortune fb) {
        UUID lo = a.compareTo(b) < 0 ? a : b;
        UUID hi = lo.equals(a) ? b : a;
        SplittableRandom r =
                new SplittableRandom(
                        lo.getMostSignificantBits()
                                ^ hi.getLeastSignificantBits() * 31
                                ^ fa.day().toEpochDay());
        int score = 35 + r.nextInt(41);
        if (fa.focus().equals(fb.focus())) {
            score += 15;
        }
        score += bonus(fa.effectiveGrade()) + bonus(fb.effectiveGrade());
        return Math.clamp(score, 0, 100);
    }

    private static int bonus(String grade) {
        return switch (grade) {
            case FortuneRules.GREAT -> 8;
            case FortuneRules.GOOD -> 5;
            case FortuneRules.BAD -> -5;
            default -> 2;
        };
    }
}
