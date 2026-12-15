package wiki.creeper.harbor.social;

import java.util.List;
import wiki.creeper.harbor.common.redis.Channel;

/**
 * Messages between servers on the Redis channel {@code harbor:social} (proposed). Every server acts
 * on the players it has online; UUIDs are strings so the JSON stays plain.
 */
public final class SocialBus {

    public static final String CHANNEL = "harbor:social";

    /** A player came onto the network (not a server move): tell their friends. */
    public record Online(String uuid, String name) {}

    /** A friendship was made or ended; both sides reload their friend sets. */
    public record FriendChanged(String a, String b, boolean added) {}

    /** A friend request arrived for {@code target}. */
    public record RequestArrived(String target, String senderName) {}

    /** Someone gave {@code target} a heart, a praise card or became their fan. */
    public record Cheered(String target, String giverName, String kind, String detail) {}

    /** A Sora Talk message was posted to a room. */
    public record Posted(
            long room,
            long id,
            String sender,
            String senderName,
            String kind,
            String body,
            List<String> members) {}

    /** A member read a room up to a message (read receipts of the others' screens). */
    public record Read(long room, String reader, long upTo, List<String> members) {}

    /**
     * A player's presence status changed on the server they are on (proposed): a Presence status
     * key, or "" when they left that server (maybe for another one).
     */
    public record Status(String uuid, String status) {}

    /**
     * A room's members, owner, roles or title changed: members who have it on or open reload it
     * (head count, read receipts, rights). {@code kicked} = someone sent away from it ("" if none).
     */
    public record RoomChanged(long room, List<String> members, String kicked) {}

    /** A bottle letter was thrown into the sea. */
    public record Bottle(long id, String sender) {}

    /** Someone bragged about today's fortune: every server tells its chat. */
    public record FortuneBrag(String name, String text) {}

    public static final Channel<Online> ONLINE = new Channel<>(CHANNEL, Online.class);
    public static final Channel<FriendChanged> FRIEND = new Channel<>(CHANNEL, FriendChanged.class);
    public static final Channel<RequestArrived> REQUEST =
            new Channel<>(CHANNEL, RequestArrived.class);
    public static final Channel<Cheered> CHEERED = new Channel<>(CHANNEL, Cheered.class);
    public static final Channel<Posted> POSTED = new Channel<>(CHANNEL, Posted.class);
    public static final Channel<Read> READ = new Channel<>(CHANNEL, Read.class);
    public static final Channel<Status> STATUS = new Channel<>(CHANNEL, Status.class);
    public static final Channel<RoomChanged> ROOM = new Channel<>(CHANNEL, RoomChanged.class);
    public static final Channel<Bottle> BOTTLE = new Channel<>(CHANNEL, Bottle.class);
    public static final Channel<FortuneBrag> FORTUNE = new Channel<>(CHANNEL, FortuneBrag.class);

    private SocialBus() {}
}
