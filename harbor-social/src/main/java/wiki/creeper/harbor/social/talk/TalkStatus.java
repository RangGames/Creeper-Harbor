package wiki.creeper.harbor.social.talk;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Presence;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;

/**
 * Room headers of Sora Talk, and keeping the other member's status in a 1:1 room's header up to
 * date. Servers publish a player's status only when it changes ({@link SocialBus.Status}); a header
 * is rebuilt only for viewers on this server who have a 1:1 room with that player switched on or
 * open. A player leaving a server may be moving to another one, so "left" is checked once after the
 * presence entry of a real quit has expired. Main thread.
 */
final class TalkStatus {

    /** Seconds after "left" before checking presence: its quit TTL (10 s) and a margin. */
    private static final long LEFT_CHECK_SECONDS = 12;

    private static final String OFFLINE = "offline";

    private final Social social;
    private final Presence presence;
    private final TalkLive live;
    private final Map<UUID, TalkScreen> viewing;

    TalkStatus(Social social, Presence presence, TalkLive live, Map<UUID, TalkScreen> viewing) {
        this.social = social;
        this.presence = presence;
        this.live = live;
        this.viewing = viewing;
    }

    /** The other member of a 1:1 (or bottle) room, null for named rooms. */
    static TalkStore.@Nullable Member partner(TalkStore.Room room, UUID viewer) {
        List<TalkStore.Member> others = room.others(viewer);
        return !TalkStore.named(room.kind()) && others.size() == 1 ? others.getFirst() : null;
    }

    /** The header line: the other member and their status, or the room name and head count. */
    void headerThen(Player player, TalkStore.Room room, Consumer<Component> then) {
        TalkStore.Member other = partner(room, player.getUniqueId());
        if (other != null) {
            social.then(
                    player,
                    presence.lookup(other.uuid()),
                    where ->
                            then.accept(
                                    header(
                                            room,
                                            other,
                                            where.map(Presence.Where::status).orElse(OFFLINE))));
            return;
        }
        MessageService msg = social.api().messages();
        String name = room.name();
        then.accept(
                msg.get(
                        room.kind().equals(TalkStore.OPEN)
                                ? "social.talk.header_open"
                                : "social.talk.header_group",
                        Social.name(name == null ? "" : name),
                        Social.text("count", room.members().size())));
    }

    private Component header(TalkStore.Room room, TalkStore.Member other, String status) {
        MessageService msg = social.api().messages();
        return msg.get(
                room.kind().equals(TalkStore.BOTTLE)
                        ? "social.talk.header_bottle"
                        : "social.talk.header_dm",
                Social.name(other.name()),
                Placeholder.component("status", msg.get("social.talk.status." + status)));
    }

    /** A player's status changed on some server ("" = they left that server). */
    void onStatus(SocialBus.Status event) {
        UUID who = UUID.fromString(event.uuid());
        if (!watched(who)) {
            return;
        }
        if (!event.status().isEmpty()) {
            show(who, event.status());
            return;
        }
        var _ =
                CompletableFuture.runAsync(
                                () -> {},
                                CompletableFuture.delayedExecutor(
                                        LEFT_CHECK_SECONDS, TimeUnit.SECONDS))
                        .thenCompose(v -> presence.lookup(who))
                        .thenAcceptAsync(
                                where ->
                                        show(
                                                who,
                                                where.map(Presence.Where::status).orElse(OFFLINE)),
                                social.main());
    }

    /** Whether someone on this server has a 1:1 room with {@code who} switched on or open. */
    private boolean watched(UUID who) {
        if (!live.viewersWith(who).isEmpty()) {
            return true;
        }
        for (Map.Entry<UUID, TalkScreen> e : viewing.entrySet()) {
            TalkStore.Member other = partner(e.getValue().room(), e.getKey());
            if (other != null && other.uuid().equals(who)) {
                return true;
            }
        }
        return false;
    }

    private void show(UUID who, String status) {
        for (UUID viewer : live.viewersWith(who)) {
            Player p = Bukkit.getPlayer(viewer);
            TalkStore.Room room = live.room(viewer);
            if (p == null || room == null) {
                continue;
            }
            TalkStore.Member other = partner(room, viewer);
            if (other != null) {
                live.header(viewer, header(room, other, status));
                live.redraw(p);
            }
        }
        for (Map.Entry<UUID, TalkScreen> e : Map.copyOf(viewing).entrySet()) {
            TalkScreen screen = e.getValue();
            TalkStore.Member other = partner(screen.room(), e.getKey());
            Player p = Bukkit.getPlayer(e.getKey());
            if (p != null && other != null && other.uuid().equals(who) && screen.showing(p)) {
                screen.header(header(screen.room(), other, status));
                screen.redraw(p);
            }
        }
    }
}
