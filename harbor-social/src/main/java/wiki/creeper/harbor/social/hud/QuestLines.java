package wiki.creeper.harbor.social.hud;

import java.util.List;
import java.util.function.Function;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.core.api.HarborApi;
import wiki.creeper.harbor.quest.api.QuestHudService;

/** Keep the optional Quest API out of the HUD class on servers without it. */
final class QuestLines {
    private QuestLines() {}

    static Function<Player, List<Journal.Card>> source(HarborApi api) {
        return player -> {
            var service = api.service(QuestHudService.class);
            if (service.isEmpty()) return List.of();
            return service.get().cards(player).stream().map(QuestLines::card).toList();
        };
    }

    private static Journal.Card card(QuestHudService.Card card) {
        var goals =
                card.goals().stream()
                        .map(g -> new Journal.Goal(g.text(), g.value(), g.total()))
                        .toList();
        return new Journal.Card(card.name(), card.main(), goals);
    }
}
