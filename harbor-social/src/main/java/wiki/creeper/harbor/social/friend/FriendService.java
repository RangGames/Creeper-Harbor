package wiki.creeper.harbor.social.friend;

import java.time.Instant;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.event.ClickEvent;
import org.bukkit.Bukkit;
import org.bukkit.Particle;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.jspecify.annotations.Nullable;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;
import wiki.creeper.harbor.social.SocialPrompt;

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
        // A notification only opens a fresh inbox. Never act on a name from an old server.
        target.sendMessage(
                social.api()
                        .messages()
                        .get("social_menu.request_notice", Social.name(event.senderName()))
                        .clickEvent(ClickEvent.runCommand("/친구 받은신청")));
    }

    private void changed(UUID a, UUID b, boolean added) {
        social.api()
                .bus()
                .publish(SocialBus.FRIEND, new SocialBus.FriendChanged(a + "", b + "", added));
    }

    // ------------------------------------------------------------------ actions

    public void confirm(Player player, PlayerRef target, boolean block, Runnable back) {
        var msg = social.api().messages();
        new SocialPrompt(social, player)
                .confirm(
                        msg.get(block ? "social.profile.block_title" : "social.friend.add_title"),
                        List.of(
                                msg.get(
                                        block
                                                ? "social_menu.block_confirm"
                                                : "social_menu.add_confirm",
                                        Social.name(target.name()))),
                        msg.get(block ? "social.profile.btn_block" : "social.profile.btn_friend"),
                        () -> {
                            if (block) block(player, target);
                            else request(player, target);
                        },
                        back);
    }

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
                        case BECAME_FRIENDS -> {
                            becameFriends(player.getUniqueId(), player.getName(), target);
                            social.send(player, "social.friend.added", Social.name(target.name()));
                        }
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
        changed(self, other.uuid(), true);
        // The other side may be on another server: whichever server has them tells them
        social.api()
                .bus()
                .publish(
                        SocialBus.CHEERED,
                        new SocialBus.Cheered(other.uuid() + "", selfName, "friend", ""));
    }

    public void accept(Player player, PlayerRef sender) {
        accept(player, sender, null, player::sendMessage);
    }

    void accept(
            Player player,
            PlayerRef sender,
            @Nullable Instant expected,
            Consumer<Component> feedback) {
        int max = social.balance().friendMax();
        social.then(
                player,
                store.accept(player.getUniqueId(), sender.uuid(), max, expected),
                result -> {
                    var msg = social.api().messages();
                    var name = Social.name(sender.name());
                    feedback.accept(
                            switch (result) {
                                case OK -> {
                                    becameFriends(player.getUniqueId(), player.getName(), sender);
                                    yield msg.get("social.friend.added", name);
                                }
                                case NO_REQUEST ->
                                        msg.get(
                                                expected == null
                                                        ? "social.friend.no_request"
                                                        : "social_menu.changed",
                                                name);
                                case SELF_FULL ->
                                        msg.get("social.friend.full", Social.text("max", max));
                                case TARGET_FULL -> msg.get("social.friend.target_full", name);
                            });
                });
    }

    public void deny(Player player, PlayerRef sender) {
        deny(player, sender, null, player::sendMessage);
    }

    void deny(
            Player player,
            PlayerRef sender,
            @Nullable Instant expected,
            Consumer<Component> feedback) {
        social.then(
                player,
                store.deny(player.getUniqueId(), sender.uuid(), expected),
                ok ->
                        feedback.accept(
                                social.api()
                                        .messages()
                                        .get(
                                                ok
                                                        ? "social.friend.denied"
                                                        : expected == null
                                                                ? "social.friend.no_request"
                                                                : "social_menu.changed",
                                                Social.name(sender.name()))));
    }

    public void remove(Player player, PlayerRef other) {
        remove(player, other, null, player::sendMessage);
    }

    void remove(
            Player player,
            PlayerRef other,
            @Nullable Instant expected,
            Consumer<Component> feedback) {
        social.then(
                player,
                store.remove(player.getUniqueId(), other.uuid(), expected),
                ok -> {
                    if (ok) changed(player.getUniqueId(), other.uuid(), false);
                    feedback.accept(
                            social.api()
                                    .messages()
                                    .get(
                                            ok
                                                    ? "social.friend.removed"
                                                    : expected == null
                                                            ? "social.friend.not_friend"
                                                            : "social_menu.changed",
                                            Social.name(other.name())));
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
        unblock(player, other, null, player::sendMessage);
    }

    void unblock(
            Player player,
            PlayerRef other,
            @Nullable Instant expected,
            Consumer<Component> feedback) {
        social.then(
                player,
                store.unblock(player.getUniqueId(), other.uuid(), expected),
                ok -> {
                    if (ok) onBlock.accept(player.getUniqueId(), other.uuid(), false);
                    feedback.accept(
                            social.api()
                                    .messages()
                                    .get(
                                            ok
                                                    ? "social.friend.unblock_done"
                                                    : expected == null
                                                            ? "social.friend.not_blocked"
                                                            : "social_menu.changed",
                                            Social.name(other.name())));
                });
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
