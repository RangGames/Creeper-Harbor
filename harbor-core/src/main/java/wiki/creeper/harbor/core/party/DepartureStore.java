package wiki.creeper.harbor.core.party;

import io.lettuce.core.ScriptOutputType;
import io.lettuce.core.api.sync.RedisCommands;
import java.time.Instant;
import java.util.*;
import wiki.creeper.harbor.common.redis.Channel;
import wiki.creeper.harbor.common.redis.Envelope;
import wiki.creeper.harbor.common.session.SessionLocks;
import wiki.creeper.harbor.common.util.Json;
import wiki.creeper.harbor.core.api.PartyService;

/**
 * The existing departure board, shared across backends. A player may own one post OR application.
 */
final class DepartureStore {
    static final String BOARD = "harbor:party:departures";
    static final Channel<Update> CHANGES = new Channel<>("harbor:departures", Update.class);
    static final List<String> GOALS = List.of("낚시", "갯벌", "그놈", "해상 보스", "왕궁", "레이드");
    // Recruitment expiry, cleanup grace and request cooldown (proposed values).
    static final long LIFETIME = 600000;
    private static final String[] KEYS = {
        BOARD,
        PartyStore.ROOMS,
        PartyStore.INDEX,
        SessionLocks.KEY_PREFIX,
        PartyStore.BUSY,
        CHANGES.name(),
        "harbor:party:apply:"
    };
    private final RedisCommands<String, String> redis;
    private final String server;

    enum Kind {
        POST,
        APPLY,
        CANCEL,
        DECLINE
    }

    record Entry(
            UUID owner, String name, UUID leader, String goal, UUID post, UUID token, long expiry) {
        boolean posting() {
            return owner.equals(leader);
        }

        static Entry post(UUID owner, String name, String goal, long now) {
            if (!GOALS.contains(goal)) throw new IllegalArgumentException(goal);
            UUID id = UUID.randomUUID();
            return new Entry(owner, name, owner, goal, id, id, now + LIFETIME);
        }

        Entry apply(UUID player, String nickname) {
            return new Entry(player, nickname, leader, goal, post, UUID.randomUUID(), expiry);
        }
    }

    record Update(Kind kind, Entry entry) {}

    DepartureStore(RedisCommands<String, String> redis, String server) {
        this.redis = redis;
        this.server = server;
    }

    // Recheck real sessions, roster and expiration in the same script as the operation.
    // A transfer keeps a session key, whereas a full disconnect removes the posting.
    private static final String CHECK =
            """
        local t=redis.call('TIME')
        local now=t[1]*1000+math.floor(t[2]/1000)
        local function eligible(player,host)
          if not redis.call('GET',KEYS[4]..player) or redis.call('EXISTS',KEYS[5]..player)==1 then return false end
          local id=redis.call('HGET',KEYS[3],player)
          if not id then return true end
          local raw=redis.call('HGET',KEYS[2],id)
          if not raw then return true end
          local success,room=pcall(cjson.decode,raw)
          if not success or type(room)~='table' or type(room.party)~='table' or
            type(room.party.members)~='table' then return false end
          local group=room.party
          for _,m in ipairs(group.members) do
            if m.player==player then
              return host and group.leader==player and #group.members<tonumber(ARGV[1])
            end
          end
          return true
        end
        local function row(player)
          local value=redis.call('HGET',KEYS[1],player)
          if value then return cjson.decode(value) end
        end
        local function current(e)
          if not e or now>=e.expiry then return false end
          local host=e.owner==e.leader
          if not eligible(e.owner,host) then return false end
          if host then return true end
          local post=row(e.leader)
          return post and post.token==e.post and post.owner==post.leader and eligible(e.leader,true)
        end
        """;
    private static final String LIST =
            CHECK
                    + """
        local entries=redis.call('HGETALL',KEYS[1])
        local result={}
        for i=1,#entries,2 do
          if current(cjson.decode(entries[i+1])) then table.insert(result,entries[i+1])
          else redis.call('HDEL',KEYS[1],entries[i]) end
        end
        return result
        """;
    private static final String WRITE =
            CHECK
                    + """
        local e=cjson.decode(ARGV[2])
        local op=ARGV[3]
        local actor=ARGV[4]
        if redis.call('GET',KEYS[4]..actor)~='owned:'..ARGV[5] then return 'moving' end
        if op=='POST' then
          local prior=row(actor)
          if current(prior) and prior.owner~=prior.leader then return 'pending' end
          if actor~=e.owner or e.owner~=e.leader or not current(e) then return 'host' end
        elseif op=='APPLY' then
          if actor~=e.owner or actor==e.leader or not eligible(actor,false) then return 'guest' end
          if not current(e) then return 'stale' end
          if current(row(actor)) then return 'pending' end
          if not redis.call('SET',KEYS[7]..actor,'1','NX','EX',10) then return 'cooldown' end
        else
          local old=row(e.owner)
          if not old or old.token~=e.token then return 'stale' end
          if op=='CANCEL' then
            if actor~=e.owner then return 'stale' end
          elseif op~='DECLINE' or actor~=e.leader or actor==e.owner or not current(e) then return 'stale' end
          redis.call('HDEL',KEYS[1],e.owner)
          redis.call('PUBLISH',KEYS[6],ARGV[6])
          return 'ok'
        end
        redis.call('HSET',KEYS[1],actor,ARGV[2])
        redis.call('EXPIRE',KEYS[1],620)
        redis.call('PUBLISH',KEYS[6],ARGV[6])
        return 'ok'
        """;

    // Embedded in the party transaction. If an application is withdrawn while the leader is
    // checking contact permissions, it cannot be converted into an invitation.
    static final String APPROVE =
            """
        if op.application~='' then
          local raw=redis.call('HGET',KEYS[6],ARGV[2])
          local host=redis.call('HGET',KEYS[6],ARGV[1])
          if not raw or not host then return 6 end
          local request=cjson.decode(raw)
          local post=cjson.decode(host)
          local t=redis.call('TIME')
          if request.token~=op.application or request.leader~=ARGV[1] or post.token~=request.post or
             post.expiry<=t[1]*1000+math.floor(t[2]/1000) then return 6 end
          redis.call('HDEL',KEYS[6],ARGV[2])
        end
        """;

    String change(UUID actor, Kind action, Entry entry) {
        var envelope =
                new Envelope<>(
                        Update.class.getSimpleName(),
                        server,
                        Instant.now(),
                        new Update(action, entry));
        return Objects.requireNonNull(
                redis.eval(
                        WRITE,
                        ScriptOutputType.VALUE,
                        KEYS,
                        Integer.toString(PartyService.MAX_MEMBERS),
                        Json.GSON.toJson(entry),
                        action.name(),
                        actor.toString(),
                        server,
                        Json.GSON.toJson(envelope)));
    }

    boolean hosting(UUID player) {
        String raw = redis.hget(BOARD, player.toString());
        return raw != null
                && Objects.requireNonNull(Json.GSON.fromJson(raw, Entry.class)).posting();
    }

    List<Entry> list() {
        List<String> raw =
                Objects.requireNonNull(
                        redis.eval(
                                LIST,
                                ScriptOutputType.MULTI,
                                KEYS,
                                Integer.toString(PartyService.MAX_MEMBERS)));
        return raw.stream()
                .map(s -> Objects.requireNonNull(Json.GSON.fromJson(s, Entry.class)))
                .sorted(
                        Comparator.comparingLong(Entry::expiry)
                                .thenComparing(Entry::name, String.CASE_INSENSITIVE_ORDER))
                .toList();
    }
}
