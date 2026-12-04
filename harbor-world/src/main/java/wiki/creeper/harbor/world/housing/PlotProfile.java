package wiki.creeper.harbor.world.housing;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.bukkit.WeatherType;
import org.jspecify.annotations.Nullable;

/**
 * Owner-set plot extras (housing_profile + housing_ban, proposed): display name, greeting shown on
 * entry, personal time and weather for everyone inside, the visit count and the ban list.
 *
 * @param name plot name ("" = "&lt;owner&gt;'s dock")
 * @param greeting subtitle shown on entry ("" = none)
 * @param visits unique visitors per day, summed
 * @param banned players who may not enter
 * @param visitorFlags what visitors may use ({@link #DOORS}, {@link #SWITCHES}, {@link #MUSIC})
 */
record PlotProfile(
        String name,
        String greeting,
        Time time,
        Weather weather,
        int visits,
        Set<UUID> banned,
        int visitorFlags) {

    /** Doors, trapdoors and fence gates. */
    static final int DOORS = 1;

    /** Buttons and levers. */
    static final int SWITCHES = 2;

    /** Note blocks and jukeboxes. */
    static final int MUSIC = 4;

    static final List<Integer> FLAGS = List.of(DOORS, SWITCHES, MUSIC);

    static final PlotProfile EMPTY =
            new PlotProfile("", "", Time.DEFAULT, Weather.DEFAULT, 0, Set.of(), DOORS);

    boolean visitorsMay(int flag) {
        return (visitorFlags & flag) != 0;
    }

    static String flagKey(int flag) {
        return switch (flag) {
            case DOORS -> "doors";
            case SWITCHES -> "switches";
            default -> "music";
        };
    }

    PlotProfile {
        banned = Set.copyOf(banned);
    }

    /** Personal time inside the plot. */
    enum Time {
        DEFAULT(-1),
        DAWN(23000),
        DAY(6000),
        SUNSET(12500),
        NIGHT(18000);

        final long ticks;

        Time(long ticks) {
            this.ticks = ticks;
        }

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        /** The value step places further in the menu cycle. */
        Time cycle(int step) {
            java.util.List<Time> all = java.util.List.of(values());
            return all.get(Math.floorMod(all.indexOf(this) + step, all.size()));
        }

        static Time parse(@Nullable String raw) {
            try {
                return raw == null ? DEFAULT : valueOf(raw);
            } catch (IllegalArgumentException e) {
                return DEFAULT;
            }
        }
    }

    /** Personal weather inside the plot. */
    enum Weather {
        DEFAULT(null),
        CLEAR(WeatherType.CLEAR),
        RAIN(WeatherType.DOWNFALL);

        final @Nullable WeatherType type;

        Weather(@Nullable WeatherType type) {
            this.type = type;
        }

        String key() {
            return name().toLowerCase(java.util.Locale.ROOT);
        }

        /** The value step places further in the menu cycle. */
        Weather cycle(int step) {
            java.util.List<Weather> all = java.util.List.of(values());
            return all.get(Math.floorMod(all.indexOf(this) + step, all.size()));
        }

        static Weather parse(@Nullable String raw) {
            try {
                return raw == null ? DEFAULT : valueOf(raw);
            } catch (IllegalArgumentException e) {
                return DEFAULT;
            }
        }
    }

    PlotProfile withText(String name, String greeting) {
        return new PlotProfile(name, greeting, time, weather, visits, banned, visitorFlags);
    }

    PlotProfile withTime(Time time) {
        return new PlotProfile(name, greeting, time, weather, visits, banned, visitorFlags);
    }

    PlotProfile withWeather(Weather weather) {
        return new PlotProfile(name, greeting, time, weather, visits, banned, visitorFlags);
    }

    PlotProfile withVisits(int visits) {
        return new PlotProfile(name, greeting, time, weather, visits, banned, visitorFlags);
    }

    PlotProfile withBanned(Set<UUID> banned) {
        return new PlotProfile(name, greeting, time, weather, visits, banned, visitorFlags);
    }

    PlotProfile withVisitorFlags(int visitorFlags) {
        return new PlotProfile(name, greeting, time, weather, visits, banned, visitorFlags);
    }
}
