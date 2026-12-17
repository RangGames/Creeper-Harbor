package wiki.creeper.harbor.world.sea;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.id.RegionId;
import wiki.creeper.harbor.world.content.SeaEventDef;

final class EventCalendar {
    private EventCalendar() {}

    record Entry(
            SeaEventDef def, @Nullable RegionId region, Instant start, Instant end, String state) {
        boolean on(LocalDate date, ZoneId zone) {
            return start.isBefore(date.plusDays(1).atStartOfDay(zone).toInstant())
                    && end.isAfter(date.atStartOfDay(zone).toInstant());
        }
    }

    record History(
            List<SeaEventRepository.Row> rows,
            Map<String, Instant> last,
            Map<String, Integer> counts) {}

    static List<Entry> schedule(
            Map<String, SeaEventDef> defs,
            Set<String> enabled,
            History history,
            Instant now,
            LocalDate until,
            ZoneId zone) {
        List<Entry> entries = new ArrayList<>();
        Set<String> recorded = new HashSet<>();
        for (var row : history.rows()) {
            recorded.add(row.runId());
            var def = defs.get(row.eventId());
            if (def == null || row.state().equals("CANCELLED")) continue;
            var region = row.region();
            entries.add(
                    new Entry(
                            def,
                            region == null ? null : RegionId.parse(region),
                            row.startedAt(),
                            row.endsAt(),
                            row.state()));
        }
        // Project in order so a forecast consumes the same cooldown and quota as a run.
        for (String id : enabled) {
            var def = defs.get(id);
            if (def == null) continue;
            Instant last = history.last().get(id);
            int count = history.counts().getOrDefault(id, 0);
            for (LocalDate day = now.atZone(zone).toLocalDate().minusDays(1);
                    day.isBefore(until);
                    day = day.plusDays(1)) {
                var plan = EventPlanner.plan(def, day, zone).orElse(null);
                if (plan == null
                        || recorded.contains(plan.runId())
                        || !plan.startAt().isAfter(now)
                        || !EventPlanner.allowed(plan, last, count, true)) continue;
                entries.add(
                        new Entry(def, plan.region(), plan.startAt(), plan.endAt(), "FORECAST"));
                last = plan.startAt();
                count++;
            }
        }
        entries.sort(Comparator.comparing(Entry::start).thenComparing(e -> e.def().key()));
        return List.copyOf(entries);
    }

    static int slot(LocalDate day) {
        int index = day.withDayOfMonth(1).getDayOfWeek().getValue() - 1 + day.getDayOfMonth() - 1;
        return (index / 7) * 9 + 1 + index % 7;
    }
}
