package wiki.creeper.harbor.social.friend;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import net.kyori.adventure.text.event.ClickCallback;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;

/**
 * Friend actions and the friend sets of players online on this server (main thread). Every change
 * is published on the bus so the other server reloads its side.
 */
public final class FriendService {

    private final Social social;
    private final FriendStore store;
    private final Map<UUID, Set<UUID>> online = new HashMap<>();

    /** Shift+right-click of one player on another: who clicked whom, when (handshake). */
    private final Map<UUID, Handshake> shakes = new HashMap<>();

    private record Handshake(UUID target, long at) {}

    public FriendService(Social social, FriendStore store) {
        this.social = social;
        this.store = store;
    }

    @FunctionalInterface
    public interface BlockChange {
        void accept(UUID owner, UUID target, boolean blocked);
    }

    private BlockChange onBlock = (a, b, v) -> {};

    public void onBlockChange(BlockChange listener) {
        onBlock = listener;
    }

    public FriendStore store() {
        return store;
    }

    // ------------------------------------------------------------------ cache

    public void load(Player player) {
        UUID id = player.getUniqueId();
        social.then(
                player,
                store.friendIds(id),
                ids -> {
                    online.put(id, new HashSet<>(ids));
                    if (!ids.isEmpty())
                        wiki.creeper.harbor.social.QuestActivities.signal(
                                social.api(), player, "activity/friend");
                });
    }

    public void unload(UUID player) {
        online.remove(player);
        shakes.remove(player);
    }

    /** Friends of an online player (empty while loading). */
    public Set<UUID> friendsOf(UUID player) {
        return online.getOrDefault(player, Set.of());
    }

    public boolean areFriends(UUID a, UUID b) {
        return friendsOf(a).contains(b);
    }

    private void reload(UUID player) {
        Player p = Bukkit.getPlayer(player);
        if (p != null) {
            load(p);
        }
    }

    // ------------------------------------------------------------------ bus

    public void onChanged(SocialBus.FriendChanged event) {
        reload(UUID.fromString(event.a()));
        reload(UUID.fromString(event.b()));
    }

    public void onOnline(SocialBus.Online event) {
        // A friend coming online shows as a "[친구]" join notice in the status HUD (StatusHud)
        // instead of a chat line
    }

    public void onRequest(SocialBus.RequestArrived event) {
        Player target = Bukkit.getPlayer(UUID.fromString(event.target()));
        if (target == null) {
            return;
        }
        String name = event.senderName();
        // The buttons run code on this server (click callbacks), not a typed command: a
        // run_command click with the name inside a MiniMessage argument stayed "<name>" and the
        // client asked to confirm every click
        social.send(
                target,
                "social.friend.request_arrived",
                Social.name(name),
                button("accept", () -> social.resolve(target, name, ref -> accept(target, ref))),
                button("deny", () -> social.resolve(target, name, ref -> deny(target, ref))));
    }

    /** A {@code <key>..</key>} tag that runs {@code action} once when its holder clicks it. */
    private TagResolver button(String key, Runnable action) {
        return Placeholder.styling(
                key,
                ClickEvent.callback(
                        audience -> {
                            if (audience instanceof Player) {
                                social.main()
                                        .execute(action); // callbacks may run off the main thread
                            }
                        },
                        ClickCallback.Options.builder().uses(1).build()));
    }

    private void changed(UUID a, UUID b, boolean added) {
        social.api()
                .bus()
                .publish(SocialBus.FRIEND, new SocialBus.FriendChanged(a + "", b + "", added));
    }

    // ------------------------------------------------------------------ actions

    public void request(Player player, PlayerRef target) {
        int max = social.balance().friendMax();
        social.then(
                player,
                store.request(player.getUniqueId(), target.uuid(), max),
                result -> {
                    switch (result) {
                        case SENT -> {
                            social.send(player, "social.friend.sent", Social.name(target.name()));
                            social.api()
                                    .bus()
                                    .publish(
                                            SocialBus.REQUEST,
                                            new SocialBus.RequestArrived(
                                                    target.uuid() + "", player.getName()));
                        }
                        case BECAME_FRIENDS ->
                                becameFriends(player.getUniqueId(), player.getName(), target);
                        case ALREADY_FRIENDS ->
                                social.send(
                                        player,
                                        "social.friend.already",
                                        Social.name(target.name()));
                        case ALREADY_SENT ->
                                social.send(
                                        player,
                                        "social.friend.already_sent",
                                        Social.name(target.name()));
                        case BLOCKED -> social.send(player, "social.friend.blocked");
                        case SELF_FULL ->
                                social.send(player, "social.friend.full", Social.text("max", max));
                        case TARGET_FULL ->
                                social.send(
                                        player,
                                        "social.friend.target_full",
                                        Social.name(target.name()));
                        case SELF -> social.send(player, "social.friend.self");
                    }
                });
    }

    private void becameFriends(UUID self, String selfName, PlayerRef other) {
        social.sendIfOnline(self, "social.friend.added", Social.name(other.name()));
        changed(self, other.uuid(), true);
        // The other side may be on another server: whichever server has them tells them
        social.api()
                .bus()
                .publish(
                        SocialBus.CHEERED,
                        new SocialBus.Cheered(other.uuid() + "", selfName, "friend", ""));
    }

    public void accept(Player player, PlayerRef sender) {
        int max = social.balance().friendMax();
        social.then(
                player,
                store.accept(player.getUniqueId(), sender.uuid(), max),
                result -> {
                    switch (result) {
                        case OK -> becameFriends(player.getUniqueId(), player.getName(), sender);
                        case NO_REQUEST ->
                                social.send(
                                        player,
                                        "social.friend.no_request",
                                        Social.name(sender.name()));
                        case SELF_FULL ->
                                social.send(player, "social.friend.full", Social.text("max", max));
                        case TARGET_FULL ->
                                social.send(
                                        player,
                                        "social.friend.target_full",
                                        Social.name(sender.name()));
                    }
                });
    }

    public void deny(Player player, PlayerRef sender) {
        social.then(
                player,
                store.deny(player.getUniqueId(), sender.uuid()),
                ok ->
                        social.send(
                                player,
                                ok ? "social.friend.denied" : "social.friend.no_request",
                                Social.name(sender.name())));
    }

    public void remove(Player player, PlayerRef other) {
        social.then(
                player,
                store.remove(player.getUniqueId(), other.uuid()),
                ok -> {
                    social.send(
                            player,
                            ok ? "social.friend.removed" : "social.friend.not_friend",
                            Social.name(other.name()));
                    if (ok) {
                        changed(player.getUniqueId(), other.uuid(), false);
                    }
                });
    }

    public void block(Player player, PlayerRef other) {
        if (other.uuid().equals(player.getUniqueId())) {
            social.send(player, "social.friend.self");
            return;
        }
        social.then(
                player,
                store.block(player.getUniqueId(), other.uuid()),
                wereFriends -> {
                    onBlock.accept(player.getUniqueId(), other.uuid(), true);
                    social.send(player, "social.friend.block_done", Social.name(other.name()));
                    if (wereFriends) {
                        changed(player.getUniqueId(), other.uuid(), false);
                    }
                });
    }

    public void unblock(Player player, PlayerRef other) {
        social.then(
                player,
                store.unblock(player.getUniqueId(), other.uuid()),
                ok -> {
                    onBlock.accept(player.getUniqueId(), other.uuid(), false);
                    social.send(
                            player,
                            ok ? "social.friend.unblock_done" : "social.friend.not_blocked",
                            Social.name(other.name()));
                });
    }

    public void showCode(Player player) {
        social.then(
                player,
                store.code(player.getUniqueId()),
                code -> social.send(player, "social.friend.code", Social.text("code", code)));
    }

    public void byCode(Player player, String code) {
        social.then(
                player,
                store.byCode(code),
                found -> {
                    if (found.isEmpty()) {
                        social.send(
                                player, "social.friend.code_unknown", Social.text("code", code));
                    } else {
                        request(player, found.get());
                    }
                });
    }

    /**
     * Shift+right-click on another player. If that player did the same to this one a moment ago,
     * they shake hands and become friends.
     *
     * @return true if this click completed a handshake (the caller then opens nothing else)
     */
    public boolean shake(Player player, Player target) {
        long now = System.currentTimeMillis();
        long window = social.balance().handshakeSeconds() * 1000L;
        Handshake theirs = shakes.get(target.getUniqueId());
        if (theirs != null
                && theirs.target().equals(player.getUniqueId())
                && now - theirs.at() <= window
                && !areFriends(player.getUniqueId(), target.getUniqueId())) {
            shakes.remove(target.getUniqueId());
            shakes.remove(player.getUniqueId());
            int max = social.balance().friendMax();
            social.then(
                    player,
                    store.handshake(player.getUniqueId(), target.getUniqueId(), max),
                    result -> {
                        switch (result) {
                            case BECAME_FRIENDS -> {
                                org.bukkit.Location mid =
                                        java.util.Objects.requireNonNull(target.getLocation());
                                mid.add(java.util.Objects.requireNonNull(player.getLocation()))
                                        .multiply(0.5)
                                        .add(0, 1.8, 0);
                                player.getWorld()
                                        .spawnParticle(Particle.HEART, mid, 6, 0.4, 0.3, 0.4);
                                player.getWorld()
                                        .playSound(mid, Sound.ENTITY_PLAYER_LEVELUP, 0.8f, 1.4f);
                                social.send(
                                        player,
                                        "social.friend.handshake",
                                        Social.name(target.getName()));
                                social.send(
                                        target,
                                        "social.friend.handshake",
                                        Social.name(player.getName()));
                                changed(player.getUniqueId(), target.getUniqueId(), true);
                            }
                            case BLOCKED -> social.send(player, "social.friend.blocked");
                            case SELF_FULL ->
                                    social.send(
                                            player, "social.friend.full", Social.text("max", max));
                            case TARGET_FULL ->
                                    social.send(
                                            player,
                                            "social.friend.target_full",
                                            Social.name(target.getName()));
                            default -> {}
                        }
                    });
            return true;
        }
        shakes.put(player.getUniqueId(), new Handshake(target.getUniqueId(), now));
        return false;
    }
}
