package wiki.creeper.harbor.quest.service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.bukkit.entity.Player;
import wiki.creeper.harbor.quest.api.QuestHudService;
import wiki.creeper.harbor.quest.content.ObjectiveMode;
import wiki.creeper.harbor.quest.content.QuestDef;
import wiki.creeper.harbor.quest.data.QuestEntry;

/** Project only the three visible quests. Keep the current step ahead of past steps. */
public final class QuestHud implements QuestHudService {
    private final QuestEngine engine;

    public QuestHud(QuestEngine engine) {
        this.engine = engine;
    }

    @Override
    public List<Card> cards(Player player) {
        var id = player.getUniqueId();
        var hp = engine.api.players().get(id);
        if (hp.isEmpty()
                || engine.deps.cutscenes().isPlaying(player)
                || engine.tracker().guides.fighting(id)) return List.of();
        var tracked = engine.tracked(id);
        var order =
                Comparator.<Map.Entry<QuestDef, QuestEntry>>comparingInt(
                                e ->
                                        tracked.filter(e.getKey().id()::equals).isPresent()
                                                ? 0
                                                : e.getKey().main() ? 1 : 2)
                        .thenComparing(
                                Comparator.comparingLong(
                                                (Map.Entry<QuestDef, QuestEntry> e) ->
                                                        e.getValue().progress().acceptedAt())
                                        .reversed());
        return engine.open(hp.get()).stream()
                .sorted(order)
                .limit(3)
                .map(e -> card(player, e.getKey(), e.getValue()))
                .toList();
    }

    private Card card(Player player, QuestDef def, QuestEntry entry) {
        var progress = entry.progress();
        var values = engine.visibleCounts(player, def, Optional.of(progress));
        var objectives = def.objectives();
        if (def.mode() == ObjectiveMode.SEQUENCE && progress.index() < objectives.size()) {
            objectives = objectives.subList(0, Math.max(1, progress.index() + 1));
        }
        return new Card(
                def.name(),
                def.main(),
                objectives.stream()
                        .map(
                                o ->
                                        new Goal(
                                                engine.objectiveText(player, def, o),
                                                values.getOrDefault(o.key(), 0),
                                                o.count()))
                        .toList());
    }
}
