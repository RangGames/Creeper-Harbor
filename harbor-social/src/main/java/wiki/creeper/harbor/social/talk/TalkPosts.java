package wiki.creeper.harbor.social.talk;

import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import wiki.creeper.harbor.common.chat.ChatChannel;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.PlayerLogService;

/** Take the final audience snapshot and write the message, read marker and audit row atomically. */
final class TalkPosts {
    private TalkPosts() {}

    record Post(TalkStore.Msg message, List<UUID> members) {}

    static ChatChannel channel(String kind) throws SQLException {
        return switch (kind) {
            case TalkStore.DM -> ChatChannel.DM;
            case TalkStore.GROUP -> ChatChannel.GROUP;
            case TalkStore.OPEN -> ChatChannel.OPEN;
            case TalkStore.BOTTLE -> ChatChannel.BOTTLE;
            default -> throw new SQLException("Unknown chat room type");
        };
    }

    static Post send(Connection c, PlayerLogService audit, long room, PlayerRef player, String body)
            throws SQLException {
        var members = new ArrayList<UUID>();
        String kind = "";
        try (var statement =
                c.prepareStatement(
                        "SELECT r.kind, m.uuid FROM social_room r JOIN social_room_member m ON m.room=r.id"
                                + " WHERE r.id=? ORDER BY m.uuid FOR UPDATE")) {
            statement.setLong(1, room);
            try (var rs = statement.executeQuery()) {
                while (rs.next()) {
                    kind = rs.getString(1);
                    members.add(rs.getObject(2, UUID.class));
                }
            }
        }
        if (!members.contains(player.uuid())) throw new SQLException("Chat membership changed");
        var channel = channel(kind);
        String target = "";
        if (channel == ChatChannel.DM || channel == ChatChannel.BOTTLE) {
            if (members.size() != 2) throw new SQLException("Invalid direct chat");
            UUID peer =
                    members.getFirst().equals(player.uuid())
                            ? members.getLast()
                            : members.getFirst();
            try (var check =
                    c.prepareStatement(
                            "SELECT 1 FROM social_block WHERE (owner=? AND target=?) OR (owner=? AND target=?) FOR UPDATE")) {
                check.setObject(1, player.uuid());
                check.setObject(2, peer);
                check.setObject(3, peer);
                check.setObject(4, player.uuid());
                try (var rs = check.executeQuery()) {
                    if (rs.next()) throw new SQLException("Chat blocked");
                }
            }
            target = " to=" + peer;
        }
        var msg = TalkStore.insert(c, room, player, TalkStore.TEXT, body);
        audit.chatInTx(
                c, player.uuid(), channel, "room=" + room + " message=" + msg.id() + target, body);
        return new Post(msg, List.copyOf(members));
    }
}
