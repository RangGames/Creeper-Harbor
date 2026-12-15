package wiki.creeper.harbor.social.pop;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import net.kyori.adventure.text.Component;
import org.bukkit.Sound;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.Dialogs;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;

/** Hearts (once a day to anyone), praise cards (once a day), fans and the weekly ranking. */
public final class PopService {

    private static final int TOP = 10;

    private final Social social;
    private final PopStore store;

    private java.util.function.BiConsumer<Player, java.util.UUID> onHeart = (p, t) -> {};

    /** Runs after a heart was given (today's fortune: mission, friendship points). */
    public void onHeart(java.util.function.BiConsumer<Player, java.util.UUID> hook) {
        this.onHeart = hook;
    }

    public PopService(Social social, PopStore store) {
        this.social = social;
        this.store = store;
    }

    public PopStore store() {
        return store;
    }

    private LocalDate today() {
        return social.api().time().gameDay();
    }

    private long minPlaySeconds() {
        return social.balance().heartMinPlayMinutes() * 60L;
    }

    private void cheered(PlayerRef target, Player giver, String kind, String detail) {
        social.api()
                .bus()
                .publish(
                        SocialBus.CHEERED,
                        new SocialBus.Cheered(target.uuid() + "", giver.getName(), kind, detail));
    }

    public void heart(Player player, PlayerRef target, Runnable after) {
        social.then(
                player,
                store.heart(player.getUniqueId(), target.uuid(), today(), minPlaySeconds()),
                result -> {
                    switch (result) {
                        case OK -> {
                            social.send(player, "social.heart.given", Social.name(target.name()));
                            player.playSound(
                                    player, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.6f);
                            cheered(target, player, "heart", "");
                            onHeart.accept(player, target.uuid());
                        }
                        case ALREADY_TODAY -> social.send(player, "social.heart.already");
                        case SELF -> social.send(player, "social.heart.self");
                        case TOO_NEW ->
                                social.send(
                                        player,
                                        "social.heart.too_new",
                                        Social.text(
                                                "minutes", social.balance().heartMinPlayMinutes()));
                    }
                    after.run();
                });
    }

    /** Lets the player pick a praise card for the target, then gives it. */
    public void praise(Player player, PlayerRef target, Runnable after) {
        if (player.getUniqueId().equals(target.uuid())) {
            social.send(player, "social.heart.self");
            return;
        }
        List<Dialogs.Choice> choices = new ArrayList<>();
        for (String kind : PopStore.PRAISE_KINDS) {
            choices.add(
                    new Dialogs.Choice(
                            social.api().messages().get("social.praise.kinds." + kind),
                            social.api().messages().get("social.praise.tips." + kind)));
        }
        social.api()
                .dialogs()
                .choose(
                        player,
                        social.api().messages().get("social.praise.title"),
                        List.of(
                                social.api()
                                        .messages()
                                        .get("social.praise.body", Social.name(target.name()))),
                        choices,
                        1,
                        200,
                        index ->
                                givePraise(
                                        player, target, PopStore.PRAISE_KINDS.get(index), after));
    }

    private void givePraise(Player player, PlayerRef target, String kind, Runnable after) {
        social.then(
                player,
                store.praise(player.getUniqueId(), target.uuid(), kind, today(), minPlaySeconds()),
                result -> {
                    Component card = social.api().messages().get("social.praise.kinds." + kind);
                    switch (result) {
                        case OK -> {
                            social.api()
                                    .messages()
                                    .send(
                                            player,
                                            "social.praise.given",
                                            Social.name(target.name()),
                                            net.kyori.adventure.text.minimessage.tag.resolver
                                                    .Placeholder.component("card", card));
                            player.playSound(
                                    player, Sound.ENTITY_EXPERIENCE_ORB_PICKUP, 0.7f, 1.3f);
                            cheered(target, player, "praise", kind);
                        }
                        case ALREADY_TODAY -> social.send(player, "social.praise.already");
                        case SELF -> social.send(player, "social.heart.self");
                        case TOO_NEW ->
                                social.send(
                                        player,
                                        "social.heart.too_new",
                                        Social.text(
                                                "minutes", social.balance().heartMinPlayMinutes()));
                    }
                    after.run();
                });
    }

    public void toggleFan(Player player, PlayerRef star, Runnable after) {
        if (player.getUniqueId().equals(star.uuid())) {
            social.send(player, "social.fan.self");
            return;
        }
        social.then(
                player,
                store.toggleFan(player.getUniqueId(), star.uuid()),
                nowFan -> {
                    social.send(
                            player,
                            nowFan ? "social.fan.on" : "social.fan.off",
                            Social.name(star.name()));
                    if (nowFan) {
                        cheered(star, player, "fan", "");
                    }
                    after.run();
                });
    }

    /** Weekly ranking in chat. */
    public void showTop(Player player) {
        LocalDate from = social.api().time().nextWeeklyReset().minusWeeks(1).toLocalDate();
        social.then(
                player,
                store.top(from, TOP),
                ranks -> {
                    social.send(player, "social.heart.top_header");
                    if (ranks.isEmpty()) {
                        social.send(player, "social.heart.top_empty");
                    }
                    int i = 1;
                    for (PopStore.Rank r : ranks) {
                        social.send(
                                player,
                                "social.heart.top_line",
                                Social.text("rank", i++),
                                Social.name(r.name()),
                                Social.text("hearts", r.hearts()));
                    }
                });
    }

    /** Shown to the target wherever they are (bus). */
    public void onCheered(SocialBus.Cheered event) {
        UUID target = UUID.fromString(event.target());
        switch (event.kind()) {
            case "heart" ->
                    social.sendIfOnline(
                            target, "social.heart.received", Social.name(event.giverName()));
            case "praise" ->
                    social.sendIfOnline(
                            target,
                            "social.praise.received",
                            Social.name(event.giverName()),
                            net.kyori.adventure.text.minimessage.tag.resolver.Placeholder.component(
                                    "card",
                                    social.api()
                                            .messages()
                                            .get("social.praise.kinds." + event.detail())));
            case "fan" ->
                    social.sendIfOnline(
                            target, "social.fan.received", Social.name(event.giverName()));
            case "friend" ->
                    social.sendIfOnline(
                            target, "social.friend.added", Social.name(event.giverName()));
            default -> {}
        }
    }
}
