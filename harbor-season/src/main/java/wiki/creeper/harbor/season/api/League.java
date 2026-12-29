package wiki.creeper.harbor.season.api;

import java.util.Optional;
import wiki.creeper.harbor.common.model.Keyed;

/** The division at catch time is retained after promotion. */
public enum League implements Keyed {
    ALL("전체", -1),
    BRONZE("브론즈", 0),
    SILVER("실버", 150),
    GOLD("골드", 350);

    public final String label;
    public final int threshold;

    League(String label, int threshold) {
        this.label = label;
        this.threshold = threshold;
    }

    @Override
    public String key() {
        return Keyed.keyOf(this);
    }

    public static Optional<League> parse(String raw) {
        for (League l : values()) if (l.label.equals(raw)) return Optional.of(l);
        return Keyed.fromKey(League.class, raw);
    }

    public static League at(int points) {
        return points >= GOLD.threshold ? GOLD : points >= SILVER.threshold ? SILVER : BRONZE;
    }

    public TitleId trophy() {
        return TitleId.of("league_" + key());
    }
}
