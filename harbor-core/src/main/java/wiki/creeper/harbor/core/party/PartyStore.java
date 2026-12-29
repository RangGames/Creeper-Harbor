package wiki.creeper.harbor.core.party;

import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.*;
import java.util.*;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.redis.Envelope;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.PartyService.Party;
import wiki.creeper.harbor.core.api.PartyService.Result;

/**
 * Each party (including outstanding offers) is one compare-and-swap unit. The reverse index
 * guarantees one seat OR pending invitation per player. A command touching two rooms, such as
 * creating a party while invited, replaces both or neither. No game-thread I/O.
 */
final class PartyStore {
    static final String ROOMS = "harbor:parties";
    // Reverse seat/offer index and short disconnect and encounter leases (proposed).
    static final String INDEX = "harbor:party:seat";
    static final String HOLD = "harbor:party:hold:";
    static final String BUSY = "harbor:party:busy:";
    static final Channel<Commit> CHANGES = new Channel<>("harbor:party", Commit.class);
    static final long STALE = Duration.ofHours(12).toMillis();
    private static final String[] KEYS = {
        ROOMS, INDEX, CHANGES.name(), SessionLocks.KEY_PREFIX, BUSY, DepartureStore.BOARD, HOLD
    };

    // Compare the exact bytes read, not only the leader or the party id. Never replay a
    // command after a timeout (unknown commit outcome); only conflicts explicitly retry.
    private static final String LOOKUP =
            """
            local function room(player)
              local id=redis.call('HGET',KEYS[2],player)
              if not id then return '' end
              return redis.call('HGET',KEYS[1],id) or ''
            end
            """;
    private static final String READ = LOOKUP + "return {room(ARGV[1]),room(ARGV[2])}";
    private static final String COMMIT =
            LOOKUP
                    + """
            if room(ARGV[1])~=ARGV[3] or room(ARGV[2])~=ARGV[4] then return 0 end
            local op=cjson.decode(ARGV[5])
            local session=redis.call('GET',KEYS[4]..ARGV[1])
            if op.drop then
              if session or redis.call('EXISTS',KEYS[7]..ARGV[1])==1 then return 2 end
            elseif session~='owned:'..op.server then return 2 end
            if op.online and not redis.call('GET',KEYS[4]..ARGV[2]) then return 3 end
            for _,player in ipairs(op.protectedPlayers) do
              if redis.call('EXISTS',KEYS[5]..player)==1 then return 4 end
            end
            if op.validUntil>0 then
              local t=redis.call('TIME')
              if t[1]*1000+math.floor(t[2]/1000)>=op.validUntil then return 5 end
            end
            """
                    + DepartureStore.APPROVE
                    + """
            for player,id in pairs(op.release) do
              if redis.call('HGET',KEYS[2],player)==id then redis.call('HDEL',KEYS[2],player) end
            end
            for id,value in pairs(op.rooms) do
              if value=='' then redis.call('HDEL',KEYS[1],id)
              else redis.call('HSET',KEYS[1],id,value) end
            end
            for player,id in pairs(op.claim) do redis.call('HSET',KEYS[2],player,id) end
            redis.call('PUBLISH',KEYS[3],ARGV[6])
            return 1
            """;

    /**
     * All current writes maintain the index. Rebuild it for snapshots from the previous version and
     * after Redis recoveries. Bound the number of rooms per script.
     */
    private static final String RESTORE =
            """
            local added={}
            local now=tonumber(ARGV[1])
            local limit=tonumber(ARGV[2])
            local function release(player,id)
              if redis.call('HGET',KEYS[2],player)==id then redis.call('HDEL',KEYS[2],player) end
            end
            for i=3,#ARGV,2 do
              local id=ARGV[i]
              local raw=ARGV[i+1]
              if redis.call('HGET',KEYS[1],id)==raw then
                local room=cjson.decode(raw)
                local keep=not tonumber(room.updatedAt) or tonumber(room.updatedAt)>=limit
                for _,m in ipairs(room.party.members) do
                  if keep then break end
                  if redis.call('EXISTS',KEYS[4]..m.player)==1 then keep=true end
                end
                if keep then table.insert(added,id) else redis.call('HDEL',KEYS[1],id) end
                for _,m in ipairs(room.party.members) do
                  if keep then redis.call('HSETNX',KEYS[2],m.player,id) else release(m.player,id) end
                end
                if type(room.offers)=='table' then
                  for player,invite in pairs(room.offers) do
                    if keep and (tonumber(invite.expiresAt) or 0)>now then redis.call('HSETNX',KEYS[2],player,id)
                    else release(player,id) end
                  end
                end
              end
            end
            return added
            """;

    record Commit(
            PartyChange change,
            PartyChange.Delta delta,
            List<UUID> previous,
            Map<UUID, UUID> withdrawn) {}

    record Outcome(Result result, @Nullable Commit commit, @Nullable String problem) {
        static Outcome error(String key) {
            return new Outcome(Result.UNSUPPORTED, null, key);
        }
    }

    private record Write(
            String server,
            boolean drop,
            boolean online,
            Set<UUID> protectedPlayers,
            long validUntil,
            String application,
            Map<UUID, String> release,
            Map<UUID, String> claim,
            Map<UUID, String> rooms) {}

    private final RedisCommands<String, String> redis;
    private final String server;

    PartyStore(RedisCommands<String, String> redis, String server) {
        this.redis = redis;
        this.server = server;
    }

    private List<String> read(UUID a, UUID b) {
        return Objects.requireNonNull(
                redis.eval(READ, ScriptOutputType.MULTI, KEYS, a.toString(), b.toString()));
    }

    private static @Nullable PartyRoom parse(String json) {
        return json.isEmpty() ? null : Json.GSON.fromJson(json, PartyRoom.class);
    }

    @Nullable PartyRoom room(UUID player) {
        String raw =
                redis.eval(
                        LOOKUP + "return room(ARGV[1])",
                        ScriptOutputType.VALUE,
                        KEYS,
                        player.toString());
        return parse(Objects.requireNonNull(raw));
    }

    List<UUID> chat(UUID player) {
        return chat(player, null);
    }

    List<UUID> chat(UUID player, @Nullable Party expected) {
        PartyRoom room = room(player);
        if (room == null) return List.of();
        List<UUID> members = room.players();
        // Never send a message composed on an older screen to a new room or new recipients.
        if (expected != null
                && (!expected.id().equals(room.id()) || !expected.players().equals(members)))
            return List.of();
        return members.contains(player) ? members : List.of();
    }

    Outcome change(PartyChange op, long ttl) {
        return change(op, ttl, null);
    }

    Outcome change(PartyChange op, long ttl, @Nullable PartySelection selection) {
        for (int i = 0; i < 12; i++) {
            var raw = read(op.actor(), op.target());
            var before = PartyRoom.unique(parse(raw.getFirst()), parse(raw.getLast()));
            long now = System.currentTimeMillis();
            if (selection != null && !selection.matches(op.actor(), before, now))
                return Outcome.error("retry");
            var plan = op.plan(before, server, now, ttl);
            if (plan.result() != Result.OK) return new Outcome(plan.result(), null, null);
            Map<UUID, String> rooms = new HashMap<>();
            Map<UUID, String> release = new HashMap<>();
            Map<UUID, String> claim = new HashMap<>();
            for (var gone : plan.delta().removed()) rooms.put(gone.id(), "");
            for (var room : plan.delta().rooms()) {
                rooms.put(room.id(), Json.GSON.toJson(room));
                for (var id : room.indexed()) claim.put(id, room.id().toString());
            }
            List<UUID> previous = List.of();
            for (var room : before) {
                if (room.players().contains(op.actor())) {
                    var list = new ArrayList<>(room.players());
                    list.remove(room.party().leader());
                    list.addFirst(room.party().leader());
                    previous = List.copyOf(list);
                }
                if (rooms.containsKey(room.id()))
                    for (var id : room.indexed()) release.put(id, room.id().toString());
            }
            Map<UUID, UUID> withdrawn = new HashMap<>();
            for (var room : before) {
                if (!rooms.containsKey(room.id())) continue;
                room.offers()
                        .forEach(
                                (guest, offer) -> {
                                    if (offer.expiresAt() > now
                                            && !claim.containsKey(guest)
                                            && op.kind() != PartyChange.Kind.DECLINE
                                            && op.kind() != PartyChange.Kind.CANCEL)
                                        withdrawn.put(guest, offer.from());
                                });
            }
            var commit = new Commit(op, plan.delta(), previous, Map.copyOf(withdrawn));
            var write =
                    new Write(
                            server,
                            op.kind() == PartyChange.Kind.DROP,
                            op.onlineTarget(),
                            plan.protectedPlayers(),
                            plan.validUntil(),
                            op.kind() == PartyChange.Kind.INVITE ? op.token() : "",
                            release,
                            claim,
                            rooms);
            var envelope =
                    new Envelope<>(Commit.class.getSimpleName(), server, Instant.now(), commit);
            Long code =
                    redis.eval(
                            COMMIT,
                            ScriptOutputType.INTEGER,
                            KEYS,
                            op.actor().toString(),
                            op.target().toString(),
                            raw.getFirst(),
                            raw.getLast(),
                            Json.GSON.toJson(write),
                            Json.GSON.toJson(envelope));
            if (code == null) throw new IllegalStateException("Missing party transaction reply");
            switch (code.intValue()) {
                case 0 -> {
                    continue;
                }
                case 1 -> {
                    return new Outcome(Result.OK, commit, null);
                }
                case 2 -> {
                    return Outcome.error("moving");
                }
                case 3 -> {
                    return Outcome.error("not_found");
                }
                case 4 -> {
                    return new Outcome(Result.BUSY, null, null);
                }
                case 6 -> {
                    return Outcome.error("stale_request");
                }
                case 5 -> {
                    return new Outcome(Result.NO_INVITE, null, null);
                }
                default -> throw new IllegalStateException("Unexpected party transaction reply");
            }
        }
        return Outcome.error("retry");
    }

    List<PartyRoom> load() {
        return load(id -> {});
    }

    List<PartyRoom> load(java.util.function.Consumer<String> badRoom) {
        long now = System.currentTimeMillis();
        List<PartyRoom> rooms = new ArrayList<>();
        var entries = new ArrayList<>(redis.hgetall(ROOMS).entrySet());
        for (int offset = 0; offset < entries.size(); offset += 64) {
            List<String> args = new ArrayList<>();
            args.add(Long.toString(now));
            args.add(Long.toString(now - STALE));
            Map<String, PartyRoom> batch = new HashMap<>();
            for (var entry : entries.subList(offset, Math.min(offset + 64, entries.size()))) {
                PartyRoom room;
                try {
                    room = parse(entry.getValue());
                    if (room == null || !room.validSnapshot(entry.getKey())) {
                        badRoom.accept(entry.getKey());
                        continue;
                    }
                } catch (RuntimeException malformed) {
                    // Never rewrite an unreadable legacy entry or block unrelated parties at login.
                    badRoom.accept(entry.getKey());
                    continue;
                }
                batch.put(entry.getKey(), room);
                args.add(entry.getKey());
                args.add(entry.getValue());
            }
            List<String> kept =
                    Objects.requireNonNull(
                            redis.eval(
                                    RESTORE,
                                    ScriptOutputType.MULTI,
                                    KEYS,
                                    args.toArray(String[]::new)));
            for (String id : kept) rooms.add(Objects.requireNonNull(batch.get(id)));
        }
        return List.copyOf(rooms);
    }
}
