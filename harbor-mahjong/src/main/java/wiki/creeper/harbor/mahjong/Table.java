package wiki.creeper.harbor.mahjong;

import java.util.UUID;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.mahjong.engine.BotLevel;
import wiki.creeper.harbor.mahjong.engine.Game;
import wiki.creeper.harbor.mahjong.engine.Rules;

/** A table: one match and up to four human seats (the rest are bots). Main thread. */
final class Table {

    final int id;

    /** Join code of a private table; null for a solo table. */
    final @Nullable String code;

    final Game game;
    BotLevel level;
    Rules rules;

    /** A ranked match: fixed rules, no room screen changes, ratings at the end. */
    final boolean ranked;

    /** Ranked: who each seat belongs to (a bot may finish for them). */
    final @Nullable UUID[] owners = new UUID[4];

    final String[] ownerNames = new String[4];
    final @Nullable Session[] seats = new Session[4];

    /** A seat held for a player who dropped out, until {@link #reservedUntil} (server tick). */
    final @Nullable UUID[] reserved = new UUID[4];

    final long[] reservedUntil = new long[4];
    UUID host;

    Table(int id, @Nullable String code, UUID host, Game game, BotLevel level, boolean ranked) {
        this.id = id;
        this.level = level;
        this.ranked = ranked;
        this.rules = ranked ? Rules.RANKED : Rules.DEFAULT;
        game.setBotLevel(level);
        this.code = code;
        this.host = host;
        this.game = game;
    }

    int humans() {
        int n = 0;
        for (Session s : seats) {
            if (s != null) {
                n++;
            }
        }
        return n;
    }

    /** A seat with no human and no reservation, or -1. */
    int freeSeat(long now) {
        for (int s = 0; s < 4; s++) {
            if (seats[s] == null && (reserved[s] == null || reservedUntil[s] < now)) {
                return s;
            }
        }
        return -1;
    }

    int reservedSeat(UUID id, long now) {
        for (int s = 0; s < 4; s++) {
            if (id.equals(reserved[s]) && reservedUntil[s] >= now && seats[s] == null) {
                return s;
            }
        }
        return -1;
    }

    /** Record mode: the bot level for a solo table, room for a private one. */
    String mode() {
        if (ranked) {
            return "rank";
        }
        return code != null ? "room" : level.name().toLowerCase(java.util.Locale.ROOT);
    }

    String describe() {
        StringBuilder b = new StringBuilder();
        b.append(code == null ? "solo" : "code " + code)
                .append(" · bots ")
                .append(level)
                .append(" · humans ")
                .append(humans())
                .append(" · phase ")
                .append(game.phase())
                .append(" · round ")
                .append(game.round() + 1);
        for (Session s : seats) {
            if (s != null) {
                b.append(' ').append(s.name);
            }
        }
        return b.toString();
    }
}
