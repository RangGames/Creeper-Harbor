package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;
import wiki.creeper.harbor.social.profile.ProfileMenu;

/**
 * Bottle letters (/병편지): a player throws one letter a day to the sea; it drifts to a random
 * stranger (someone online who is not a friend and not blocked; one a day each). The finder reads
 * it and answers, which opens a bottle room for the two, or drops it. A bottle nobody could take
 * waits in the sea for the next player who comes online. Main thread.
 */
public final class BottleService {

    private final Social social;
    private final BottleStore store;
    private final TalkService talk;

    public BottleService(Social social, BottleStore store, TalkService talk) {
        this.social = social;
        this.store = store;
        this.talk = talk;
    }

    /** /병편지: the held bottle if there is one, else writing a new one. */
    public void open(Player player) {
        social.then(
                player,
                store.held(player.getUniqueId()),
                held -> {
                    if (held.isPresent()) {
                        read(player, held.get());
                    } else {
                        write(player);
                    }
                });
    }

    private void write(Player player) {
        MessageService msg = social.api().messages();
        int max = social.balance().bottleMax();
        long minPlay = social.balance().bottleMinPlayMinutes() * 60L;
        social.then(
                player,
                store.playSeconds(player.getUniqueId()),
                played -> {
                    if (played < minPlay) {
                        social.send(
                                player,
                                "social.bottle.too_new",
                                Social.text("minutes", social.balance().bottleMinPlayMinutes()));
                        return;
                    }
                    social.api()
                            .dialogs()
                            .input(
                                    player,
                                    msg.get("social.bottle.write_title"),
                                    List.of(msg.get("social.bottle.write_body")),
                                    msg.get("social.bottle.write_label"),
                                    "",
                                    max,
                                    true,
                                    msg.get("social.bottle.throw"),
                                    msg.get("social.cancel"),
                                    text -> throwBottle(player, text, max));
                });
    }

    private void throwBottle(Player player, String text, int max) {
        String body = text.strip();
        if (body.isEmpty()) {
            return;
        }
        if (body.length() > max) {
            body = body.substring(0, max);
        }
        social.then(
                player,
                store.throwBottle(player.getUniqueId(), body, social.api().time().gameDay()),
                id -> {
                    if (id == 0) {
                        social.send(player, "social.bottle.already_today");
                        return;
                    }
                    social.send(player, "social.bottle.thrown");
                    player.playSound(player, Sound.ITEM_BOTTLE_EMPTY, 0.8f, 0.8f);
                    social.api()
                            .bus()
                            .publish(
                                    SocialBus.BOTTLE,
                                    new SocialBus.Bottle(id, player.getUniqueId() + ""));
                });
    }

    private void read(Player player, BottleStore.Bottle bottle) {
        MessageService msg = social.api().messages();
        List<Component> body = new ArrayList<>();
        body.add(msg.get("social.bottle.read_intro"));
        body.add(Component.text(bottle.body()));
        social.api()
                .dialogs()
                .choose(
                        player,
                        msg.get("social.bottle.read_title"),
                        body,
                        List.of(
                                new Dialogs.Choice(
                                        msg.get("social.bottle.answer"),
                                        msg.get("social.bottle.answer_tip")),
                                new Dialogs.Choice(
                                        msg.get("social.bottle.drop"),
                                        msg.get("social.bottle.drop_tip"))),
                        2,
                        index -> {
                            if (index == 0) {
                                answer(player, bottle);
                            } else {
                                var _ = store.dropBottle(bottle.id(), player.getUniqueId());
                                social.send(player, "social.bottle.dropped");
                            }
                        });
    }

    private void answer(Player player, BottleStore.Bottle bottle) {
        MessageService msg = social.api().messages();
        int max = social.balance().talkMax();
        social.api()
                .dialogs()
                .input(
                        player,
                        msg.get("social.bottle.answer_title"),
                        List.of(),
                        msg.get("social.talk.write_label"),
                        "",
                        max,
                        false,
                        msg.get("social.talk.send"),
                        msg.get("social.cancel"),
                        text -> {
                            String reply = ProfileMenu.clean(text, max);
                            if (reply.isEmpty()) {
                                return;
                            }
                            social.then(
                                    player,
                                    store.answerBottle(bottle.id(), player.getUniqueId()),
                                    room -> {
                                        if (room.isEmpty()) {
                                            social.send(player, "social.bottle.gone");
                                            return;
                                        }
                                        talk.send(
                                                player,
                                                room.get(),
                                                reply,
                                                () -> talk.openRoom(player, room.get()));
                                    });
                        });
    }

    // ------------------------------------------------------------------ drifting

    /** A bottle was thrown somewhere: try to hand it to a stranger on this server. */
    public void onBottle(SocialBus.Bottle event) {
        UUID sender = UUID.fromString(event.sender());
        List<Player> candidates = new ArrayList<>();
        for (Player p : Bukkit.getOnlinePlayers()) {
            if (!p.getUniqueId().equals(sender)
                    && !talk.friends().areFriends(p.getUniqueId(), sender)) {
                candidates.add(p);
            }
        }
        Collections.shuffle(candidates);
        tryHand(event.id(), candidates, 0);
    }

    private void tryHand(long id, List<Player> candidates, int index) {
        if (index >= candidates.size() || index >= 5) {
            return;
        }
        Player p = candidates.get(index);
        social.then(
                p,
                store.claimBottle(
                        id,
                        p.getUniqueId(),
                        social.api().time().gameDay(),
                        talk.friends().friendsOf(p.getUniqueId())),
                got -> {
                    if (got.isPresent()) {
                        arrived(p);
                    } else {
                        tryHand(id, candidates, index + 1);
                    }
                });
    }

    /** A player came online: a bottle may be waiting for them in the sea. */
    public void drift(Player player) {
        social.then(
                player,
                store.claimBottle(
                        0,
                        player.getUniqueId(),
                        social.api().time().gameDay(),
                        talk.friends().friendsOf(player.getUniqueId())),
                got -> got.ifPresent(b -> arrived(player)));
    }

    private void arrived(Player player) {
        social.send(player, "social.bottle.arrived");
        player.playSound(player, Sound.ENTITY_DOLPHIN_SPLASH, 0.8f, 1.2f);
    }
}
