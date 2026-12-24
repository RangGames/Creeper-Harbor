package wiki.creeper.harbor.jobs.service;

import java.time.DateTimeException;
import java.time.Instant;
import java.util.Optional;
import wiki.creeper.harbor.jobs.api.Practice;
import wiki.creeper.harbor.jobs.content.Technique;

/** Activation snapshot. A line switch cannot grant an extra charge or transfer the buff. */
public record TechniqueWindow(Practice track, int tier, Instant ends, Instant ready) {
    public static TechniqueWindow start(Technique spec, int count, int tier, Instant now) {
        return new TechniqueWindow(
                spec.track(),
                tier,
                now.plusSeconds(spec.durationAt(count)),
                now.plusSeconds(spec.cooldown()));
    }

    public static String flag(Practice track) {
        return track == Practice.ROD ? "jobs/technique/common" : "jobs/technique/specialty";
    }

    public boolean applies(Practice current, int currentTier, Instant now) {
        return current == track && currentTier >= tier && now.isBefore(ends);
    }

    public String encode() {
        return track.name() + "," + tier + "," + ends.toEpochMilli() + "," + ready.toEpochMilli();
    }

    public static Optional<TechniqueWindow> decode(String value) {
        String[] parts = value.split(",", -1);
        if (parts.length != 4) return Optional.empty();
        try {
            var track = Practice.valueOf(parts[0]);
            int tier = Integer.parseInt(parts[1]);
            var ends = Instant.ofEpochMilli(Long.parseLong(parts[2]));
            var ready = Instant.ofEpochMilli(Long.parseLong(parts[3]));
            if (tier < 1 || tier > 3 || ends.isAfter(ready)) return Optional.empty();
            return Optional.of(new TechniqueWindow(track, tier, ends, ready));
        } catch (IllegalArgumentException | DateTimeException ignored) {
            return Optional.empty();
        }
    }
}
