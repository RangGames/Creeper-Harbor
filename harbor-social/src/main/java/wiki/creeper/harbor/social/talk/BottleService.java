package wiki.creeper.harbor.social.talk;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.Material;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import org.bukkit.inventory.ItemStack;
import wiki.creeper.harbor.common.content.type.GuideTopic;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Icons;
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
    private final BottleCourier courier;
    private final Set<UUID> testLetters = new HashSet<>();

    /** Console-only demo. No sender, reply room, persistence or daily allowance. */
    public void testDelivery(Player player) {
        testLetters.add(player.getUniqueId());
        arrived(player);
    }

    public BottleService(
            Social social, BottleStore store, TalkService talk, BottleCourier courier) {
        this.social = social;
        this.store = store;
        this.talk = talk;
        this.courier = courier;
    }

    enum Action {
        READ,
        SENT,
        LOCKED,
        WRITE;

        static Action resolve(BottleStore.Status status, long playedSeconds, int minimumMinutes) {
            if (status.received()) return READ;
            if (status.sent()) return SENT;
            return playedSeconds < minimumMinutes * 60L ? LOCKED : WRITE;
        }
    }

    CompletableFuture<BottleStore.Status> status(UUID player) {
        return store.status(player, social.api().time().gameDay());
    }

    private long played(Player player) {
        return social.api().players().get(player).playtime().toSeconds();
    }

    ItemStack button(Player player, BottleStore.Status status) {
        MessageService msg = social.api().messages();
        long seconds = played(player);
        int min = social.balance().bottleMinPlayMinutes();
        Action action = Action.resolve(status, seconds, min);
        Component title =
                msg.get(
                        switch (action) {
                            case READ -> "social.bottle.button_read";
                            case SENT -> "social.bottle.button_sent";
                            case LOCKED -> "social.bottle.button_locked";
                            case WRITE -> "social.bottle.button";
                        });
        List<Component> lore = new ArrayList<>();
        if (action != Action.READ) {
            lore.add(msg.get("social.bottle.button_tip"));
            lore.add(msg.get("social.bottle.reply_info"));
            lore.add(
                    msg.get(
                            "social.bottle.limit",
                            Social.text("max", social.balance().bottleMax())));
        }
        lore.add(
                switch (action) {
                    case READ -> msg.get("social.bottle.read_tip");
                    case SENT -> msg.get("social.bottle.already_today");
                    case LOCKED ->
                            msg.get(
                                    "social.bottle.too_new",
                                    Social.text("minutes", min),
                                    Social.text("played", seconds / 60));
                    case WRITE -> msg.get("social.bottle.write_tip");
                });
        return Icons.of(Material.GLASS_BOTTLE, title, lore);
    }

    /** Always recheck on click: the menu may span a reset or a delivery. */
    public void open(Player player) {
        if (testLetters.remove(player.getUniqueId())) {
            social.api()
                    .dialogs()
                    .notice(
                            player,
                            social.api().messages().get("social.bottle.read_title"),
                            List.of(
                                    Component.text("갈매기 배달 테스트"),
                                    Component.text(
                                            player.getName()
                                                    + "님, 항구에서 보낸 병편지가 도착했어요! 오늘도 즐거운 항해 되세요.")));
            return;
        }
        social.then(
                player,
                status(player.getUniqueId()),
                state -> {
                    long seconds = played(player);
                    int min = social.balance().bottleMinPlayMinutes();
                    switch (Action.resolve(state, seconds, min)) {
                        case READ ->
                                social.then(
                                        player,
                                        store.held(player.getUniqueId()),
                                        held ->
                                                held.ifPresentOrElse(
                                                        bottle -> read(player, bottle),
                                                        () ->
                                                                social.send(
                                                                        player,
                                                                        "social.bottle.gone")));
                        case SENT -> social.send(player, "social.bottle.already_today");
                        case LOCKED ->
                                social.send(
                                        player,
                                        "social.bottle.too_new",
                                        Social.text("minutes", min),
                                        Social.text("played", seconds / 60));
                        case WRITE -> write(player);
                    }
                });
    }

    private void write(Player player) {
        MessageService msg = social.api().messages();
        int max = social.balance().bottleMax();
        social.api()
                .dialogs()
                .onShown(() -> social.api().guide(player, GuideTopic.LETTERS))
                .input(
                        player,
                        msg.get("social.bottle.write_title"),
                        List.of(
                                msg.get("social.bottle.write_body"),
                                msg.get("social.bottle.limit", Social.text("max", max))),
                        msg.get("social.bottle.write_label"),
                        "",
                        max,
                        true,
                        msg.get("social.bottle.throw"),
                        msg.get("social.cancel"),
                        text -> throwBottle(player, text, max));
    }

    private void throwBottle(Player player, String text, int max) {
        String body = wiki.creeper.harbor.social.profile.ProfileMenu.clean(text, max);
        if (body.isEmpty()) return;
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
                    courier.show(player, "send");
                });
    }

    private void read(Player player, BottleStore.Bottle bottle) {
        MessageService msg = social.api().messages();
        List<Component> body = new ArrayList<>();
        body.add(msg.get("social.bottle.read_intro"));
        body.add(Component.text(bottle.body()));
        social.api()
                .dialogs()
                .onShown(() -> social.api().guide(player, GuideTopic.LETTERS))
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
        courier.show(player, "receive");
    }
}
