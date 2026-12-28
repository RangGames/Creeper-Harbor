package wiki.creeper.harbor.world.housing;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.*;

/** Bounded, indexed personal history. IDs are generated before the first async write. */
final class BuildHistory {
    static final long DAY = 86_400_000L;
    static final int LIMIT = 1000;

    record Edit(
            UUID revision,
            UUID fleet,
            long plot,
            UUID actor,
            String nickname,
            long time,
            int x,
            int y,
            int z,
            String before,
            String after,
            String previous,
            String decor) {
        String stamp() {
            return revision + "/" + (after.equals("minecraft:air") ? "-" : actor);
        }

        boolean cancels(Edit place) {
            return previous.equals(place.stamp())
                    && actor.equals(place.actor())
                    && plot == place.plot()
                    && fleet.equals(place.fleet())
                    && x == place.x()
                    && y == place.y()
                    && z == place.z()
                    && after.equals("minecraft:air")
                    && place.before().equals(after)
                    && before.equals(place.after())
                    && !place.decor().startsWith("!");
        }

        boolean paidFor(String currentTag) {
            return !currentTag.isEmpty()
                    && before.equals("minecraft:air")
                    && !after.equals("minecraft:air")
                    && decor.equals("paid|" + currentTag);
        }

        boolean matches(String current, String data) {
            return stamp().equals(current) && after.equals(data);
        }
    }

    record Author(UUID id, String name) {}

    static void write(Connection c, List<Edit> batch) throws SQLException {
        try (var s =
                c.prepareStatement(
                        """
        INSERT INTO housing_build_edit(revision,fleet,plot,actor,nickname,at_ms,x,y,z,before_data,after_data,previous,decor)
        VALUES(?,?,?,?,?,?,?,?,?,?,?,?,?) ON DUPLICATE KEY UPDATE revision=VALUES(revision)
        """)) {
            for (Edit e : batch) {
                s.setObject(1, e.revision);
                s.setObject(2, e.fleet);
                s.setLong(3, e.plot);
                s.setObject(4, e.actor);
                s.setString(5, e.nickname);
                s.setLong(6, e.time);
                s.setInt(7, e.x);
                s.setInt(8, e.y);
                s.setInt(9, e.z);
                s.setString(10, e.before);
                s.setString(11, e.after);
                s.setString(12, e.previous);
                s.setString(13, e.decor);
                s.addBatch();
            }
            s.executeBatch();
        }
    }

    static List<Edit> read(Connection c, UUID fleet, long plot, UUID actor, long since, int limit)
            throws SQLException {
        List<Edit> result = new ArrayList<>();
        try (var s =
                c.prepareStatement(
                        """
        SELECT revision,nickname,at_ms,x,y,z,before_data,after_data,previous,decor FROM housing_build_edit
        WHERE fleet=? AND plot=? AND actor=? AND undone=FALSE AND at_ms>=? ORDER BY seq DESC LIMIT ?
        """)) {
            s.setObject(1, fleet);
            s.setLong(2, plot);
            s.setObject(3, actor);
            s.setLong(4, since);
            s.setInt(5, Math.min(LIMIT, limit));
            try (var r = s.executeQuery()) {
                while (r.next())
                    result.add(
                            new Edit(
                                    r.getObject(1, UUID.class),
                                    fleet,
                                    plot,
                                    actor,
                                    r.getString(2),
                                    r.getLong(3),
                                    r.getInt(4),
                                    r.getInt(5),
                                    r.getInt(6),
                                    r.getString(7),
                                    r.getString(8),
                                    r.getString(9),
                                    r.getString(10)));
            }
        }
        return result;
    }

    static List<Author> authors(Connection c, UUID fleet, long plot, long since)
            throws SQLException {
        List<Author> result = new ArrayList<>();
        try (var s =
                c.prepareStatement(
                        """
        SELECT actor,MAX(nickname) FROM housing_build_edit WHERE fleet=? AND plot=? AND at_ms>=?
        GROUP BY actor ORDER BY MAX(seq) DESC LIMIT 180
        """)) {
            s.setObject(1, fleet);
            s.setLong(2, plot);
            s.setLong(3, since);
            try (var r = s.executeQuery()) {
                while (r.next()) result.add(new Author(r.getObject(1, UUID.class), r.getString(2)));
            }
        }
        return result;
    }

    static void mark(Connection c, List<UUID> ids) throws SQLException {
        if (ids.isEmpty()) return;
        String placeholders = String.join(",", Collections.nCopies(ids.size(), "?"));
        try (var s =
                c.prepareStatement(
                        "UPDATE housing_build_edit SET undone=TRUE WHERE revision IN ("
                                + placeholders
                                + ")")) {
            for (int i = 0; i < ids.size(); i++) s.setObject(i + 1, ids.get(i));
            s.executeUpdate();
        }
    }

    static void prune(Connection c, long now) throws SQLException {
        try (var s =
                c.prepareStatement(
                        "DELETE FROM housing_build_edit WHERE at_ms<? ORDER BY at_ms LIMIT 1000")) {
            s.setLong(1, now - DAY);
            s.executeUpdate();
        }
    }

    // Proposed limit per player per fleet. A rolling window prevents bursts straddling a reset.
    static final class Burst {
        final ArrayDeque<Long> times = new ArrayDeque<>();
        long blocked;

        boolean permit(long now) {
            if (now < blocked) return false;
            while (!times.isEmpty() && times.getFirst() <= now - 3000) times.removeFirst();
            if (times.size() >= 36) {
                times.clear();
                blocked = now + 30000;
                return false;
            }
            times.addLast(now);
            return true;
        }
    }
}
