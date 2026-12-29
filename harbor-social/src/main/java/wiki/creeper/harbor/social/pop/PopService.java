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
import wiki.creeper.harbor.core.gui.ChoiceMenu;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialBus;
import wiki.creeper.harbor.social.SocialPrompt;

/** Hearts (once a day to anyone), praise cards (once a day), fans and the weekly ranking. */
public final class PopService {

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

    public void confirmHeart(Player player, PlayerRef target, Runnable back, Runnable after) {
        var messages = social.api().messages();
        var prompt = new SocialPrompt(social, player);
        prompt.confirm(
                messages.get("social_menu.heart"),
                List.of(messages.get("social_menu.heart_confirm", Social.name(target.name()))),
                messages.get("social.profile.btn_heart"),
                () -> heart(player, target, prompt.after(after)),
                back);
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
        ChoiceMenu.show(
                social.api(),
                ChoiceMenu.Theme.PRAISE,
                player,
                social.api().messages().get("social.praise.title"),
                List.of(
                        social.api()
                                .messages()
                                .get("social.praise.body", Social.name(target.name()))),
                choices,
                index -> {
                    String kind = PopStore.PRAISE_KINDS.get(index);
                    var messages = social.api().messages();
                    var prompt = new SocialPrompt(social, player);
                    prompt.confirm(
                            messages.get("social.praise.title"),
                            List.of(
                                    messages.get(
                                            "social_menu.praise_confirm",
                                            Social.name(target.name()),
                                            net.kyori.adventure.text.minimessage.tag.resolver
                                                    .Placeholder.component(
                                                    "card",
                                                    messages.get("social.praise.kinds." + kind)))),
                            messages.get("social_menu.send"),
                            () -> givePraise(player, target, kind, prompt.after(after)),
                            () -> praise(player, target, after));
                });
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

    public void confirmFan(Player player, PlayerRef star, Runnable back, Runnable after) {
        var prompt = new SocialPrompt(social, player);
        if (!prompt.available() || player.getUniqueId().equals(star.uuid())) return;
        var messages = social.api().messages();
        prompt.read(
                store.isFan(player.getUniqueId(), star.uuid()),
                current -> {
                    boolean desired = !current;
                    prompt.confirm(
                            messages.get("social_menu.fan"),
                            List.of(
                                    messages.get(
                                            desired
                                                    ? "social_menu.fan_confirm"
                                                    : "social_menu.unfan_confirm",
                                            Social.name(star.name()))),
                            messages.get(
                                    desired
                                            ? "social.profile.btn_fan"
                                            : "social.profile.btn_unfan"),
                            () -> {
                                Runnable done = prompt.after(after);
                                social.then(
                                        player,
                                        store.setFan(player.getUniqueId(), star.uuid(), desired),
                                        changed -> {
                                            if (changed) {
                                                social.send(
                                                        player,
                                                        desired
                                                                ? "social.fan.on"
                                                                : "social.fan.off",
                                                        Social.name(star.name()));
                                                if (desired) cheered(star, player, "fan", "");
                                            } else social.send(player, "social_menu.changed");
                                            done.run();
                                        });
                            },
                            back);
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
