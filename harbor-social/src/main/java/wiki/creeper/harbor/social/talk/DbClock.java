package wiki.creeper.harbor.social.talk;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;

/**
 * Reads times the database wrote itself ({@code DEFAULT CURRENT_TIMESTAMP}). When the database
 * session runs in another time zone than this JVM (a database container on UTC, a server on Korean
 * time), those values come back shifted by whole hours, and a message sent a moment ago read "9
 * hours ago". The shift is measured once (database clock against ours, rounded to 15 minutes) and
 * taken off every such value.
 */
final class DbClock {

    private static final long STEP_MILLIS = Duration.ofMinutes(15).toMillis();

    private static volatile @org.jspecify.annotations.Nullable Duration skew;

    private DbClock() {}

    /** The real instant of a timestamp the database wrote. */
    static Instant at(Connection c, Timestamp written) throws SQLException {
        return written.toInstant().minus(skew(c));
    }

    private static Duration skew(Connection c) throws SQLException {
        Duration s = skew;
        if (s != null) {
            return s;
        }
        try (PreparedStatement ps = c.prepareStatement("SELECT CURRENT_TIMESTAMP(3)");
                ResultSet rs = ps.executeQuery()) {
            rs.next();
            long diff =
                    rs.getTimestamp(1).toInstant().toEpochMilli() - Instant.now().toEpochMilli();
            s = Duration.ofMillis(Math.round((double) diff / STEP_MILLIS) * STEP_MILLIS);
        }
        skew = s;
        return s;
    }
}
