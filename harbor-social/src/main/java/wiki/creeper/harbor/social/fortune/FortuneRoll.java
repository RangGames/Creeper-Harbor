package wiki.creeper.harbor.social.fortune;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.SplittableRandom;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.content.type.FishDef;
import wiki.creeper.harbor.common.model.Grade;

/** Each card has a separate stream. Only the committed row is used for reviews. */
public final class FortuneRoll {

    /** Chance (percent) that an NPC adds a line. */
    private static final int NPC_CHANCE = 25;

    private FortuneRoll() {}

    /**
     * ContentSnapshot already filters unreleased fish. No special requirements for a daily target.
     */
    static boolean eligible(FishDef f) {
        return !f.grade().isAtLeast(Grade.EPIC)
                && !f.releaseOnly()
                && f.unlockFlag() == null
                && f.jobTierMin() == 0
                && f.extra().isEmpty()
                && f.bait().isEmpty()
                && f.area().isEmpty()
                && f.time().isEmpty()
                && f.weather().isEmpty()
                && f.moon().isEmpty();
    }

    private static final String HARBOR = "harbor:region/harbor";

    record Target(String region, List<String> candidates) {}

    /** Keep the target fish and the lucky place together, including repairs of legacy draws. */
    static Target target(
            Collection<FishDef> published,
            Set<String> caught,
            @Nullable String previous,
            UUID player,
            LocalDate day) {
        Set<String> places = new TreeSet<>();
        places.add(HARBOR);
        if (previous != null) places.add(previous);
        for (FishDef f : published) {
            if (caught.contains(f.id().toString())) places.add(f.region().toString());
        }
        var pools = new TreeMap<String, List<String>>();
        for (FishDef f : published) {
            String region = f.region().toString();
            if (places.contains(region) && eligible(f)) {
                pools.computeIfAbsent(region, key -> new ArrayList<>()).add(f.id().toString());
            }
        }
        if (pools.isEmpty()) return new Target(HARBOR, List.of());
        List<String> keys = List.copyOf(pools.keySet());
        String region =
                previous != null && pools.containsKey(previous)
                        ? previous
                        : keys.get(random(player, day).split().nextInt(keys.size()));
        return new Target(region, pools.getOrDefault(region, List.of()).stream().sorted().toList());
    }

    /** Prefer a remaining configured hour. After the last one, use the current hour. */
    static int firstHour(int from, int now) {
        int start = Math.clamp(from, 0, 23);
        return Math.max(start, now);
    }

    /** The random source of a player's day. */
    static SplittableRandom random(UUID player, LocalDate day) {
        long seed =
                player.getMostSignificantBits() * 31
                        ^ player.getLeastSignificantBits()
                        ^ day.toEpochDay() * 0x9E3779B97F4A7C15L;
        return new SplittableRandom(seed);
    }

    record Picks(int grade, int field, int luck, long shuffle) {
        Picks {
            if (grade < 0
                    || grade >= 7
                    || field < 0
                    || field >= 7
                    || luck < 0
                    || luck >= 7
                    || grade == field
                    || field == luck
                    || grade == luck)
                throw new IllegalArgumentException("Expected three distinct positions");
        }

        SplittableRandom stream(UUID player, LocalDate day, int slot) {
            long daily = random(player, day).nextLong();
            return new SplittableRandom(daily ^ shuffle ^ ((slot + 1) * 0xD1342543DE82EF95L));
        }
    }

    /**
     * @param fish lucky fish candidates (ids, may be empty)
     * @param places lucky region candidates (ids, may be empty)
     * @param hourFrom first lucky hour candidate
     * @param hourTo last lucky hour candidate
     * @param numberMax lucky numbers go 1..numberMax
     */
    static Fortune roll(
            FortuneRules rules,
            UUID player,
            LocalDate day,
            List<String> fish,
            List<String> places,
            int hourFrom,
            int hourTo,
            int numberMax,
            Picks picks,
            boolean twoFair) {
        var gradeRandom = picks.stream(player, day, picks.grade());
        FortuneRules.Grade grade = weighted(rules.grades(), gradeRandom);
        // A third fair draw becomes good. Great and bad keep their original odds.
        if (twoFair && grade.id().equals("fair"))
            grade = rules.grade(FortuneRules.GOOD).orElse(grade);
        var r = picks.stream(player, day, picks.field());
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
        r = picks.stream(player, day, picks.luck());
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
