package wiki.creeper.harbor.social;

import wiki.creeper.harbor.common.content.type.Balance;

/**
 * Numbers of Harbor-Social from balance.yml {@code social.*} (all proposed values).
 *
 * @param friendMax friends per player
 * @param handshakeSeconds how long a Shift+right-click waits for the other player's
 * @param presenceTtlSeconds how long a presence entry lives without a refresh
 * @param afkSeconds idle time before the status turns to "away"
 * @param heartMinPlayMinutes play time before a player may give hearts and praise
 * @param talkMax characters per Sora Talk message
 * @param groupMax members of a group room
 * @param openMax members of an open chat room
 * @param openOwnMax open chat rooms one player may own
 * @param bottleMax characters per bottle letter
 * @param bottleMinPlayMinutes play time before a player may throw a bottle
 * @param introMax characters of the one-line introduction
 * @param guestbookMax characters of a guestbook line
 * @param noticeSeconds how long a join notice stays in the status HUD
 */
public record SocialBalance(
        int friendMax,
        int handshakeSeconds,
        int presenceTtlSeconds,
        int afkSeconds,
        int heartMinPlayMinutes,
        int talkMax,
        int groupMax,
        int openMax,
        int openOwnMax,
        int bottleMax,
        int bottleMinPlayMinutes,
        int introMax,
        int guestbookMax,
        int noticeSeconds) {

    public static SocialBalance of(Balance b) {
        return new SocialBalance(
                b.integer("social.friend.max", 50),
                b.integer("social.friend.handshake_seconds", 6),
                b.integer("social.presence.ttl_seconds", 75),
                b.integer("social.presence.afk_seconds", 300),
                b.integer("social.popularity.min_play_minutes", 180),
                b.integer("social.talk.max_length", 120),
                b.integer("social.talk.group_max", 8),
                b.integer("social.talk.open_max", 50),
                b.integer("social.talk.open_own_max", 2),
                b.integer("social.bottle.max_length", 200),
                b.integer("social.bottle.min_play_minutes", 60),
                b.integer("social.profile.intro_max", 40),
                b.integer("social.profile.guestbook_max", 40),
                b.integer("social.hud.notice_seconds", 6));
    }
}
