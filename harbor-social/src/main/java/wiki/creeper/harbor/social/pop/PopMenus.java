package wiki.creeper.harbor.social.pop;

import static wiki.creeper.harbor.social.Social.name;
import static wiki.creeper.harbor.social.Social.text;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import net.kyori.adventure.text.Component;
import org.bukkit.Bukkit;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.common.model.PlayerRef;
import wiki.creeper.harbor.core.api.MessageService;
import wiki.creeper.harbor.social.Social;
import wiki.creeper.harbor.social.SocialPage;
import wiki.creeper.harbor.social.SocialPrompt;

/** Nickname entry works across servers. The optional shortcuts show only visible local players. */
public final class PopMenus {
    public enum Action {
        HEART("heart"),
        PRAISE("praise"),
        FAN("fan");

        final String key;

        Action(String key) {
            this.key = key;
        }
    }

    private final Social social;
    private final PopService pop;
    private final MessageService messages;

    public PopMenus(Social social, PopService pop) {
        this.social = social;
        this.pop = pop;
        messages = social.api().messages();
    }

    public void top(Player p) {
        var from = social.api().time().nextWeeklyReset().minusWeeks(1).toLocalDate();
        var prompt = new SocialPrompt(social, p);
        prompt.read(
                pop.store().top(from, 10),
                ranks -> {
                    var menu = prompt.menu();
                    List<Component> body = new ArrayList<>();
                    if (ranks.isEmpty()) body.add(messages.get("social.heart.top_empty"));
                    int position = 0;
                    for (var rank : ranks) {
                        body.add(
                                messages.get(
                                        "social.heart.top_line",
                                        text("rank", ++position),
                                        name(rank.name()),
                                        text("hearts", rank.hearts())));
                    }
                    menu.add(
                                    messages.get("social.profile.btn_heart"),
                                    () -> choose(p, Action.HEART))
                            .add(
                                    messages.get("social.profile.btn_praise"),
                                    () -> choose(p, Action.PRAISE))
                            .add(messages.get("social_menu.fan"), () -> choose(p, Action.FAN))
                            .add(messages.get("group.board.refresh"), () -> top(p))
                            .show(messages.get("social.heart.top_header"), body, 2);
                });
    }

    public void choose(Player p, Action action) {
        choose(p, action, 0);
    }

    private void choose(Player p, Action action, int requested) {
        var prompt = new SocialPrompt(social, p);
        if (!prompt.available()) return;
        var targets =
                Bukkit.getOnlinePlayers().stream()
                        .filter(peer -> !p.equals(peer) && p.canSee(peer) && peer.isOnline())
                        .map(peer -> new PlayerRef(peer.getUniqueId(), peer.getName()))
                        .sorted(
                                Comparator.comparing(
                                        PlayerRef::name, String.CASE_INSENSITIVE_ORDER))
                        .toList();
        var menu = prompt.menu();
        List<Component> body = new ArrayList<>();
        var title = messages.get("social_menu." + action.key);
        body.add(messages.get("social_menu." + action.key + "_tip"));
        body.add(messages.get(targets.isEmpty() ? "social_menu.no_local" : "social_menu.local"));
        var page = SocialPage.of(targets.size(), requested);
        Runnable back = () -> choose(p, action, page.number());
        menu.add(
                messages.get("social_menu.by_name"),
                () ->
                        prompt.name(
                                title,
                                messages.get("social_menu.remote"),
                                ref -> selected(prompt, action, ref, back),
                                back));
        menu.add(messages.get("social_menu.ranking"), () -> top(p));
        for (var target : targets.subList(page.first(), page.end())) {
            menu.add(Component.text(target.name()), () -> selected(prompt, action, target, back));
        }
        page.controls(menu, messages, body, n -> choose(p, action, n));
        menu.show(title, body, 2);
    }

    private void selected(SocialPrompt prompt, Action action, PlayerRef target, Runnable back) {
        var p = prompt.player();
        if (!prompt.available() || target.uuid().equals(p.getUniqueId())) return;
        switch (action) {
            case HEART -> pop.confirmHeart(p, target, back, () -> {});
            case PRAISE -> pop.praise(p, target, () -> {});
            case FAN -> pop.confirmFan(p, target, back, () -> {});
        }
    }
}
