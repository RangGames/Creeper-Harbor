package wiki.creeper.harbor.social;

import io.papermc.paper.event.player.AsyncChatEvent;
import org.bukkit.entity.Player;
import org.bukkit.event.EventHandler;
import org.bukkit.event.EventPriority;
import org.bukkit.event.Listener;
import org.bukkit.event.player.PlayerInteractEntityEvent;
import org.bukkit.event.player.PlayerJoinEvent;
import org.bukkit.event.player.PlayerMoveEvent;
import org.bukkit.event.player.PlayerQuitEvent;
import org.bukkit.inventory.EquipmentSlot;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.task.Tasks;
import wiki.creeper.harbor.social.friend.FriendService;
import wiki.creeper.harbor.social.profile.ProfileFacts;
import wiki.creeper.harbor.social.profile.ProfileMenu;
import wiki.creeper.harbor.social.talk.BottleService;
import wiki.creeper.harbor.social.talk.TalkService;

/**
 * Join and quit (friend sets, presence, profile facts, unread messages, drifting bottles), activity
 * for the away status, and Shift+right-click on a player (their profile, or a handshake when both
 * do it).
 */
final class SocialListener implements Listener {

    /** Ticks after joining before a waiting bottle drifts in. */
    private static final long BOTTLE_DELAY = 20L * 60;

    private final Social social;
    private final Presence presence;
    private final FriendService friends;
    private final ProfileFacts facts;
    private final ProfileMenu profiles;
    private final TalkService talk;
    private final BottleService bottles;
    private final Tasks tasks;

    SocialListener(
            Social social,
            Presence presence,
            FriendService friends,
            ProfileFacts facts,
            ProfileMenu profiles,
            TalkService talk,
            BottleService bottles,
            Tasks tasks) {
        this.social = social;
        this.presence = presence;
        this.friends = friends;
        this.facts = facts;
        this.profiles = profiles;
        this.talk = talk;
        this.bottles = bottles;
        this.tasks = tasks;
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onJoin(PlayerJoinEvent event) {
        Player player = event.getPlayer();
        presence.active(player.getUniqueId());
        friends.load(player);
        talk.restore(player);
        SocialBalance bal = social.balance();
        // A missing presence entry means they just came onto the network (not a server move)
        social.then(
                player,
                presence.present(player.getUniqueId()),
                wasHere -> {
                    presence.refresh(
                            java.util.List.of(player), bal.presenceTtlSeconds(), bal.afkSeconds());
                    if (!wasHere) {
                        social.api()
                                .bus()
                                .publish(
                                        SocialBus.ONLINE,
                                        new SocialBus.Online(
                                                player.getUniqueId() + "", player.getName()));
                        talk.greet(player);
                    }
                });
        var _ =
                tasks.later(
                        40L,
                        () -> {
                            if (player.isOnline()) {
                                facts.save(player);
                            }
                        });
        var _ =
                tasks.later(
                        BOTTLE_DELAY,
                        () -> {
                            if (player.isOnline()) {
                                bottles.drift(player);
                            }
                        });
    }

    @EventHandler(priority = EventPriority.MONITOR)
    public void onQuit(PlayerQuitEvent event) {
        Player player = event.getPlayer();
        facts.save(player);
        presence.quit(player.getUniqueId());
        social.api()
                .bus()
                .publish(SocialBus.STATUS, new SocialBus.Status(player.getUniqueId() + "", ""));
        friends.unload(player.getUniqueId());
        talk.quit(player.getUniqueId());
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onMove(PlayerMoveEvent event) {
        if (event.hasChangedBlock() || event.hasChangedOrientation()) {
            presence.active(event.getPlayer().getUniqueId());
        }
    }

    @EventHandler(priority = EventPriority.MONITOR, ignoreCancelled = true)
    public void onChat(AsyncChatEvent event) {
        presence.active(event.getPlayer().getUniqueId());
    }

    @EventHandler(priority = EventPriority.HIGH, ignoreCancelled = true)
    public void onShiftClick(PlayerInteractEntityEvent event) {
        if (event.getHand() != EquipmentSlot.HAND
                || !(event.getRightClicked() instanceof Player target)
                || !event.getPlayer().isSneaking()
                || target.hasMetadata("NPC")) {
            return;
        }
        Player player = event.getPlayer();
        event.setCancelled(true);
        if (friends.shake(player, target)) {
            return;
        }
        profiles.open(player, new PlayerRef(target.getUniqueId(), target.getName()));
    }
}
